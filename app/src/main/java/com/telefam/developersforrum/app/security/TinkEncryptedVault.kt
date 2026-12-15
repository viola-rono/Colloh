package com.telefam.developersforrum.app.security

import android.content.Context
import android.util.Base64
import androidx.annotation.Keep
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

@Keep
@JsonClass(generateAdapter = true)
data class VaultSessionState(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAtEpochSec: Long = 0L,
    val userId: String = "",
    val displayName: String = "Telefam User",
    val username: String = "tele283838",
    val bio: String = "",
    val dateOfBirth: String? = null,
    val gender: String? = null,
    val countryIso: String? = null,
    val phoneMasked: String? = null,
    val authProvider: String = "PHONE",
    val phoneVerified: Boolean = false,
    val avatarUrl: String? = null,
    val localAvatarPath: String? = null,
    val backgroundPhotos: List<String> = emptyList(),
    val localBackgroundPaths: List<String> = emptyList(),
    val requiresPhoneStepUp: Boolean = false,
    val isVerified: Boolean = false,
    val riskStatus: String = "TRUSTED",
    val syncVersion: Long = 0L,
    val lastSyncedEpochMs: Long = 0L,
    val deviceId: String = "",
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val subscribersCount: Long = 0L
)

class TinkEncryptedVault(private val context: Context) {
    private val vaultFile = File(context.filesDir, "telefam_secure_vault.bin")
    private val deviceIdFile = File(context.filesDir, "telefam_device_id.bin")
    private val aad = "telefam_v1_vault".toByteArray(StandardCharsets.UTF_8)
    private val payloadAad = "telefam_v2_room_payload".toByteArray(StandardCharsets.UTF_8)
    private val moshi = Moshi.Builder().build()
    private val adapter = moshi.adapter(VaultSessionState::class.java)

    @Volatile
    private var memoryOnlyFallback: ByteArray? = null

    private val aead: Aead? by lazy {
        try {
            AeadConfig.register()
            val handle = AndroidKeysetManager.Builder()
                .withSharedPref(context.applicationContext, "telefam_tink_keyset", "telefam_tink_prefs")
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri("android-keystore://telefam_master_aead_key")
                .build()
                .keysetHandle
            handle.getPrimitive(com.google.crypto.tink.RegistryConfiguration.get(), Aead::class.java)
        } catch (_: Exception) {
            null
        }
    }

    fun encryptPayloadString(plaintext: String): String {
        val raw = plaintext.toByteArray(StandardCharsets.UTF_8)
        val encrypted = aead?.encrypt(raw, payloadAad) ?: raw
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    fun decryptPayloadString(encoded: String): String? {
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val plain = aead?.decrypt(bytes, payloadAad) ?: bytes
            String(plain, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    fun getOrCreateDeviceId(): String {
        val current = readSession()?.deviceId?.takeIf { it.isNotBlank() }
        if (current != null) return current
        if (deviceIdFile.exists()) {
            val raw = runCatching {
                val bytes = deviceIdFile.readBytes()
                val dec = aead?.decrypt(bytes, aad) ?: bytes
                String(dec, StandardCharsets.UTF_8)
            }.getOrNull()
            if (!raw.isNullOrBlank()) return raw
        }
        val generated = UUID.randomUUID().toString()
        runCatching {
            val plain = generated.toByteArray(StandardCharsets.UTF_8)
            val cipher = aead?.encrypt(plain, aad) ?: plain
            deviceIdFile.writeBytes(cipher)
        }
        return generated
    }

    @Synchronized
    fun saveSession(state: VaultSessionState) {
        val jsonBytes = adapter.toJson(state).toByteArray(StandardCharsets.UTF_8)
        val cipher = aead?.encrypt(jsonBytes, aad)
        if (cipher != null) {
            vaultFile.writeBytes(cipher)
        } else {
            memoryOnlyFallback = Base64.encode(jsonBytes, Base64.NO_WRAP)
        }
    }

    @Synchronized
    fun readSession(): VaultSessionState? {
        val primitive = aead
        if (primitive != null && vaultFile.exists()) {
            return runCatching {
                val decrypted = primitive.decrypt(vaultFile.readBytes(), aad)
                adapter.fromJson(String(decrypted, StandardCharsets.UTF_8))
            }.getOrNull()
        }
        val fallback = memoryOnlyFallback ?: return null
        return runCatching {
            val decoded = Base64.decode(fallback, Base64.NO_WRAP)
            adapter.fromJson(String(decoded, StandardCharsets.UTF_8))
        }.getOrNull()
    }

    @Synchronized
    fun clearSessionPreserveDeviceId() {
        memoryOnlyFallback = null
        if (vaultFile.exists()) {
            vaultFile.delete()
        }
    }
}
