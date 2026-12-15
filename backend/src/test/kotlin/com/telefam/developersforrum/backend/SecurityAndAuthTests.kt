package com.telefam.developersforrum.backend

import com.telefam.developersforrum.backend.config.SecurityConfig
import com.telefam.developersforrum.backend.data.InMemoryRlsRepository
import com.telefam.developersforrum.backend.model.*
import com.telefam.developersforrum.backend.security.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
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
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SecurityAndAuthTests {

    private val testConfig = SecurityConfig.fromEnvironment(allowEphemeralTestSecrets = true)

    private class FakeIdentityVerifier : IdentityAndAttestationVerifier {
        override fun verifyFirebasePhoneToken(firebaseIdToken: String): VerifiedPhoneIdentity? {
            return if (firebaseIdToken == "valid-firebase-phone-token") {
                VerifiedPhoneIdentity(firebaseUid = "fb-uid-1", phoneE164 = "+254712345678")
            } else null
        }

        override fun verifyGoogleIdToken(idToken: String): VerifiedSocialIdentity? {
            return if (idToken == "valid-google-token") {
                VerifiedSocialIdentity("google", "google-sub-1", "fb-g-1", "Ada Lovelace", null, true)
            } else null
        }

        override fun verifyAppleIdToken(idToken: String, expectedNonce: String?): VerifiedSocialIdentity? {
            return if (idToken == "valid-apple-token") {
                VerifiedSocialIdentity("apple", "apple-sub-1", null, "Grace Hopper", null, true)
            } else null
        }

        override fun evaluateDeviceRisk(
            platform: String,
            attestationToken: String?,
            clientSignals: ClientRiskSignals
        ): DeviceRiskVerdict {
            return if (clientSignals.suspectedTamper) DeviceRiskVerdict.WARNED else DeviceRiskVerdict.TRUSTED
        }
    }

    private fun generateDeviceKeyPair() = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private fun signPop(
        method: String,
        path: String,
        body: String,
        keyPair: java.security.KeyPair
    ): Triple<String, String, String> {
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonce = UUID.randomUUID().toString()
        val bodyHash = MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val canonical = "${method.uppercase()}\n$path\n$ts\n$nonce\n$bodyHash"
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(canonical.toByteArray(StandardCharsets.UTF_8))
        }.sign()
        return Triple(ts, nonce, Base64.getEncoder().encodeToString(sig))
    }

    @Test
    fun `unauthenticated protected routes return masked 401 without leaking details`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val res = client.get("/v1/profile/me")
        assertEquals(HttpStatusCode.Unauthorized, res.status)
        val body = res.bodyAsText()
        assertTrue(body.contains("Error has occurred, try again"))
        assertFalse(body.contains("Exception"))
        assertFalse(body.contains("JWT"))
    }

    @Test
    fun `otp rate limiter enforces max 2 sends per hour per device, IP, and phone`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        // 1st & 2nd requests succeed
        repeat(2) { idx ->
            val payload = Json.encodeToString(
                OtpChallengeRequest("+254712345678", "KE", "device-A", "ANDROID", "att-ok", pubB64)
            )
            val (ts, nonce, sig) = signPop("POST", "/v1/auth/otp/challenge", payload, kp)
            val res = client.post("/v1/auth/otp/challenge") {
                header("X-Telefam-Timestamp", ts)
                header("X-Telefam-Nonce", nonce)
                header("X-Telefam-Signature", sig)
                header("X-Forwarded-For", "198.51.100.10")
                setBody(payload)
            }
            assertEquals(HttpStatusCode.OK, res.status, "Attempt $idx should pass")
        }

        // 3rd attempt from DIFFERENT device and IP for the SAME phone must still be rate-limited!
        val payload3 = Json.encodeToString(
            OtpChallengeRequest("+254712345678", "KE", "device-B", "ANDROID", "att-ok", pubB64)
        )
        val (ts3, nonce3, sig3) = signPop("POST", "/v1/auth/otp/challenge", payload3, kp)
        val res3 = client.post("/v1/auth/otp/challenge") {
            header("X-Telefam-Timestamp", ts3)
            header("X-Telefam-Nonce", nonce3)
            header("X-Telefam-Signature", sig3)
            header("X-Forwarded-For", "203.0.113.99")
            setBody(payload3)
        }
        assertEquals(HttpStatusCode.TooManyRequests, res3.status)
        val err = Json.decodeFromString<ApiErrorResponse>(res3.bodyAsText())
        assertTrue((err.retryAfterSeconds ?: 0L) > 0L)
    }

    @Test
    fun `suspected tamper device is blocked from requesting OTP`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val payload = Json.encodeToString(
            OtpChallengeRequest("+254712345678", "KE", "rooted-dev", "ANDROID", null, pubB64, ClientRiskSignals("ROOTED", true))
        )
        val (ts, nonce, sig) = signPop("POST", "/v1/auth/otp/challenge", payload, kp)
        val res = client.post("/v1/auth/otp/challenge") {
            header("X-Telefam-Timestamp", ts)
            header("X-Telefam-Nonce", nonce)
            header("X-Telefam-Signature", sig)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.Forbidden, res.status)
    }

    @Test
    fun `google auth verifies token server-side and refresh rotation detects token theft`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val authPayload = Json.encodeToString(
            SocialAuthRequest("valid-google-token", null, "KE", "device-1", "ANDROID", "att-ok", pubB64)
        )
        val (ts, nonce, sig) = signPop("POST", "/v1/auth/google", authPayload, kp)
        val authRes = client.post("/v1/auth/google") {
            header("X-Telefam-Timestamp", ts)
            header("X-Telefam-Nonce", nonce)
            header("X-Telefam-Signature", sig)
            setBody(authPayload)
        }
        assertEquals(HttpStatusCode.OK, authRes.status)
        val session = Json.decodeFromString<AuthSessionResponse>(authRes.bodyAsText())

        // Verify authenticated profile access works
        val profileRes = client.get("/v1/profile/me") {
            bearerAuth(session.accessToken)
        }
        assertEquals(HttpStatusCode.OK, profileRes.status)

        // Rotate refresh token once -> succeeds with new refresh token
        val refreshRes1 = client.post("/v1/auth/refresh") {
            setBody(Json.encodeToString(RefreshTokenRequest(session.refreshToken, "device-1")))
        }
        assertEquals(HttpStatusCode.OK, refreshRes1.status)
        val rotated = Json.decodeFromString<AuthSessionResponse>(refreshRes1.bodyAsText())
        assertNotEquals(session.refreshToken, rotated.refreshToken)

        // Replaying the OLD refresh token revokes the entire token family!
        val replayRes = client.post("/v1/auth/refresh") {
            setBody(Json.encodeToString(RefreshTokenRequest(session.refreshToken, "device-1")))
        }
        assertEquals(HttpStatusCode.Unauthorized, replayRes.status)

        // Even the newly rotated refresh token and active access token are now revoked!
        val postRevokeRefresh = client.post("/v1/auth/refresh") {
            setBody(Json.encodeToString(RefreshTokenRequest(rotated.refreshToken, "device-1")))
        }
        assertEquals(HttpStatusCode.Unauthorized, postRevokeRefresh.status)
        val postRevokeProfile = client.get("/v1/profile/me") {
            bearerAuth(rotated.accessToken)
        }
        assertEquals(HttpStatusCode.Unauthorized, postRevokeProfile.status)
    }

    @Test
    fun `replay nonce on PoP signature is rejected`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val payload = Json.encodeToString(
            SocialAuthRequest("valid-google-token", null, "KE", "device-1", "ANDROID", "att-ok", pubB64)
        )
        val (ts, nonce, sig) = signPop("POST", "/v1/auth/google", payload, kp)
        val first = client.post("/v1/auth/google") {
            header("X-Telefam-Timestamp", ts)
            header("X-Telefam-Nonce", nonce)
            header("X-Telefam-Signature", sig)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.OK, first.status)

        val replay = client.post("/v1/auth/google") {
            header("X-Telefam-Timestamp", ts)
            header("X-Telefam-Nonce", nonce)
            header("X-Telefam-Signature", sig)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.Unauthorized, replay.status)
    }

    @Test
    fun `phone otp verify, apple auth, and logout revoke active session`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        val otpPayload = Json.encodeToString(
            OtpVerifyRequest("valid-firebase-phone-token", "KE", "device-phone", "ANDROID", "att-ok", pubB64)
        )
        val (ts1, nonce1, sig1) = signPop("POST", "/v1/auth/otp/verify", otpPayload, kp)
        val otpRes = client.post("/v1/auth/otp/verify") {
            header("X-Telefam-Timestamp", ts1)
            header("X-Telefam-Nonce", nonce1)
            header("X-Telefam-Signature", sig1)
            setBody(otpPayload)
        }
        assertEquals(HttpStatusCode.OK, otpRes.status)
        val phoneSession = Json.decodeFromString<AuthSessionResponse>(otpRes.bodyAsText())
        assertEquals("+254••••78", phoneSession.user.phoneMasked)

        val applePayload = Json.encodeToString(
            SocialAuthRequest("valid-apple-token", "nonce-apple", "US", "device-ios", "IOS", "appattest:1", pubB64)
        )
        val (ts2, nonce2, sig2) = signPop("POST", "/v1/auth/apple", applePayload, kp)
        val appleRes = client.post("/v1/auth/apple") {
            header("X-Telefam-Timestamp", ts2)
            header("X-Telefam-Nonce", nonce2)
            header("X-Telefam-Signature", sig2)
            setBody(applePayload)
        }
        assertEquals(HttpStatusCode.OK, appleRes.status)
        val appleSession = Json.decodeFromString<AuthSessionResponse>(appleRes.bodyAsText())

        val logoutRes = client.post("/v1/auth/logout") {
            bearerAuth(appleSession.accessToken)
        }
        assertEquals(HttpStatusCode.OK, logoutRes.status)

        val afterLogout = client.get("/v1/home/bootstrap") {
            bearerAuth(appleSession.accessToken)
        }
        assertEquals(HttpStatusCode.Unauthorized, afterLogout.status)
    }

    @Test
    fun `profile defaults, input sanitization, age 13+ check, and media sanitization enforce zero trust`() = testApplication {
        application { telefamBackendModule(testConfig, InMemoryRlsRepository(), FakeIdentityVerifier()) }
        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        // Google auth prefixes "Google ", auto-generates username, and captures suggested country
        val gPayload = Json.encodeToString(
            SocialAuthRequest("valid-google-token", null, "ke", "device-g", "ANDROID", "att-ok", pubB64)
        )
        val (ts, nonce, sig) = signPop("POST", "/v1/auth/google", gPayload, kp)
        val gRes = client.post("/v1/auth/google") {
            header("X-Telefam-Timestamp", ts)
            header("X-Telefam-Nonce", nonce)
            header("X-Telefam-Signature", sig)
            setBody(gPayload)
        }
        assertEquals(HttpStatusCode.OK, gRes.status)
        val gSession = Json.decodeFromString<AuthSessionResponse>(gRes.bodyAsText())
        assertTrue(gSession.user.displayName.startsWith("Google "))
        assertTrue(gSession.user.username.startsWith("google"))
        assertEquals("KE", gSession.user.countryIso)

        // Age under 13 rejected
        val underageRes = client.put("/v1/profile/me") {
            bearerAuth(gSession.accessToken)
            setBody(Json.encodeToString(UpdateProfileRequest("Google Ada", "ada_dev", "Bio", "2020-01-01", "Female", "KE")))
        }
        assertEquals(HttpStatusCode.BadRequest, underageRes.status)

        // Valid sanitized profile update succeeds and strips <script> tags
        val okProfileRes = client.put("/v1/profile/me") {
            bearerAuth(gSession.accessToken)
            setBody(Json.encodeToString(UpdateProfileRequest("Ada <Dev>", "@Ada_Dev!", "Code <script>alert(1)</script>", "2000-05-10", "Female", "KE")))
        }
        assertEquals(HttpStatusCode.OK, okProfileRes.status)
        val updated = Json.decodeFromString<UserProfileDto>(okProfileRes.bodyAsText())
        assertEquals("Ada Dev", updated.displayName)
        assertEquals("ada_dev", updated.username)
        assertFalse(updated.bio.contains("<"))

        // Suspicious signal on Google-authenticated unverified phone account triggers STEP_UP_PHONE_REQUIRED
        val suspiciousRes = client.put("/v1/profile/me") {
            bearerAuth(gSession.accessToken)
            header("X-Telefam-Risk-Signal", "SUSPICIOUS")
            setBody(Json.encodeToString(UpdateProfileRequest("Ada Dev", "ada_dev", "Bio", "2000-05-10", "Female", "KE")))
        }
        assertEquals(HttpStatusCode.Forbidden, suspiciousRes.status)
        val stepUpErr = Json.decodeFromString<ApiErrorResponse>(suspiciousRes.bodyAsText())
        assertEquals("STEP_UP_PHONE_REQUIRED", stepUpErr.actionCode)

        // Link phone number clears step-up gate
        val linkPayload = Json.encodeToString(
            LinkPhoneRequest("valid-firebase-phone-token", "KE", "device-g", "ANDROID", "att-ok", pubB64)
        )
        val (lts, lnonce, lsig) = signPop("POST", "/v1/auth/phone/link", linkPayload, kp)
        val linkRes = client.post("/v1/auth/phone/link") {
            bearerAuth(gSession.accessToken)
            header("X-Telefam-Timestamp", lts)
            header("X-Telefam-Nonce", lnonce)
            header("X-Telefam-Signature", lsig)
            setBody(linkPayload)
        }
        assertEquals(HttpStatusCode.OK, linkRes.status)
        val linkedUser = Json.decodeFromString<UserProfileDto>(linkRes.bodyAsText())
        assertTrue(linkedUser.phoneVerified)

        // Media sanitizer rejects SVG disguised as image/jpeg
        val svgPayload = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".toByteArray()
        val badUpload = client.post("/v1/profile/media") {
            bearerAuth(gSession.accessToken)
            setBody(
                io.ktor.client.request.forms.MultiPartFormDataContent(
                    io.ktor.client.request.forms.formData {
                        append("kind", "AVATAR")
                        append("slotIndex", "0")
                        append("image", svgPayload, Headers.build {
                            append(HttpHeaders.ContentType, "image/jpeg")
                            append(HttpHeaders.ContentDisposition, "filename=\"evil.jpg\"")
                        })
                    }
                )
            )
        }
        assertEquals(HttpStatusCode.BadRequest, badUpload.status)

        // Valid PNG image is decoded, stripped, re-encoded to compressed JPEG, renamed UUID, and served safely
        val img = java.awt.image.BufferedImage(120, 120, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val pngBytes = java.io.ByteArrayOutputStream().apply {
            javax.imageio.ImageIO.write(img, "png", this)
        }.toByteArray()

        val goodUpload = client.post("/v1/profile/media") {
            bearerAuth(gSession.accessToken)
            setBody(
                io.ktor.client.request.forms.MultiPartFormDataContent(
                    io.ktor.client.request.forms.formData {
                        append("kind", "BACKGROUND")
                        append("slotIndex", "0")
                        append("image", pngBytes, Headers.build {
                            append(HttpHeaders.ContentType, "image/png")
                            append(HttpHeaders.ContentDisposition, "filename=\"../../secret.png\"")
                        })
                    }
                )
            )
        }
        assertEquals(HttpStatusCode.OK, goodUpload.status)
        val uploadResp = Json.decodeFromString<MediaUploadResponse>(goodUpload.bodyAsText())
        assertTrue(uploadResp.url.startsWith("/v1/media/"))
        assertTrue(uploadResp.url.contains("exp=") && uploadResp.url.contains("sig="))
        assertEquals(1, uploadResp.backgroundPhotos.size)

        // Unsigned or tampered media URLs must be rejected with 403 Forbidden
        val unsignedPath = uploadResp.url.substringBefore('?')
        val unsignedRes = client.get(unsignedPath)
        assertEquals(HttpStatusCode.Forbidden, unsignedRes.status)

        val tamperedRes = client.get("${uploadResp.url.substringBefore("&sig=")}&sig=${"0".repeat(64)}")
        assertEquals(HttpStatusCode.Forbidden, tamperedRes.status)

        val fetchedMedia = client.get(uploadResp.url)
        assertEquals(HttpStatusCode.OK, fetchedMedia.status)
        assertEquals("nosniff", fetchedMedia.headers["X-Content-Type-Options"])
    }

    @Test
    fun `contacts directory enforces signed avatars, suggestion ranking, friendship state, zero PII, and follow rate limits`() = testApplication {
        val repo = InMemoryRlsRepository(SecurityPrimitives(testConfig.tokenPepper))
        val verifier = object : IdentityAndAttestationVerifier {
            override fun verifyFirebasePhoneToken(firebaseIdToken: String): VerifiedPhoneIdentity? {
                return when (firebaseIdToken) {
                    "tok-viewer" -> VerifiedPhoneIdentity("fb-viewer", "+254711000001")
                    "tok-peer1" -> VerifiedPhoneIdentity("fb-peer1", "+254711000002")
                    "tok-peer2" -> VerifiedPhoneIdentity("fb-peer2", "+14155550101")
                    else -> null
                }
            }
            override fun verifyGoogleIdToken(idToken: String): VerifiedSocialIdentity? = null
            override fun verifyAppleIdToken(idToken: String, expectedNonce: String?): VerifiedSocialIdentity? = null
            override fun evaluateDeviceRisk(platform: String, attestationToken: String?, clientSignals: ClientRiskSignals): DeviceRiskVerdict = DeviceRiskVerdict.TRUSTED
        }
        application { telefamBackendModule(testConfig, repo, verifier) }

        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        suspend fun signInPhone(tok: String, country: String, device: String): AuthSessionResponse {
            val payload = Json.encodeToString(OtpVerifyRequest(tok, country, device, "ANDROID", "att-ok", pubB64))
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

        val viewer = signInPhone("tok-viewer", "KE", "dev-v")
        val peer1 = signInPhone("tok-peer1", "KE", "dev-p1")
        val peer2 = signInPhone("tok-peer2", "US", "dev-p2")

        // Update peer display names and usernames
        assertEquals(
            HttpStatusCode.OK,
            client.put("/v1/profile/me") {
                bearerAuth(peer1.accessToken)
                setBody(Json.encodeToString(UpdateProfileRequest("Collins Rono", "collins_ke", "", "2000-01-01", "Male", "KE")))
            }.status
        )
        assertEquals(
            HttpStatusCode.OK,
            client.put("/v1/profile/me") {
                bearerAuth(peer2.accessToken)
                setBody(Json.encodeToString(UpdateProfileRequest("Maxine Lavoo", "maxine_us", "", "1999-05-12", "Female", "US")))
            }.status
        )

        // Peer 1 follows Viewer -> Viewer should see Follow Back (followsMe = true, iFollow = false) & peer1 ranks higher than peer2
        val p1FollowViewer = client.post("/v1/contacts/follow") {
            bearerAuth(peer1.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(viewer.user.id, true, "idem_peer1_follows_viewer_1")))
        }
        assertEquals(HttpStatusCode.OK, p1FollowViewer.status)

        val listRes = client.get("/v1/contacts?tab=ALL&sort=DEFAULT&limit=20&offset=0") {
            bearerAuth(viewer.accessToken)
        }
        assertEquals(HttpStatusCode.OK, listRes.status)
        val rawBody = listRes.bodyAsText()
        assertFalse(rawBody.contains("+254711"))
        assertFalse(rawBody.contains("2000-01-01"))
        val page = Json.decodeFromString<ContactsPageResponse>(rawBody)
        assertEquals(2, page.items.size)
        assertEquals(peer1.user.id, page.items.first().id)
        assertTrue(page.items.first().followsMe)
        assertFalse(page.items.first().iFollow)
        assertFalse(page.items.first().isFriend)

        // Search by country name ("Kenya") returns peer1 only
        val kenyaRes = client.get("/v1/contacts?tab=ALL&q=Kenya") {
            bearerAuth(viewer.accessToken)
        }
        val kenyaPage = Json.decodeFromString<ContactsPageResponse>(kenyaRes.bodyAsText())
        assertEquals(1, kenyaPage.items.size)
        assertEquals("collins_ke", kenyaPage.items.first().username)

        // Viewer cannot follow self
        val selfFollow = client.post("/v1/contacts/follow") {
            bearerAuth(viewer.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(viewer.user.id, true, "idem_self_follow_1234")))
        }
        assertEquals(HttpStatusCode.BadRequest, selfFollow.status)

        // Viewer follows Peer 1 back -> isFriend becomes true; idempotency retry succeeds without consuming extra quota
        val mutualPayload = Json.encodeToString(FollowMutationRequest(peer1.user.id, true, "idem_viewer_follow_p1_key1"))
        val followBackRes = client.post("/v1/contacts/follow") {
            bearerAuth(viewer.accessToken)
            setBody(mutualPayload)
        }
        assertEquals(HttpStatusCode.OK, followBackRes.status)
        val mutDto = Json.decodeFromString<FollowMutationResponse>(followBackRes.bodyAsText())
        assertTrue(mutDto.iFollow)
        assertTrue(mutDto.followsMe)
        assertTrue(mutDto.isFriend)

        // Idempotent replay with same key returns same success and consumes 0 extra quota
        val replayRes = client.post("/v1/contacts/follow") {
            bearerAuth(viewer.accessToken)
            setBody(mutualPayload)
        }
        assertEquals(HttpStatusCode.OK, replayRes.status)

        // Remaining 9 distinct follow mutations within 60s succeed (1 + 9 = 10 total/min), 11th returns 429 with exact copy
        for (i in 2..10) {
            val res = client.post("/v1/contacts/follow") {
                bearerAuth(viewer.accessToken)
                setBody(Json.encodeToString(FollowMutationRequest(peer2.user.id, i % 2 == 0, "idem_viewer_quota_$i")))
            }
            assertEquals(HttpStatusCode.OK, res.status, "Action $i should be within 10/min limit")
        }
        val limitedRes = client.post("/v1/contacts/follow") {
            bearerAuth(viewer.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(peer2.user.id, true, "idem_viewer_quota_11")))
        }
        assertEquals(HttpStatusCode.TooManyRequests, limitedRes.status)
        val err = Json.decodeFromString<ApiErrorResponse>(limitedRes.bodyAsText())
        assertEquals("Error has occurred, try again later", err.error)
        assertTrue((err.retryAfterSeconds ?: 0L) > 0L)
    }

    @Test
    fun `postgresql migrations enable and force RLS on every table including V2, V3, and V4`() {
        val sql1 = this::class.java.classLoader
            .getResource("db/migration/V1__telefam_rls_schema.sql")!!
            .readText()
        val sql2 = this::class.java.classLoader
            .getResource("db/migration/V2__profile_and_media_rls.sql")!!
            .readText()
        val sql3 = this::class.java.classLoader
            .getResource("db/migration/V3__contacts_follow_rls.sql")!!
            .readText()
        val sql4 = this::class.java.classLoader
            .getResource("db/migration/V4__profile_nicknames_blocks_reports_realtime_rls.sql")!!
            .readText()
        val sql5 = this::class.java.classLoader
            .getResource("db/migration/V5__chats_e2ee_messages_rls.sql")!!
            .readText()
        val combined = sql1 + "\n" + sql2 + "\n" + sql3 + "\n" + sql4 + "\n" + sql5
        val requiredTables = listOf(
            "users",
            "auth_sessions",
            "refresh_tokens",
            "otp_rate_limits",
            "device_attestations",
            "audit_logs",
            "media_assets",
            "api_rate_limits",
            "user_follows",
            "follow_idempotency",
            "user_nicknames",
            "user_blocks",
            "user_reports",
            "e2ee_device_bundles",
            "e2ee_one_time_prekeys",
            "e2ee_key_backups",
            "conversations",
            "conversation_participants",
            "encrypted_messages",
            "encrypted_voice_blobs"
        )
        for (table in requiredTables) {
            assertTrue(combined.contains("ALTER TABLE $table ENABLE ROW LEVEL SECURITY"), "Missing ENABLE RLS on $table")
            assertTrue(combined.contains("ALTER TABLE $table FORCE ROW LEVEL SECURITY"), "Missing FORCE RLS on $table")
        }
    }

    @Test
    fun `public profile enforces private nicknames, bidirectional block isolation, connections lists, and multi-step report limits`() = testApplication {
        val repo = InMemoryRlsRepository(SecurityPrimitives(testConfig.tokenPepper))
        val verifier = object : IdentityAndAttestationVerifier {
            override fun verifyFirebasePhoneToken(firebaseIdToken: String): VerifiedPhoneIdentity? {
                return when (firebaseIdToken) {
                    "tok-alice" -> VerifiedPhoneIdentity("fb-alice", "+254711000010")
                    "tok-bob" -> VerifiedPhoneIdentity("fb-bob", "+254711000011")
                    "tok-carol" -> VerifiedPhoneIdentity("fb-carol", "+254711000012")
                    else -> null
                }
            }
            override fun verifyGoogleIdToken(idToken: String): VerifiedSocialIdentity? = null
            override fun verifyAppleIdToken(idToken: String, expectedNonce: String?): VerifiedSocialIdentity? = null
            override fun evaluateDeviceRisk(platform: String, attestationToken: String?, clientSignals: ClientRiskSignals): DeviceRiskVerdict = DeviceRiskVerdict.TRUSTED
        }
        application { telefamBackendModule(testConfig, repo, verifier) }

        val kp = generateDeviceKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        suspend fun signInPhone(tok: String, dev: String): AuthSessionResponse {
            val payload = Json.encodeToString(OtpVerifyRequest(tok, "KE", dev, "ANDROID", "att-ok", pubB64))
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

        val alice = signInPhone("tok-alice", "dev-a")
        val bob = signInPhone("tok-bob", "dev-b")
        val carol = signInPhone("tok-carol", "dev-c")

        client.put("/v1/profile/me") {
            bearerAuth(alice.accessToken)
            setBody(Json.encodeToString(UpdateProfileRequest("Alice Beauty", "alice_dev", "Stay positive", "1998-04-12", "Female", "KE")))
        }
        client.put("/v1/profile/me") {
            bearerAuth(bob.accessToken)
            setBody(Json.encodeToString(UpdateProfileRequest("Bob Builder", "bob_dev", "Kotlin", "1996-02-01", "Male", "KE")))
        }
        client.put("/v1/profile/me") {
            bearerAuth(carol.accessToken)
            setBody(Json.encodeToString(UpdateProfileRequest("Carol Designer", "carol_dev", "Compose", "1999-08-20", "Female", "KE")))
        }

        // Bob and Carol follow Alice; Alice follows Carol
        client.post("/v1/contacts/follow") {
            bearerAuth(bob.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(alice.user.id, true, "idem_bob_follow_alice")))
        }
        client.post("/v1/contacts/follow") {
            bearerAuth(carol.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(alice.user.id, true, "idem_carol_follow_alice")))
        }
        client.post("/v1/contacts/follow") {
            bearerAuth(alice.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(carol.user.id, true, "idem_alice_follow_carol")))
        }

        // Owner profile carries real follower & following counts
        val ownerRes = client.get("/v1/profile/me") { bearerAuth(alice.accessToken) }
        val ownerDto = Json.decodeFromString<UserProfileDto>(ownerRes.bodyAsText())
        assertEquals(2L, ownerDto.followersCount)
        assertEquals(1L, ownerDto.followingCount)

        // Bob sets a private nickname for Alice -> Bob sees it, Carol & Alice NEVER see it!
        val nickPut = client.put("/v1/users/${alice.user.id}/nickname") {
            bearerAuth(bob.accessToken)
            setBody(Json.encodeToString(NicknameMutationRequest("Mentor <Alice>")))
        }
        assertEquals(HttpStatusCode.OK, nickPut.status)
        val nickResp = Json.decodeFromString<NicknameMutationResponse>(nickPut.bodyAsText())
        assertEquals("Mentor Alice", nickResp.customNickname)

        val bobSeesAlice = Json.decodeFromString<PublicUserProfileResponse>(
            client.get("/v1/users/${alice.user.id}/profile") { bearerAuth(bob.accessToken) }.bodyAsText()
        )
        assertEquals("Mentor Alice", bobSeesAlice.customNickname)
        assertEquals("Alice Beauty", bobSeesAlice.displayName)
        assertEquals(2L, bobSeesAlice.followersCount)
        assertTrue(bobSeesAlice.iFollow)

        val carolSeesAlice = Json.decodeFromString<PublicUserProfileResponse>(
            client.get("/v1/users/${alice.user.id}/profile") { bearerAuth(carol.accessToken) }.bodyAsText()
        )
        assertEquals(null, carolSeesAlice.customNickname)
        assertEquals("Alice Beauty", carolSeesAlice.displayName)

        // Carol views Alice's followers list -> sees Bob & Carol
        val followersRes = client.get("/v1/users/${alice.user.id}/connections?kind=FOLLOWERS") {
            bearerAuth(carol.accessToken)
        }
        assertEquals(HttpStatusCode.OK, followersRes.status)
        val followersPage = Json.decodeFromString<ConnectionsPageResponse>(followersRes.bodyAsText())
        assertEquals(2L, followersPage.totalCount)

        // Alice blocks Bob -> severs Bob's follow, removes Bob from Alice's followers/contacts, hides Alice's profile from Bob!
        val blockRes = client.post("/v1/users/${bob.user.id}/block") {
            bearerAuth(alice.accessToken)
        }
        assertEquals(HttpStatusCode.OK, blockRes.status)

        val bobSeesBlockedAlice = Json.decodeFromString<PublicUserProfileResponse>(
            client.get("/v1/users/${alice.user.id}/profile") { bearerAuth(bob.accessToken) }.bodyAsText()
        )
        assertFalse(bobSeesBlockedAlice.isAvailable)
        assertTrue(bobSeesBlockedAlice.hasBlockedViewer)
        assertEquals("", bobSeesBlockedAlice.bio)
        assertEquals(0L, bobSeesBlockedAlice.followersCount)

        val bobFollowBlocked = client.post("/v1/contacts/follow") {
            bearerAuth(bob.accessToken)
            setBody(Json.encodeToString(FollowMutationRequest(alice.user.id, true, "idem_blocked_attempt_1")))
        }
        assertEquals(HttpStatusCode.Forbidden, bobFollowBlocked.status)

        val bobConnectionsBlocked = client.get("/v1/users/${alice.user.id}/connections?kind=FOLLOWERS") {
            bearerAuth(bob.accessToken)
        }
        assertEquals(HttpStatusCode.Forbidden, bobConnectionsBlocked.status)

        val aliceContactsAfterBlock = Json.decodeFromString<ContactsPageResponse>(
            client.get("/v1/contacts") { bearerAuth(alice.accessToken) }.bodyAsText()
        )
        assertTrue(aliceContactsAfterBlock.items.none { it.id == bob.user.id })

        // Carol submits multi-step report against Bob (with alsoBlock = true), rate-limited after 5 distinct reports/hr
        val repRes = client.post("/v1/users/${bob.user.id}/report") {
            bearerAuth(carol.accessToken)
            setBody(Json.encodeToString(ReportUserRequest("SPAM", "Spam <script>links</script>", alsoBlock = true, idempotencyKey = "rep_carol_bob_1")))
        }
        assertEquals(HttpStatusCode.OK, repRes.status)
        val repDto = Json.decodeFromString<ReportUserResponse>(repRes.bodyAsText())
        assertEquals("SPAM", repDto.reason)
        assertTrue(repDto.blockedUser)

        for (i in 2..5) {
            assertEquals(
                HttpStatusCode.OK,
                client.post("/v1/users/${bob.user.id}/report") {
                    bearerAuth(carol.accessToken)
                    setBody(Json.encodeToString(ReportUserRequest("HARASSMENT", "detail $i", false, "rep_carol_bob_$i")))
                }.status
            )
        }
        val repLimited = client.post("/v1/users/${bob.user.id}/report") {
            bearerAuth(carol.accessToken)
            setBody(Json.encodeToString(ReportUserRequest("OTHER", "extra", false, "rep_carol_bob_6")))
        }
        assertEquals(HttpStatusCode.TooManyRequests, repLimited.status)
    }
}
