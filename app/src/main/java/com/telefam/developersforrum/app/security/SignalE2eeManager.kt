package com.telefam.developersforrum.app.security

import android.content.Context
import android.util.Base64
import androidx.annotation.Keep
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.OneTimePreKeyPayload
import com.telefam.developersforrum.app.data.PeerDeviceBundleReply
import com.telefam.developersforrum.app.data.PublishPreKeyBundlePayload
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.signal.libsignal.protocol.util.KeyHelper
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Keep
@JsonClass(generateAdapter = true)
data class PersistedSignalState(
    val registrationId: Int = 0,
    val identityKeyPairB64: String = "",
    val signedPreKeyId: Int = 1,
    val signedPreKeyRecordB64: String = "",
    val kyberPreKeyId: Int = 1,
    val kyberPreKeyRecordB64: String = "",
    val nextPreKeyId: Int = 100,
    val preKeysB64: Map<String, String> = emptyMap(),
    val sessionsB64: Map<String, String> = emptyMap(),
    val trustedIdentitiesB64: Map<String, String> = emptyMap(),
    val hasConfiguredPinBackup: Boolean = false
)

@Keep
@JsonClass(generateAdapter = true)
data class VoiceKeyEnvelopePayload(
    val caption: String = "",
    val blobKeyB64: String = "",
    val ivB64: String = ""
)

@Keep
@JsonClass(generateAdapter = true)
data class EncryptedCipherEnvelope(
    val ciphertextB64: String,
    val signalMessageType: Int
)

class SignalE2eeManager(
    private val context: Context,
    private val vault: TinkEncryptedVault
) {
    private val moshi = Moshi.Builder().build()
    private val stateAdapter = moshi.adapter(PersistedSignalState::class.java)
    private val voiceKeyAdapter = moshi.adapter(VoiceKeyEnvelopePayload::class.java)
    private val secureRandom = SecureRandom()
    private val lock = Any()

    private var activeScopeHash: String? = null
    private var activeState: PersistedSignalState? = null
    private var activeStore: InMemorySignalProtocolStore? = null

    fun accountScopeHash(userId: String, deviceId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$userId:$deviceId".toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun storeFileForScope(scopeHash: String): File =
        File(context.filesDir, "telefam_signal_$scopeHash.vault")

    fun resetActiveInMemory() {
        synchronized(lock) {
            activeScopeHash = null
            activeState = null
            activeStore = null
        }
    }

    fun ensureInitialized(userId: String, deviceId: String): PersistedSignalState = synchronized(lock) {
        val scope = accountScopeHash(userId, deviceId)
        if (activeScopeHash == scope && activeState != null && activeStore != null) {
            return activeState!!
        }
        val file = storeFileForScope(scope)
        val loaded = if (file.exists()) {
            runCatching {
                val enc = file.readText(StandardCharsets.UTF_8)
                val dec = vault.decryptPayloadString(enc) ?: return@runCatching null
                stateAdapter.fromJson(dec)
            }.getOrNull()
        } else null

        val rawState = if (loaded != null && loaded.identityKeyPairB64.isNotBlank()) {
            loaded
        } else {
            generateFreshState()
        }
        val state = ensureKyberRecordPresent(rawState)
        val store = hydrateSignalStore(state)
        activeScopeHash = scope
        activeState = state
        activeStore = store
        persistStateLocked(scope, state)
        return state
    }

    private fun ensureKyberRecordPresent(state: PersistedSignalState): PersistedSignalState {
        if (state.kyberPreKeyRecordB64.isNotBlank()) return state
        val identityKeyPair = IdentityKeyPair(Base64.decode(state.identityKeyPairB64, Base64.NO_WRAP))
        val kemPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val kemSig = identityKeyPair.privateKey.calculateSignature(kemPair.publicKey.serialize())
        val kyberRecord = KyberPreKeyRecord(1, System.currentTimeMillis(), kemPair, kemSig)
        return state.copy(
            kyberPreKeyId = 1,
            kyberPreKeyRecordB64 = Base64.encodeToString(kyberRecord.serialize(), Base64.NO_WRAP)
        )
    }

    private fun generateFreshState(): PersistedSignalState {
        val now = System.currentTimeMillis()
        val identityKeyPair = IdentityKeyPair.generate()
        val registrationId = KeyHelper.generateRegistrationId(false)

        val spkPair = ECKeyPair.generate()
        val spkSig = identityKeyPair.privateKey.calculateSignature(spkPair.publicKey.serialize())
        val signedPreKey = SignedPreKeyRecord(1, now, spkPair, spkSig)

        val kemPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val kemSig = identityKeyPair.privateKey.calculateSignature(kemPair.publicKey.serialize())
        val kyberPreKey = KyberPreKeyRecord(1, now, kemPair, kemSig)

        val preKeys = (1..32).map { id -> PreKeyRecord(id, ECKeyPair.generate()) }
        val preKeyMap = preKeys.associate { it.id.toString() to Base64.encodeToString(it.serialize(), Base64.NO_WRAP) }
        return PersistedSignalState(
            registrationId = registrationId,
            identityKeyPairB64 = Base64.encodeToString(identityKeyPair.serialize(), Base64.NO_WRAP),
            signedPreKeyId = signedPreKey.id,
            signedPreKeyRecordB64 = Base64.encodeToString(signedPreKey.serialize(), Base64.NO_WRAP),
            kyberPreKeyId = kyberPreKey.id,
            kyberPreKeyRecordB64 = Base64.encodeToString(kyberPreKey.serialize(), Base64.NO_WRAP),
            nextPreKeyId = 33,
            preKeysB64 = preKeyMap,
            sessionsB64 = emptyMap(),
            trustedIdentitiesB64 = emptyMap(),
            hasConfiguredPinBackup = false
        )
    }

    private fun hydrateSignalStore(state: PersistedSignalState): InMemorySignalProtocolStore {
        val identityPair = IdentityKeyPair(Base64.decode(state.identityKeyPairB64, Base64.NO_WRAP))
        val store = InMemorySignalProtocolStore(identityPair, state.registrationId)
        val spk = SignedPreKeyRecord(Base64.decode(state.signedPreKeyRecordB64, Base64.NO_WRAP))
        store.storeSignedPreKey(spk.id, spk)
        if (state.kyberPreKeyRecordB64.isNotBlank()) {
            val kpk = KyberPreKeyRecord(Base64.decode(state.kyberPreKeyRecordB64, Base64.NO_WRAP))
            store.storeKyberPreKey(kpk.id, kpk)
        }
        for ((idStr, b64) in state.preKeysB64) {
            val id = idStr.toIntOrNull() ?: continue
            val rec = PreKeyRecord(Base64.decode(b64, Base64.NO_WRAP))
            store.storePreKey(id, rec)
        }
        for ((addrKey, b64) in state.sessionsB64) {
            val parts = addrKey.split("#")
            if (parts.size == 2) {
                val devId = parts[1].toIntOrNull() ?: 1
                val addr = SignalProtocolAddress(parts[0], devId)
                store.storeSession(addr, org.signal.libsignal.protocol.state.SessionRecord(Base64.decode(b64, Base64.NO_WRAP)))
            }
        }
        for ((addrKey, b64) in state.trustedIdentitiesB64) {
            val parts = addrKey.split("#")
            if (parts.size == 2) {
                val devId = parts[1].toIntOrNull() ?: 1
                val addr = SignalProtocolAddress(parts[0], devId)
                store.saveIdentity(addr, IdentityKey(Base64.decode(b64, Base64.NO_WRAP)))
            }
        }
        return store
    }

    private fun persistStateLocked(scopeHash: String, state: PersistedSignalState) {
        val json = stateAdapter.toJson(state)
        val encrypted = vault.encryptPayloadString(json)
        storeFileForScope(scopeHash).writeText(encrypted, StandardCharsets.UTF_8)
    }

    fun getLocalIdentityKeyB64(userId: String, deviceId: String): String {
        val state = ensureInitialized(userId, deviceId)
        val pair = IdentityKeyPair(Base64.decode(state.identityKeyPairB64, Base64.NO_WRAP))
        return Base64.encodeToString(pair.publicKey.serialize(), Base64.NO_WRAP)
    }

    fun buildPublishBundlePayload(userId: String, deviceId: String): PublishPreKeyBundlePayload = synchronized(lock) {
        val state = ensureInitialized(userId, deviceId)
        val identityPair = IdentityKeyPair(Base64.decode(state.identityKeyPairB64, Base64.NO_WRAP))
        val spk = SignedPreKeyRecord(Base64.decode(state.signedPreKeyRecordB64, Base64.NO_WRAP))
        val kpk = KyberPreKeyRecord(Base64.decode(state.kyberPreKeyRecordB64, Base64.NO_WRAP))
        val opkList = state.preKeysB64.entries.mapNotNull { (k, b64) ->
            val id = k.toIntOrNull() ?: return@mapNotNull null
            val rec = PreKeyRecord(Base64.decode(b64, Base64.NO_WRAP))
            OneTimePreKeyPayload(
                keyId = id,
                publicKeyB64 = Base64.encodeToString(rec.keyPair.publicKey.serialize(), Base64.NO_WRAP)
            )
        }
        PublishPreKeyBundlePayload(
            deviceId = deviceId,
            registrationId = state.registrationId,
            identityKeyB64 = Base64.encodeToString(identityPair.publicKey.serialize(), Base64.NO_WRAP),
            signedPreKeyId = spk.id,
            signedPreKeyB64 = Base64.encodeToString(spk.keyPair.publicKey.serialize(), Base64.NO_WRAP),
            signedPreKeySigB64 = Base64.encodeToString(spk.signature, Base64.NO_WRAP),
            oneTimePreKeys = opkList,
            kyberPreKeyId = kpk.id,
            kyberPreKeyB64 = Base64.encodeToString(kpk.keyPair.publicKey.serialize(), Base64.NO_WRAP),
            kyberPreKeySigB64 = Base64.encodeToString(kpk.signature, Base64.NO_WRAP)
        )
    }

    fun hasSessionForPeer(userId: String, deviceId: String, peerUserId: String): Boolean = synchronized(lock) {
        ensureInitialized(userId, deviceId)
        val store = activeStore ?: return false
        val addr = SignalProtocolAddress(peerUserId, 1)
        store.containsSession(addr)
    }

    fun establishSessionFromPeerBundles(
        userId: String,
        deviceId: String,
        peerUserId: String,
        bundles: List<PeerDeviceBundleReply>
    ): Boolean = synchronized(lock) {
        val scope = accountScopeHash(userId, deviceId)
        ensureInitialized(userId, deviceId)
        val store = activeStore ?: return false
        val primary = bundles.firstOrNull { !it.kyberPreKeyB64.isNullOrBlank() && !it.kyberPreKeySigB64.isNullOrBlank() }
            ?: return false
        val addr = SignalProtocolAddress(peerUserId, 1)
        val identityKey = IdentityKey(Base64.decode(primary.identityKeyB64, Base64.NO_WRAP))
        val signedPreKeyPub = ECPublicKey(Base64.decode(primary.signedPreKeyB64, Base64.NO_WRAP))
        val signedPreKeySig = Base64.decode(primary.signedPreKeySigB64, Base64.NO_WRAP)
        val opkId = primary.oneTimePreKey?.keyId ?: PreKeyBundle.NULL_PRE_KEY_ID
        val opkPub = primary.oneTimePreKey?.let { ECPublicKey(Base64.decode(it.publicKeyB64, Base64.NO_WRAP)) }
        val kyberPub = KEMPublicKey(Base64.decode(primary.kyberPreKeyB64!!, Base64.NO_WRAP))
        val kyberSig = Base64.decode(primary.kyberPreKeySigB64!!, Base64.NO_WRAP)

        val preKeyBundle = PreKeyBundle(
            primary.registrationId,
            1,
            opkId,
            opkPub,
            primary.signedPreKeyId,
            signedPreKeyPub,
            signedPreKeySig,
            identityKey,
            primary.kyberPreKeyId,
            kyberPub,
            kyberSig
        )
        SessionBuilder(store, addr).process(preKeyBundle)
        snapshotStoreLocked(scope, addr)
        true
    }

    fun encryptForPeer(
        userId: String,
        deviceId: String,
        peerUserId: String,
        plaintext: String
    ): EncryptedCipherEnvelope? = synchronized(lock) {
        val scope = accountScopeHash(userId, deviceId)
        ensureInitialized(userId, deviceId)
        val store = activeStore ?: return null
        val addr = SignalProtocolAddress(peerUserId, 1)
        if (!store.containsSession(addr)) return null
        val cipher = SessionCipher(store, addr)
        val ct = cipher.encrypt(plaintext.toByteArray(StandardCharsets.UTF_8))
        snapshotStoreLocked(scope, addr)
        EncryptedCipherEnvelope(
            ciphertextB64 = Base64.encodeToString(ct.serialize(), Base64.NO_WRAP),
            signalMessageType = ct.type
        )
    }

    fun decryptFromPeer(
        userId: String,
        deviceId: String,
        peerUserId: String,
        ciphertextB64: String,
        signalMessageType: Int
    ): String? = synchronized(lock) {
        if (ciphertextB64.isBlank()) return null
        val scope = accountScopeHash(userId, deviceId)
        ensureInitialized(userId, deviceId)
        val store = activeStore ?: return null
        val addr = SignalProtocolAddress(peerUserId, 1)
        val raw = Base64.decode(ciphertextB64, Base64.NO_WRAP)
        val cipher = SessionCipher(store, addr)
        val plainBytes = runCatching {
            if (signalMessageType == CiphertextMessage.PREKEY_TYPE) {
                cipher.decrypt(PreKeySignalMessage(raw))
            } else {
                cipher.decrypt(SignalMessage(raw))
            }
        }.getOrElse {
            runCatching {
                if (signalMessageType == CiphertextMessage.PREKEY_TYPE) {
                    cipher.decrypt(SignalMessage(raw))
                } else {
                    cipher.decrypt(PreKeySignalMessage(raw))
                }
            }.getOrNull()
        } ?: return null

        snapshotStoreLocked(scope, addr)
        String(plainBytes, StandardCharsets.UTF_8)
    }

    private fun snapshotStoreLocked(scope: String, addr: SignalProtocolAddress) {
        val store = activeStore ?: return
        val cur = activeState ?: return
        val key = "${addr.name}#${addr.deviceId}"
        val nextSessions = cur.sessionsB64.toMutableMap()
        if (store.containsSession(addr)) {
            nextSessions[key] = Base64.encodeToString(store.loadSession(addr).serialize(), Base64.NO_WRAP)
        }
        val nextIds = cur.trustedIdentitiesB64.toMutableMap()
        store.getIdentity(addr)?.let { id ->
            nextIds[key] = Base64.encodeToString(id.serialize(), Base64.NO_WRAP)
        }
        val updated = cur.copy(sessionsB64 = nextSessions, trustedIdentitiesB64 = nextIds)
        activeState = updated
        persistStateLocked(scope, updated)
    }

    fun computeSafetyNumber(
        localUserId: String,
        localDeviceId: String,
        remoteUserId: String,
        remoteIdentityKeyB64: String
    ): String {
        val localKey = getLocalIdentityKeyB64(localUserId, localDeviceId)
        return NativeCoreEngine.computeSafetyNumber60(
            localUserId = localUserId,
            localIdentityB64 = localKey,
            remoteUserId = remoteUserId,
            remoteIdentityB64 = remoteIdentityKeyB64
        )
    }

    // PIN-encrypted backup wrapping (zero-knowledge envelope for backend /v1/e2ee/backup)
    fun createPinBackupEnvelope(
        userId: String,
        deviceId: String,
        pin: String,
        iterations: Int = 200_000
    ): Pair<String, String> = synchronized(lock) {
        val scope = accountScopeHash(userId, deviceId)
        val state = ensureInitialized(userId, deviceId).copy(hasConfiguredPinBackup = true)
        activeState = state
        persistStateLocked(scope, state)

        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val key = derivePinAesKey(pin, salt, iterations)
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val plain = stateAdapter.toJson(state).toByteArray(StandardCharsets.UTF_8)
        val encrypted = cipher.doFinal(plain)
        val packed = ByteArray(12 + encrypted.size)
        System.arraycopy(iv, 0, packed, 0, 12)
        System.arraycopy(encrypted, 0, packed, 12, encrypted.size)
        Base64.encodeToString(packed, Base64.NO_WRAP) to Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun restoreFromPinBackup(
        userId: String,
        deviceId: String,
        pin: String,
        encryptedBlobB64: String,
        saltB64: String,
        iterations: Int
    ): Boolean = synchronized(lock) {
        val scope = accountScopeHash(userId, deviceId)
        val packed = runCatching { Base64.decode(encryptedBlobB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val salt = runCatching { Base64.decode(saltB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        if (packed.size <= 12) return false
        val iv = packed.copyOfRange(0, 12)
        val ciphertext = packed.copyOfRange(12, packed.size)
        val key = derivePinAesKey(pin, salt, iterations.coerceIn(100_000, 600_000))
        val decrypted = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.doFinal(ciphertext)
        }.getOrNull() ?: return false

        val restored = runCatching {
            stateAdapter.fromJson(String(decrypted, StandardCharsets.UTF_8))
        }.getOrNull() ?: return false

        val finalState = restored.copy(hasConfiguredPinBackup = true)
        activeScopeHash = scope
        activeState = finalState
        activeStore = hydrateSignalStore(finalState)
        persistStateLocked(scope, finalState)
        true
    }

    // Linked-Device QR / Pairing Transfer Code
    fun exportLinkedDeviceTransferCode(userId: String, deviceId: String, pairingSecret: String): String {
        val (blob, salt) = createPinBackupEnvelope(userId, deviceId, pairingSecret, 120_000)
        return "TELEFAM-LINK-V1:$salt:$blob"
    }

    fun importLinkedDeviceTransferCode(
        userId: String,
        deviceId: String,
        pairingCode: String,
        pairingSecret: String
    ): Boolean {
        val parts = pairingCode.trim().split(":")
        if (parts.size != 3 || parts[0] != "TELEFAM-LINK-V1") return false
        return restoreFromPinBackup(userId, deviceId, pairingSecret, parts[2], parts[1], 120_000)
    }

    // Encrypt / decrypt voice audio blobs symmetrically; key+iv go inside the Signal envelope
    fun encryptVoiceBytes(rawAudio: ByteArray): Pair<ByteArray, VoiceKeyEnvelopePayload> {
        val rawKey = ByteArray(32).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(rawAudio)
        rawKey.let { /* keep only base64 in return object */ }
        val meta = VoiceKeyEnvelopePayload(
            caption = "Voice note",
            blobKeyB64 = Base64.encodeToString(rawKey, Base64.NO_WRAP),
            ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
        return encrypted to meta
    }

    fun decryptVoiceBytes(encrypted: ByteArray, metaJson: String): ByteArray? {
        val meta = runCatching { voiceKeyAdapter.fromJson(metaJson) }.getOrNull() ?: return null
        val keyBytes = runCatching { Base64.decode(meta.blobKeyB64, Base64.NO_WRAP) }.getOrNull() ?: return null
        val ivBytes = runCatching { Base64.decode(meta.ivB64, Base64.NO_WRAP) }.getOrNull() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, ivBytes))
            cipher.doFinal(encrypted)
        }.getOrNull()
    }

    fun encodeVoiceEnvelopeJson(meta: VoiceKeyEnvelopePayload): String = voiceKeyAdapter.toJson(meta)

    private fun derivePinAesKey(pin: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
