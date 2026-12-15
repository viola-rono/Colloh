package com.telefam.developersforrum.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.telefam.developersforrum.app.core.NativeCoreEngine
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class PopHeaders(
    val timestampSec: String,
    val nonce: String,
    val signatureB64: String,
    val publicKeyB64: String
)

@OptIn(ExperimentalEncodingApi::class)
class DeviceKeystoreManager {
    private val keyAlias = "telefam_device_pop_ec_key"
    private val androidKeyStore = "AndroidKeyStore"

    @Volatile
    private var fallbackKeyPair: KeyPair? = null

    private fun getOrCreateKeyPair(): KeyPair {
        return try {
            val ks = KeyStore.getInstance(androidKeyStore).apply { load(null) }
            val existingPrivate = ks.getKey(keyAlias, null) as? PrivateKey
            val existingPub = ks.getCertificate(keyAlias)?.publicKey
            if (existingPrivate != null && existingPub != null) {
                KeyPair(existingPub, existingPrivate)
            } else {
                val spec = KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                )
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
                val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, androidKeyStore)
                kpg.initialize(spec)
                kpg.generateKeyPair()
            }
        } catch (_: Exception) {
            fallbackKeyPair ?: synchronized(this) {
                fallbackKeyPair ?: KeyPairGenerator.getInstance("EC").apply {
                    initialize(ECGenParameterSpec("secp256r1"))
                }.generateKeyPair().also { fallbackKeyPair = it }
            }
        }
    }

    fun getPublicKeyBase64(): String {
        val pub = getOrCreateKeyPair().public.encoded
        return Base64.encode(pub)
    }

    fun signRequest(method: String, path: String, bodyBytes: ByteArray): PopHeaders {
        val kp = getOrCreateKeyPair()
        val ts = System.currentTimeMillis() / 1000L
        val nonce = UUID.randomUUID().toString()
        val bodyHash = MessageDigest.getInstance("SHA-256")
            .digest(bodyBytes)
            .joinToString("") { "%02x".format(it) }
        val canonical = NativeCoreEngine.buildCanonicalPopPayload(method, path, ts, nonce, bodyHash)

        val sigBytes = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(canonical.toByteArray(StandardCharsets.UTF_8))
        }.sign()

        return PopHeaders(
            timestampSec = ts.toString(),
            nonce = nonce,
            signatureB64 = Base64.encode(sigBytes),
            publicKeyB64 = Base64.encode(kp.public.encoded)
        )
    }
}
