package com.telefam.developersforrum.backend.security

import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonenumber
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class SecurityPrimitives(private val pepper: String) {
    private val phoneUtil = PhoneNumberUtil.getInstance()
    private val seenNonces = ConcurrentHashMap<String, Long>()
    private val secureRandom = SecureRandom()

    fun hmacSha256Hex(value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pepper.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun keyThumbprint(publicKeyB64: String): String {
        val decoded = Base64.getDecoder().decode(publicKeyB64)
        return sha256Hex(decoded)
    }

    fun normalizeAndValidatePhone(rawNumber: String, regionHint: String?): String? {
        return try {
            val cleaned = rawNumber.trim()
            if (cleaned.length < 6 || cleaned.length > 24) return null
            val region = regionHint?.uppercase()?.takeIf { it.length == 2 }
            val parsed: Phonenumber.PhoneNumber = phoneUtil.parse(cleaned, region)
            if (!phoneUtil.isValidNumber(parsed)) return null
            phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
        } catch (_: Exception) {
            null
        }
    }

    fun maskPhone(e164: String?): String? {
        if (e164.isNullOrBlank() || e164.length < 6) return null
        val prefix = e164.take(4)
        val suffix = e164.takeLast(2)
        return "$prefix••••$suffix"
    }

    fun sanitizeUsername(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("@")
            .lowercase()
            .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }
            .take(24)
        if (cleaned.length < 3) return null
        return cleaned
    }

    fun sanitizeProfileText(raw: String, maxLen: Int, allowEmpty: Boolean): String? {
        val sb = StringBuilder()
        var prevSpace = false
        for (ch in raw) {
            val code = ch.code
            if (code < 0x20 && ch != '\n') continue
            if (code == 0x7F || ch == '<' || ch == '>' || code == 0x200B || code == 0x200E || code == 0x200F) continue
            if (ch == ' ' || ch == '\t') {
                if (sb.isNotEmpty() && !prevSpace && sb.length < maxLen) {
                    sb.append(' ')
                }
                prevSpace = true
                continue
            }
            prevSpace = false
            if (sb.length < maxLen) {
                sb.append(ch)
            }
        }
        val trimmed = sb.toString().trim()
        if (!allowEmpty && trimmed.isEmpty()) return null
        return trimmed
    }

    fun validateDobAge13Plus(rawDob: String?): LocalDate? {
        if (rawDob.isNullOrBlank()) return null
        val parsed = runCatching { LocalDate.parse(rawDob.trim()) }.getOrNull() ?: return null
        val today = LocalDate.now(ZoneOffset.UTC)
        val maxDob = today.minusYears(13)
        val minDob = today.minusYears(120)
        if (parsed.isAfter(maxDob) || parsed.isBefore(minDob)) return null
        return parsed
    }

    fun sanitizeGender(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val allowed = mapOf(
            "male" to "Male",
            "female" to "Female",
            "non-binary" to "Non-binary",
            "prefer not to say" to "Prefer not to say"
        )
        return allowed[raw.trim().lowercase()]
    }

    fun sanitizeCountryIso(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim().uppercase()
        return clean.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }
    }

    fun generateDefaultUsername(prefix: String = "tele"): String {
        val digits = 100000 + secureRandom.nextInt(900000)
        val cleanPrefix = prefix.lowercase().filter { it in 'a'..'z' }.ifEmpty { "tele" }.take(8)
        return "$cleanPrefix$digits"
    }

    fun generateDefaultDisplayName(authProvider: String, rawSocialName: String?): String {
        if (authProvider.equals("GOOGLE", ignoreCase = true)) {
            val cleaned = sanitizeProfileText(rawSocialName.orEmpty(), 42, allowEmpty = true).orEmpty()
            return when {
                cleaned.isBlank() -> "Google Telefam User"
                cleaned.startsWith("Google ", ignoreCase = true) -> cleaned.take(50)
                else -> "Google $cleaned".take(50)
            }
        }
        val cleaned = sanitizeProfileText(rawSocialName.orEmpty(), 50, allowEmpty = true).orEmpty()
        return cleaned.ifBlank { "Telefam User" }
    }

    fun verifyPopSignature(
        method: String,
        path: String,
        timestampSec: Long,
        nonce: String,
        bodyBytes: ByteArray,
        publicKeyB64: String,
        signatureB64: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Boolean {
        if (nonce.length < 16 || nonce.length > 128) return false
        if (kotlin.math.abs(nowEpochSec - timestampSec) > 120L) return false

        pruneExpiredNonces(nowEpochSec)
        val prior = seenNonces.putIfAbsent(nonce, nowEpochSec + 180L)
        if (prior != null) return false

        return try {
            val pubKeyBytes = Base64.getDecoder().decode(publicKeyB64)
            val keySpec = X509EncodedKeySpec(pubKeyBytes)
            val pubKey: PublicKey = KeyFactory.getInstance("EC").generatePublic(keySpec)
            val bodyHash = sha256Hex(bodyBytes)
            val canonical = "${method.uppercase()}\n$path\n$timestampSec\n$nonce\n$bodyHash"
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(pubKey)
            sig.update(canonical.toByteArray(StandardCharsets.UTF_8))
            sig.verify(Base64.getDecoder().decode(signatureB64))
        } catch (_: Exception) {
            false
        }
    }

    fun signMediaUrl(
        rawPathOrUrl: String?,
        ttlSeconds: Long = 3600L,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): String? {
        if (rawPathOrUrl.isNullOrBlank()) return null
        val trimmed = rawPathOrUrl.trim()
        if (!trimmed.startsWith("/v1/media/")) return trimmed
        val mediaIdStr = trimmed.removePrefix("/v1/media/").substringBefore('?')
        val mediaId = runCatching { java.util.UUID.fromString(mediaIdStr) }.getOrNull() ?: return null
        val exp = nowEpochSec + ttlSeconds.coerceIn(60L, 86400L)
        val sig = hmacSha256Hex("MEDIA:$mediaId:$exp")
        return "/v1/media/$mediaId?exp=$exp&sig=$sig"
    }

    fun verifyMediaSignature(
        mediaId: java.util.UUID,
        expStr: String?,
        sigStr: String?,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Boolean {
        val exp = expStr?.toLongOrNull() ?: return false
        if (exp < nowEpochSec) return false
        val cleanSig = sigStr?.trim()?.lowercase()?.takeIf { it.length == 64 } ?: return false
        val expected = hmacSha256Hex("MEDIA:$mediaId:$exp")
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.US_ASCII),
            cleanSig.toByteArray(StandardCharsets.US_ASCII)
        )
    }

    fun sanitizeSearchQuery(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return sanitizeProfileText(raw, 48, allowEmpty = true).orEmpty()
    }

    fun sanitizeContactsTab(raw: String?): String {
        return when (raw?.trim()?.uppercase()) {
            "FOLLOWERS" -> "FOLLOWERS"
            "FOLLOWING" -> "FOLLOWING"
            else -> "ALL"
        }
    }

    fun sanitizeContactsSort(raw: String?): String {
        return when (raw?.trim()?.uppercase()) {
            "NAME" -> "NAME"
            "COUNTRY" -> "COUNTRY"
            "MUTUAL" -> "MUTUAL"
            else -> "DEFAULT"
        }
    }

    fun sanitizeIdempotencyKey(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.length !in 12..128) return null
        return clean.takeIf { it.all { ch -> ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-' || ch == '_' } }
    }

    fun matchingCountryIsos(query: String): List<String> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        return java.util.Locale.getISOCountries().filter { iso ->
            val name = java.util.Locale("", iso).getDisplayCountry(java.util.Locale.ENGLISH).lowercase()
            iso.lowercase() == q || name.contains(q)
        }.take(25)
    }

    fun sanitizeNickname(raw: String?): String? {
        if (raw.isNullOrBlank()) return ""
        return sanitizeProfileText(raw, 40, allowEmpty = true)?.replace('\n', ' ')?.trim().orEmpty()
    }

    fun sanitizeConnectionKind(raw: String?): String? {
        return when (raw?.trim()?.uppercase()) {
            "FOLLOWERS" -> "FOLLOWERS"
            "FOLLOWING" -> "FOLLOWING"
            "SUBSCRIBERS" -> "SUBSCRIBERS"
            else -> null
        }
    }

    fun sanitizeReportReason(raw: String?): String? {
        return when (raw?.trim()?.uppercase()) {
            "SPAM" -> "SPAM"
            "HARASSMENT" -> "HARASSMENT"
            "IMPERSONATION" -> "IMPERSONATION"
            "INAPPROPRIATE_CONTENT" -> "INAPPROPRIATE_CONTENT"
            "SCAM_FRAUD" -> "SCAM_FRAUD"
            "OTHER" -> "OTHER"
            else -> null
        }
    }

    fun sanitizeReportDetails(raw: String?): String {
        return sanitizeProfileText(raw.orEmpty(), 500, allowEmpty = true).orEmpty()
    }

    fun sanitizeEmojiReaction(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .filter { ch ->
                val code = ch.code
                code >= 0x20 && code != 0x7F && !ch.isWhitespace() && ch != '<' && ch != '>'
            }
        if (cleaned.isEmpty() || cleaned.length > 32) return null
        val hasEmojiSignal = cleaned.codePoints().anyMatch { cp ->
            cp >= 0x2600 || cp == 0x2764 || cp == 0xFE0F || cp == 0x200D
        }
        if (!hasEmojiSignal) return null
        return cleaned
    }

    fun sanitizeForwardLabel(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return sanitizeProfileText(raw, 60, allowEmpty = true)?.replace('\n', ' ')?.trim()?.ifBlank { null }
    }

    private fun pruneExpiredNonces(nowEpochSec: Long) {
        if (seenNonces.size > 10_000) {
            seenNonces.entries.removeIf { it.value < nowEpochSec }
        }
    }
}
