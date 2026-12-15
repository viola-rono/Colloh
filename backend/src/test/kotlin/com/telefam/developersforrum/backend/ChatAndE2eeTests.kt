package com.telefam.developersforrum.backend

import com.telefam.developersforrum.backend.config.SecurityConfig
import com.telefam.developersforrum.backend.data.InMemoryRlsRepository
import com.telefam.developersforrum.backend.model.*
import com.telefam.developersforrum.backend.security.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ChatAndE2eeTests {

    private val testConfig = SecurityConfig.fromEnvironment(allowEphemeralTestSecrets = true)

    private class ChatVerifier : IdentityAndAttestationVerifier {
        override fun verifyFirebasePhoneToken(firebaseIdToken: String): VerifiedPhoneIdentity? = when (firebaseIdToken) {
            "tok-alice" -> VerifiedPhoneIdentity("fb-chat-a", "+254712000101")
            "tok-bob" -> VerifiedPhoneIdentity("fb-chat-b", "+254712000102")
            else -> null
        }

        override fun verifyGoogleIdToken(idToken: String): VerifiedSocialIdentity? = null
        override fun verifyAppleIdToken(idToken: String, expectedNonce: String?): VerifiedSocialIdentity? = null
        override fun evaluateDeviceRisk(platform: String, attestationToken: String?, clientSignals: ClientRiskSignals) = DeviceRiskVerdict.TRUSTED
    }

    private fun signPop(method: String, path: String, body: String, kp: java.security.KeyPair): Triple<String, String, String> {
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonce = UUID.randomUUID().toString()
        val bodyHash = MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val canonical = "${method.uppercase()}\n$path\n$ts\n$nonce\n$bodyHash"
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(canonical.toByteArray(StandardCharsets.UTF_8))
        }.sign()
        return Triple(ts, nonce, Base64.getEncoder().encodeToString(sig))
    }

    @Test
    fun `e2ee bundle exchange, encrypted message idempotency, view-once voice auto-purge, and block enforcement`() = testApplication {
        val repo = InMemoryRlsRepository(SecurityPrimitives(testConfig.tokenPepper))
        application { telefamBackendModule(testConfig, repo, ChatVerifier()) }

        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        suspend fun authUser(tok: String, devId: String): AuthSessionResponse {
            val payload = Json.encodeToString(OtpVerifyRequest(tok, "KE", devId, "ANDROID", "att-ok", pubB64))
            val (ts, nonce, sig) = signPop("POST", "/v1/auth/otp/verify", payload, kp)
            val res = client.post("/v1/auth/otp/verify") {
                header("X-Telefam-Timestamp", ts)
                header("X-Telefam-Nonce", nonce)
                header("X-Telefam-Signature", sig)
                setBody(payload)
            }
            assertEquals(HttpStatusCode.OK, res.status)
            return Json.decodeFromString(res.bodyAsText())
        }

        val alice = authUser("tok-alice", "dev-alice-1")
        val bob = authUser("tok-bob", "dev-bob-1")

        // 1. Alice and Bob publish Signal PreKeyBundles; Alice fetches & atomically consumes Bob's OPK
        val bobBundleReq = PublishPreKeyBundleRequest(
            deviceId = "dev-bob-1",
            registrationId = 4421,
            identityKeyB64 = "BQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=",
            signedPreKeyId = 1,
            signedPreKeyB64 = "BQQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gISI=",
            signedPreKeySigB64 = "sig==",
            oneTimePreKeys = listOf(OneTimePreKeyDto(101, "opk101==")),
            kyberPreKeyId = 1,
            kyberPreKeyB64 = "kyberPub==",
            kyberPreKeySigB64 = "kyberSig=="
        )
        assertEquals(
            HttpStatusCode.OK,
            client.post("/v1/e2ee/bundles") {
                bearerAuth(bob.accessToken)
                setBody(Json.encodeToString(bobBundleReq))
            }.status
        )
        val fetchedFirst = Json.decodeFromString<PeerBundlesResponse>(
            client.get("/v1/e2ee/bundles/${bob.user.id}") { bearerAuth(alice.accessToken) }.bodyAsText()
        )
        assertEquals(1, fetchedFirst.bundles.size)
        assertNotNull(fetchedFirst.bundles.first().oneTimePreKey)
        val fetchedSecond = Json.decodeFromString<PeerBundlesResponse>(
            client.get("/v1/e2ee/bundles/${bob.user.id}") { bearerAuth(alice.accessToken) }.bodyAsText()
        )
        assertEquals(null, fetchedSecond.bundles.first().oneTimePreKey)

        // 2. Encrypted PIN backup + rate limit after 5 recovery attempts/hour
        assertEquals(
            HttpStatusCode.OK,
            client.put("/v1/e2ee/backup") {
                bearerAuth(alice.accessToken)
                setBody(Json.encodeToString(UpsertKeyBackupRequest("encBlob==", "salt==", 200_000, 1)))
            }.status
        )
        repeat(5) {
            val rec = client.post("/v1/e2ee/backup/recover") { bearerAuth(alice.accessToken) }
            assertEquals(HttpStatusCode.OK, rec.status)
            assertTrue(Json.decodeFromString<KeyBackupEnvelopeResponse>(rec.bodyAsText()).exists)
        }
        val lockedOut = client.post("/v1/e2ee/backup/recover") { bearerAuth(alice.accessToken) }
        assertEquals(HttpStatusCode.TooManyRequests, lockedOut.status)

        // 3. Direct chat open + idempotent E2EE message send + unread count + read sync
        val openRes = client.post("/v1/chats/direct/${bob.user.id}") { bearerAuth(alice.accessToken) }
        assertEquals(HttpStatusCode.OK, openRes.status)
        val conv = Json.decodeFromString<OpenDirectChatResponse>(openRes.bodyAsText())

        val sendReq = SendMessageRequest(
            clientMessageId = "client_msg_id_0001",
            senderDeviceId = "dev-alice-1",
            envelopeType = "TEXT",
            ciphertextB64 = "Y2lwaGVydGV4dC1zZWN1cmU=",
            signalMessageType = 3
        )
        val m1 = Json.decodeFromString<ChatMessageDto>(
            client.post("/v1/chats/${conv.conversationId}/messages") {
                bearerAuth(alice.accessToken)
                setBody(Json.encodeToString(sendReq))
            }.bodyAsText()
        )
        val m1Dup = Json.decodeFromString<ChatMessageDto>(
            client.post("/v1/chats/${conv.conversationId}/messages") {
                bearerAuth(alice.accessToken)
                setBody(Json.encodeToString(sendReq))
            }.bodyAsText()
        )
        assertEquals(m1.id, m1Dup.id)
        assertEquals(1L, m1.seq)

        val bobChats = Json.decodeFromString<ChatsPageResponse>(
            client.get("/v1/chats") { bearerAuth(bob.accessToken) }.bodyAsText()
        )
        assertEquals(1, bobChats.totalUnreadCount)
        assertEquals(1, bobChats.items.first().unreadCount)

        // 4. Disappearing messages setting update (24h = 86400s)
        val patchRes = client.patch("/v1/chats/${conv.conversationId}/settings") {
            bearerAuth(alice.accessToken)
            setBody(Json.encodeToString(UpdateChatSettingsRequest(isMuted = true, disappearingTtlSec = 86_400L)))
        }
        assertEquals(HttpStatusCode.OK, patchRes.status)
        val settings = Json.decodeFromString<ChatSettingsResponse>(patchRes.bodyAsText())
        assertTrue(settings.isMuted)
        assertEquals(86_400L, settings.disappearingTtlSec)

        // 5. Voice upload (valid MP4 ftyp header) + View-Once receiver-only consume & disk purge
        val fakeM4a = ByteArray(32).apply {
            this[4] = 'f'.code.toByte(); this[5] = 't'.code.toByte(); this[6] = 'y'.code.toByte(); this[7] = 'p'.code.toByte()
            this[8] = 'M'.code.toByte(); this[9] = '4'.code.toByte(); this[10] = 'A'.code.toByte(); this[11] = ' '.code.toByte()
        }
        val upRes = client.submitFormWithBinaryData(
            url = "/v1/chats/${conv.conversationId}/voice",
            formData = formData {
                append("viewOnce", "true")
                append("file", fakeM4a, Headers.build {
                    append(HttpHeaders.ContentType, "audio/mp4")
                    append(HttpHeaders.ContentDisposition, "filename=\"voice.m4a\"")
                })
            }
        ) {
            bearerAuth(alice.accessToken)
        }
        assertEquals(HttpStatusCode.OK, upRes.status)
        val voiceDto = Json.decodeFromString<VoiceUploadResponse>(upRes.bodyAsText())

        val voiceMsg = Json.decodeFromString<ChatMessageDto>(
            client.post("/v1/chats/${conv.conversationId}/messages") {
                bearerAuth(alice.accessToken)
                setBody(
                    Json.encodeToString(
                        SendMessageRequest(
                            clientMessageId = "client_voice_0001",
                            senderDeviceId = "dev-alice-1",
                            envelopeType = "VOICE",
                            ciphertextB64 = "dm9pY2U=",
                            mediaUrl = voiceDto.url,
                            mediaMime = voiceDto.mimeType,
                            durationMs = 2400,
                            waveformCsv = "20,45,80,35",
                            viewOnce = true
                        )
                    )
                )
            }.bodyAsText()
        )

        // Sender cannot consume their own View-Once message!
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/v1/chats/${conv.conversationId}/messages/${voiceMsg.id}/consume") {
                bearerAuth(alice.accessToken)
            }.status
        )
        // Receiver downloads, then consumes View-Once -> audio endpoint returns 410 Gone forever!
        assertEquals(
            HttpStatusCode.OK,
            client.get(voiceDto.url) { bearerAuth(bob.accessToken) }.status
        )
        assertEquals(
            HttpStatusCode.OK,
            client.post("/v1/chats/${conv.conversationId}/messages/${voiceMsg.id}/consume-view-once") {
                bearerAuth(bob.accessToken)
            }.status
        )
        assertEquals(
            HttpStatusCode.Gone,
            client.get(voiceDto.url) { bearerAuth(bob.accessToken) }.status
        )

        // 6. Blocking stops subsequent messages while keeping history readable
        assertEquals(HttpStatusCode.OK, client.post("/v1/users/${alice.user.id}/block") { bearerAuth(bob.accessToken) }.status)
        val blockedSend = client.post("/v1/chats/${conv.conversationId}/messages") {
            bearerAuth(alice.accessToken)
            setBody(
                Json.encodeToString(
                    SendMessageRequest(
                        clientMessageId = "client_blocked_msg_1",
                        senderDeviceId = "dev-alice-1",
                        envelopeType = "TEXT",
                        ciphertextB64 = "YmxvY2tlZA=="
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.Forbidden, blockedSend.status)
    }

    @Test
    fun `authenticated websocket streams real-time new messages`() = testApplication {
        val repo = InMemoryRlsRepository(SecurityPrimitives(testConfig.tokenPepper))
        application { telefamBackendModule(testConfig, repo, ChatVerifier()) }
        val wsClient = createClient { install(io.ktor.client.plugins.websocket.WebSockets) }

        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        suspend fun authUser(tok: String, devId: String): AuthSessionResponse {
            val payload = Json.encodeToString(OtpVerifyRequest(tok, "KE", devId, "ANDROID", "att-ok", pubB64))
            val (ts, nonce, sig) = signPop("POST", "/v1/auth/otp/verify", payload, kp)
            val res = client.post("/v1/auth/otp/verify") {
                header("X-Telefam-Timestamp", ts)
                header("X-Telefam-Nonce", nonce)
                header("X-Telefam-Signature", sig)
                setBody(payload)
            }
            return Json.decodeFromString(res.bodyAsText())
        }

        val alice = authUser("tok-alice", "dev-ws-a")
        val bob = authUser("tok-bob", "dev-ws-b")
        val conv = Json.decodeFromString<OpenDirectChatResponse>(
            client.post("/v1/chats/direct/${bob.user.id}") { bearerAuth(alice.accessToken) }.bodyAsText()
        )

        wsClient.webSocket(
            urlString = "/v1/ws/chat",
            request = { header(HttpHeaders.Authorization, "Bearer ${bob.accessToken}") }
        ) {
            val first = incoming.receive() as Frame.Text
            assertTrue(first.readText().contains("WS_CONNECTED"))

            client.post("/v1/chats/${conv.conversationId}/messages") {
                bearerAuth(alice.accessToken)
                setBody(
                    Json.encodeToString(
                        SendMessageRequest(
                            clientMessageId = "client_ws_msg_001",
                            senderDeviceId = "dev-ws-a",
                            envelopeType = "TEXT",
                            ciphertextB64 = "aGVsbG8td3M="
                        )
                    )
                )
            }

            val pushed = incoming.receive() as Frame.Text
            val frame = Json.decodeFromString<ChatWsServerFrame>(pushed.readText())
            assertEquals("MESSAGE_NEW", frame.type)
            assertEquals("client_ws_msg_001", frame.message?.clientMessageId)
        }
    }
}
