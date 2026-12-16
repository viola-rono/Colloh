package com.telefam.developersforrum.app.core

import android.content.Context
import android.telephony.TelephonyManager
import androidx.annotation.Keep
import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@Keep
data class CountryOption(
    val isoCode: String,
    val name: String,
    val dialCode: String,
    val flagEmoji: String,
    val sampleNational: String
)

enum class ImageMagicKind {
    UNKNOWN,
    JPEG,
    PNG,
    WEBP
}

object NativeCoreEngine {

    private val nativeLoaded: Boolean = try {
        System.loadLibrary("telefam_core_jni")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }
    private val secureRandom = SecureRandom()

    private external fun nativeConstantTimeEquals(lhs: String, rhs: String): Boolean
    private external fun nativeNormalizePhone(isoCode: String, rawInput: String): String
    private external fun nativeBuildPopPayload(
        method: String,
        path: String,
        timestampSec: Long,
        nonce: String,
        bodySha256: String
    ): String

    private external fun nativeInspectImageMagicBytes(headerBytes: ByteArray): Int
    private external fun nativeSanitizeUsername(rawUsername: String): String
    private external fun nativeSanitizeProfileText(rawText: String, maxLen: Int, allowEmpty: Boolean): String
    private external fun nativeValidateDobMinAge13(
        year: Int,
        month: Int,
        day: Int,
        curYear: Int,
        curMonth: Int,
        curDay: Int
    ): Boolean

    private external fun nativeComputeSafetyNumber60(
        localUserId: String,
        localIdentityB64: String,
        remoteUserId: String,
        remoteIdentityB64: String
    ): String

    private external fun nativeSanitizeChatMessage(rawText: String, maxLen: Int): String
    private external fun nativeQuantizeWaveform(samples: IntArray, bucketCount: Int): IntArray
    private external fun nativeSanitizeEmojiReaction(rawEmoji: String): String
    private external fun nativeSanitizeForwardLabel(rawName: String): String

    fun constantTimeEquals(lhs: String, rhs: String): Boolean {
        if (nativeLoaded) {
            return nativeConstantTimeEquals(lhs, rhs)
        }
        val maxLen = maxOf(lhs.length, rhs.length)
        var diff = lhs.length xor rhs.length
        for (i in 0 until maxLen) {
            val a = if (i < lhs.length) lhs[i].code else 0
            val b = if (i < rhs.length) rhs[i].code else 0
            diff = diff or (a xor b)
        }
        return diff == 0
    }

    fun buildCanonicalPopPayload(
        method: String,
        path: String,
        timestampSec: Long,
        nonce: String,
        bodySha256Hex: String
    ): String {
        if (nativeLoaded) {
            return nativeBuildPopPayload(method, path, timestampSec, nonce, bodySha256Hex)
        }
        return "${method.uppercase(Locale.ROOT)}\n$path\n$timestampSec\n$nonce\n${bodySha256Hex.lowercase(Locale.ROOT)}"
    }

    fun inspectImageMagicBytes(headerBytes: ByteArray): ImageMagicKind {
        if (nativeLoaded) {
            return when (nativeInspectImageMagicBytes(headerBytes)) {
                1 -> ImageMagicKind.JPEG
                2 -> ImageMagicKind.PNG
                3 -> ImageMagicKind.WEBP
                else -> ImageMagicKind.UNKNOWN
            }
        }
        if (headerBytes.size < 12) return ImageMagicKind.UNKNOWN
        if ((headerBytes[0].toInt() and 0xFF) == 0xFF &&
            (headerBytes[1].toInt() and 0xFF) == 0xD8 &&
            (headerBytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return ImageMagicKind.JPEG
        }
        if ((headerBytes[0].toInt() and 0xFF) == 0x89 &&
            headerBytes[1].toInt() == 0x50 &&
            headerBytes[2].toInt() == 0x4E &&
            headerBytes[3].toInt() == 0x47 &&
            headerBytes[4].toInt() == 0x0D &&
            headerBytes[5].toInt() == 0x0A &&
            headerBytes[6].toInt() == 0x1A &&
            headerBytes[7].toInt() == 0x0A
        ) {
            return ImageMagicKind.PNG
        }
        if (headerBytes[0] == 'R'.code.toByte() &&
            headerBytes[1] == 'I'.code.toByte() &&
            headerBytes[2] == 'F'.code.toByte() &&
            headerBytes[3] == 'F'.code.toByte() &&
            headerBytes[8] == 'W'.code.toByte() &&
            headerBytes[9] == 'E'.code.toByte() &&
            headerBytes[10] == 'B'.code.toByte() &&
            headerBytes[11] == 'P'.code.toByte()
        ) {
            return ImageMagicKind.WEBP
        }
        return ImageMagicKind.UNKNOWN
    }

    fun sanitizeUsername(raw: String): String? {
        if (nativeLoaded) {
            return nativeSanitizeUsername(raw).takeIf { it.isNotEmpty() }
        }
        val cleaned = raw.trim()
            .removePrefix("@")
            .lowercase(Locale.ROOT)
            .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }
            .take(24)
        return cleaned.takeIf { it.length >= 3 }
    }

    fun sanitizeProfileText(raw: String, maxLen: Int, allowEmpty: Boolean): String? {
        if (nativeLoaded) {
            val out = nativeSanitizeProfileText(raw, maxLen, allowEmpty)
            return if (!allowEmpty && out.isEmpty()) null else out
        }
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
        return if (!allowEmpty && trimmed.isEmpty()) null else trimmed
    }

    fun validateDobAge13Plus(rawDob: String): Boolean {
        val parts = rawDob.trim().split("-")
        if (parts.size != 3) return false
        val y = parts[0].toIntOrNull() ?: return false
        val m = parts[1].toIntOrNull() ?: return false
        val d = parts[2].toIntOrNull() ?: return false
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val curY = cal.get(Calendar.YEAR)
        val curM = cal.get(Calendar.MONTH) + 1
        val curD = cal.get(Calendar.DAY_OF_MONTH)
        if (nativeLoaded) {
            return nativeValidateDobMinAge13(y, m, d, curY, curM, curD)
        }
        if (y < 1900 || m !in 1..12 || d !in 1..31) return false
        val isLeap = (y % 4 == 0 && y % 100 != 0) || (y % 400 == 0)
        val maxDays = intArrayOf(31, if (isLeap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[m - 1]
        if (d > maxDays) return false
        var age = curY - y
        if (curM < m || (curM == m && curD < d)) age -= 1
        return age in 13..120
    }

    fun computeSafetyNumber60(
        localUserId: String,
        localIdentityB64: String,
        remoteUserId: String,
        remoteIdentityB64: String
    ): String {
        if (localUserId.isBlank() || localIdentityB64.isBlank() ||
            remoteUserId.isBlank() || remoteIdentityB64.isBlank()
        ) {
            return "0".repeat(60)
        }
        if (nativeLoaded) {
            return nativeComputeSafetyNumber60(localUserId, localIdentityB64, remoteUserId, remoteIdentityB64)
        }
        val pairA = "$localUserId:$localIdentityB64"
        val pairB = "$remoteUserId:$remoteIdentityB64"
        val ordered = if (pairA < pairB) "$pairA|$pairB" else "$pairB|$pairA"
        val sha = MessageDigest.getInstance("SHA-256")
        var hash = sha.digest(ordered.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(60)
        for (round in 0 until 12) {
            val idx = (round * 2) % 29
            val b0 = hash[idx].toInt() and 0xFF
            val b1 = hash[idx + 1].toInt() and 0xFF
            val b2 = hash[idx + 2].toInt() and 0xFF
            val chunk = ((b0.toLong() shl 16) or (b1.toLong() shl 8) or b2.toLong()) % 100_000L
            sb.append(String.format(Locale.ROOT, "%05d", chunk))
            if (round == 5) {
                hash = sha.digest(hash)
            }
        }
        return sb.toString().take(60)
    }

    fun sanitizeChatMessage(rawText: String, maxLen: Int = 4096): String {
        if (nativeLoaded) {
            return nativeSanitizeChatMessage(rawText, maxLen)
        }
        val sb = StringBuilder(minOf(rawText.length, maxLen))
        for (ch in rawText) {
            val code = ch.code
            if (code < 0x20 && ch != '\n') continue
            if (code == 0x7F || ch == '<' || ch == '>' || code == 0x200B) continue
            if (sb.length < maxLen) sb.append(ch)
        }
        return sb.toString().trimEnd()
    }

    fun sanitizeEmojiReaction(rawEmoji: String?): String? {
        if (rawEmoji.isNullOrBlank()) return null
        val cleaned = if (nativeLoaded) {
            nativeSanitizeEmojiReaction(rawEmoji)
        } else {
            val sb = StringBuilder(16)
            for (ch in rawEmoji) {
                val code = ch.code
                if (code < 0x20 || code == 0x7F || ch == ' ' || ch == '\t' || ch == '<' || ch == '>') continue
                if (sb.length + 1 <= 16) sb.append(ch) else break
            }
            sb.toString()
        }
        return cleaned.takeIf { it.isNotBlank() }
    }

    fun sanitizeForwardLabel(rawName: String?): String? {
        if (rawName.isNullOrBlank()) return null
        return sanitizeProfileText(rawName, maxLen = 64, allowEmpty = false)
    }

    fun quantizeWaveform(samples: IntArray, bucketCount: Int = 24): List<Int> {
        if (bucketCount <= 0) return emptyList()
        if (nativeLoaded) {
            return nativeQuantizeWaveform(samples, bucketCount).toList()
        }
        if (samples.isEmpty()) return List(bucketCount) { 18 }
        return List(bucketCount) { b ->
            val start = (b * samples.size) / bucketCount
            val end = maxOf(start + 1, ((b + 1) * samples.size) / bucketCount).coerceAtMost(samples.size)
            var peak = 0
            for (i in start until end) {
                val absVal = kotlin.math.abs(samples[i])
                if (absVal > peak) peak = absVal
            }
            peak.coerceIn(12, 100)
        }
    }

    fun generateDefaultUsername(prefix: String = "tele"): String {
        val digits = 100000 + secureRandom.nextInt(900000)
        val clean = prefix.lowercase(Locale.ROOT).filter { it in 'a'..'z' }.ifEmpty { "tele" }.take(8)
        return "$clean$digits"
    }

    fun generateDefaultDisplayName(isGoogle: Boolean, rawGoogleName: String? = null): String {
        if (isGoogle) {
            val cleaned = sanitizeProfileText(rawGoogleName.orEmpty(), 42, allowEmpty = true).orEmpty()
            return when {
                cleaned.isBlank() -> "Google Telefam User"
                cleaned.startsWith("Google ", ignoreCase = true) -> cleaned.take(50)
                else -> "Google $cleaned".take(50)
            }
        }
        return "Telefam User"
    }

    fun validateAndNormalizePhone(country: CountryOption, rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val candidate = if (trimmed.startsWith("+")) trimmed else "${country.dialCode}$trimmed"
            val parsed = phoneUtil.parse(candidate, country.isoCode)
            if (!phoneUtil.isValidNumberForRegion(parsed, country.isoCode) && !phoneUtil.isValidNumber(parsed)) {
                null
            } else {
                phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            }
        } catch (_: Exception) {
            if (nativeLoaded) {
                nativeNormalizePhone(country.isoCode, trimmed).takeIf { it.isNotBlank() }
            } else null
        }
    }

    fun suggestInitialCountry(context: Context): CountryOption {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val simIso = tm?.simCountryIso?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
        val netIso = tm?.networkCountryIso?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
        val localeIso = Locale.getDefault().country.uppercase(Locale.ROOT).takeIf { it.length == 2 }
        val chosenIso = netIso ?: simIso ?: localeIso ?: "KE"
        return countryByIso(chosenIso)
    }

    fun countryByIso(iso: String?): CountryOption {
        val clean = iso?.trim()?.uppercase(Locale.ROOT)
        return allCountries.firstOrNull { it.isoCode == clean } ?: defaultCountry
    }

    fun searchCountries(query: String): List<CountryOption> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return allCountries
        return allCountries.filter {
            it.name.lowercase(Locale.ROOT).contains(q) ||
                it.isoCode.lowercase(Locale.ROOT).contains(q) ||
                it.dialCode.contains(q)
        }
    }

    val defaultCountry = CountryOption("KE", "Kenya", "+254", "\uD83C\uDDF0\uD83C\uDDEA", "712 345678")

    val allCountries: List<CountryOption> = listOf(
        defaultCountry,
        CountryOption("US", "United States", "+1", "\uD83C\uDDFA\uD83C\uDDF8", "415 555 0199"),
        CountryOption("GB", "United Kingdom", "+44", "\uD83C\uDDEC\uD83C\uDDE7", "7700 900123"),
        CountryOption("CA", "Canada", "+1", "\uD83C\uDDE8\uD83C\uDDE6", "416 555 0144"),
        CountryOption("NG", "Nigeria", "+234", "\uD83C\uDDF3\uD83C\uDDEC", "803 123 4567"),
        CountryOption("ZA", "South Africa", "+27", "\uD83C\uDDFF\uD83C\uDDE6", "82 123 4567"),
        CountryOption("UG", "Uganda", "+256", "\uD83C\uDDFA\uD83C\uDDEC", "772 123456"),
        CountryOption("TZ", "Tanzania", "+255", "\uD83C\uDDF9\uD83C\uDDFF", "712 123456"),
        CountryOption("RW", "Rwanda", "+250", "\uD83C\uDDF7\uD83C\uDDFC", "788 123456"),
        CountryOption("ET", "Ethiopia", "+251", "\uD83C\uDDEA\uD83C\uDDF9", "91 123 4567"),
        CountryOption("GH", "Ghana", "+233", "\uD83C\uDDEC\uD83C\uDDED", "24 123 4567"),
        CountryOption("IN", "India", "+91", "\uD83C\uDDEE\uD83C\uDDF3", "98765 43210"),
        CountryOption("DE", "Germany", "+49", "\uD83C\uDDE9\uD83C\uDDEA", "151 23456789"),
        CountryOption("FR", "France", "+33", "\uD83C\uDDEB\uD83C\uDDF7", "6 12 34 56 78"),
        CountryOption("BR", "Brazil", "+55", "\uD83C\uDDE7\uD83C\uDDF7", "11 91234 5678"),
        CountryOption("JP", "Japan", "+81", "\uD83C\uDDEF\uD83C\uDDF5", "90 1234 5678"),
        CountryOption("AU", "Australia", "+61", "\uD83C\uDDE6\uD83C\uDDFA", "412 345 678"),
        CountryOption("AE", "United Arab Emirates", "+971", "\uD83C\uDDE6\uD83C\uDDEA", "50 123 4567"),
        CountryOption("SG", "Singapore", "+65", "\uD83C\uDDF8\uD83C\uDDEC", "8123 4567")
    )
}
