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

    @Test
    fun `message interactions enforce ownership, 3-pin cap, delete-for-me isolation, unread decrement on unsend, and realtime events`() = testApplication {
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
            assertEquals(HttpStatusCode.OK, res.status)
            return Json.decodeFromString(res.bodyAsText())
        }

        val alice = authUser("tok-alice", "dev-int-a")
        val bob = authUser("tok-bob", "dev-int-b")
        val conv = Json.decodeFromString<OpenDirectChatResponse>(
            client.post("/v1/chats/direct/${bob.user.id}") { bearerAuth(alice.accessToken) }.bodyAsText()
        )

        suspend fun sendMsg(sender: AuthSessionResponse, clientId: String, replyTo: String? = null, forward: String? = null): ChatMessageDto {
            val res = client.post("/v1/chats/${conv.conversationId}/messages") {
                bearerAuth(sender.accessToken)
                setBody(
                    Json.encodeToString(
                        SendMessageRequest(
                            clientMessageId = clientId,
                            senderDeviceId = "dev-int",
                            envelopeType = "TEXT",
                            ciphertextB64 = "Y2lwaGVy",
                            replyToMessageId = replyTo,
                            forwardedFromName = forward
                        )
                    )
                )
            }
            assertEquals(HttpStatusCode.OK, res.status)
            return Json.decodeFromString(res.bodyAsText())
        }

        val m1 = sendMsg(alice, "client_int_msg_1", forward = "<Jane> Doe\u200B")
        assertEquals("Jane Doe", m1.forwardedFromName)
        val m2 = sendMsg(alice, "client_int_msg_2", replyTo = m1.id)
        assertEquals(m1.id, m2.replyToMessageId)
        val m3 = sendMsg(alice, "client_int_msg_3")
        val m4 = sendMsg(alice, "client_int_msg_4")

        // Verify Bob currently has 4 unread messages
        val bobChatsBefore = Json.decodeFromString<ChatsPageResponse>(
            client.get("/v1/chats") { bearerAuth(bob.accessToken) }.bodyAsText()
        )
        assertEquals(4, bobChatsBefore.items.first().unreadCount)
        assertEquals(4, bobChatsBefore.totalUnreadCount)

        // Reactions: invalid string rejected (400), emoji accepted & toggled
        val badReact = client.put("/v1/chats/${conv.conversationId}/messages/${m1.id}/reaction") {
            bearerAuth(bob.accessToken)
            setBody(Json.encodeToString(ReactMessageRequest("<script>")))
        }
        assertEquals(HttpStatusCode.BadRequest, badReact.status)

        val reactRes = Json.decodeFromString<ReactMessageResponse>(
            client.put("/v1/chats/${conv.conversationId}/messages/${m1.id}/reaction") {
                bearerAuth(bob.accessToken)
                setBody(Json.encodeToString(ReactMessageRequest("🔥")))
            }.bodyAsText()
        )
        assertEquals(1, reactRes.reactions.size)
        assertEquals("🔥", reactRes.reactions.first().emoji)

        // Toggle same reaction off
        val reactOff = Json.decodeFromString<ReactMessageResponse>(
            client.put("/v1/chats/${conv.conversationId}/messages/${m1.id}/reaction") {
                bearerAuth(bob.accessToken)
                setBody(Json.encodeToString(ReactMessageRequest("🔥")))
            }.bodyAsText()
        )
        assertEquals(0, reactOff.reactions.size)

        // Edit: Bob cannot edit Alice's message (403); Alice can edit her own message -> editedAtEpochMs populated
        val peerEdit = client.patch("/v1/chats/${conv.conversationId}/messages/${m1.id}") {
            bearerAuth(bob.accessToken)
            setBody(Json.encodeToString(EditMessageRequest("aGFja2Vk", 3)))
        }
        assertEquals(HttpStatusCode.Forbidden, peerEdit.status)

        val editedM1 = Json.decodeFromString<ChatMessageDto>(
            client.patch("/v1/chats/${conv.conversationId}/messages/${m1.id}") {
                bearerAuth(alice.accessToken)
                setBody(Json.encodeToString(EditMessageRequest("ZWRpdGVk", 3)))
            }.bodyAsText()
        )
        assertNotNull(editedM1.editedAtEpochMs)
        assertEquals("ZWRpdGVk", editedM1.ciphertextB64)

        // Pinning: max 3 pins -> 4th returns 409 PIN_LIMIT_REACHED -> replaceOldest swaps out m1
        for (mid in listOf(m1.id, m2.id, m3.id)) {
            assertEquals(
                HttpStatusCode.OK,
                client.post("/v1/chats/${conv.conversationId}/messages/$mid/pin") {
                    bearerAuth(alice.accessToken)
                    setBody(Json.encodeToString(PinMessageRequest(replaceOldest = false)))
                }.status
            )
        }
        val pin4Conflict = client.post("/v1/chats/${conv.conversationId}/messages/${m4.id}/pin") {
            bearerAuth(alice.accessToken)
            setBody(Json.encodeToString(PinMessageRequest(replaceOldest = false)))
        }
        assertEquals(HttpStatusCode.Conflict, pin4Conflict.status)
        assertEquals("PIN_LIMIT_REACHED", Json.decodeFromString<ApiErrorResponse>(pin4Conflict.bodyAsText()).actionCode)

        val pin4Replaced = Json.decodeFromString<PinMessagesResponse>(
            client.post("/v1/chats/${conv.conversationId}/messages/${m4.id}/pin") {
                bearerAuth(alice.accessToken)
                setBody(Json.encodeToString(PinMessageRequest(replaceOldest = true)))
            }.bodyAsText()
        )
        assertEquals(listOf(m2.id, m3.id, m4.id), pin4Replaced.pinnedMessages.map { it.messageId })

        val unpinned = Json.decodeFromString<PinMessagesResponse>(
            client.delete("/v1/chats/${conv.conversationId}/messages/${m2.id}/pin") {
                bearerAuth(bob.accessToken)
            }.bodyAsText()
        )
        assertEquals(listOf(m3.id, m4.id), unpinned.pinnedMessages.map { it.messageId })

        // Delete for me: Bob deletes m2 for himself -> hidden for Bob, still visible for Alice
        val delForMe = Json.decodeFromString<DeleteMessageResponse>(
            client.delete("/v1/chats/${conv.conversationId}/messages/${m2.id}?scope=me") {
                bearerAuth(bob.accessToken)
            }.bodyAsText()
        )
        assertEquals("me", delForMe.scope)
        assertEquals(3, delForMe.unreadCount)

        val bobMsgs = Json.decodeFromString<ChatMessagesPageResponse>(
            client.get("/v1/chats/${conv.conversationId}/messages") { bearerAuth(bob.accessToken) }.bodyAsText()
        )
        assertFalse(bobMsgs.items.any { it.id == m2.id })
        val aliceMsgs = Json.decodeFromString<ChatMessagesPageResponse>(
            client.get("/v1/chats/${conv.conversationId}/messages") { bearerAuth(alice.accessToken) }.bodyAsText()
        )
        assertTrue(aliceMsgs.items.any { it.id == m2.id })

        // Unsend for everyone: Bob cannot unsend Alice's message; Alice unsends m4 -> Bob gets WS MESSAGE_UNSENT + unread decrements!
        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/v1/chats/${conv.conversationId}/messages/${m4.id}?scope=everyone") {
                bearerAuth(bob.accessToken)
            }.status
        )

        wsClient.webSocket(
            urlString = "/v1/ws/chat",
            request = { header(HttpHeaders.Authorization, "Bearer ${bob.accessToken}") }
        ) {
            assertTrue((incoming.receive() as Frame.Text).readText().contains("WS_CONNECTED"))

            val unsentRes = Json.decodeFromString<DeleteMessageResponse>(
                client.delete("/v1/chats/${conv.conversationId}/messages/${m4.id}?scope=everyone") {
                    bearerAuth(alice.accessToken)
                }.bodyAsText()
            )
            assertEquals("everyone", unsentRes.scope)

            val wsFrame = Json.decodeFromString<ChatWsServerFrame>((incoming.receive() as Frame.Text).readText())
            assertEquals("MESSAGE_UNSENT", wsFrame.type)
            assertEquals(m4.id, wsFrame.messageId)
            assertEquals(2, wsFrame.unreadCount)
            assertEquals(2, wsFrame.totalUnreadCount)
            assertFalse(wsFrame.pinnedMessages.orEmpty().any { it.messageId == m4.id })
        }

        val bobChatsAfterUnsend = Json.decodeFromString<ChatsPageResponse>(
            client.get("/v1/chats") { bearerAuth(bob.accessToken) }.bodyAsText()
        )
        assertEquals(2, bobChatsAfterUnsend.totalUnreadCount)
    }
}
