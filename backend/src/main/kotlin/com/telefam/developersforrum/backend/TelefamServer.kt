package com.telefam.developersforrum.backend

import com.telefam.developersforrum.backend.config.SecurityConfig
import com.telefam.developersforrum.backend.data.BlockMutationResult
import com.telefam.developersforrum.backend.data.ChatRepository
import com.telefam.developersforrum.backend.data.ConnectionsAccessResult
import com.telefam.developersforrum.backend.data.FollowMutationResult
import com.telefam.developersforrum.backend.data.InMemoryChatRepository
import com.telefam.developersforrum.backend.data.InMemoryRlsRepository
import com.telefam.developersforrum.backend.data.NicknameMutationResult
import com.telefam.developersforrum.backend.data.PostgresChatRepository
import com.telefam.developersforrum.backend.data.PostgresRlsRepository
import com.telefam.developersforrum.backend.data.ProfileUpdateResult
import com.telefam.developersforrum.backend.data.PublicProfileResult
import com.telefam.developersforrum.backend.data.ReportSubmissionResult
import com.telefam.developersforrum.backend.data.TelefamRepository
import com.telefam.developersforrum.backend.model.*
import com.telefam.developersforrum.backend.security.*
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.defaultheaders.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.util.*
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Duration
import java.util.UUID

private val TELEFAM_EXPLICIT_ERROR = AttributeKey<Boolean>("telefam_explicit_error")

private suspend fun ApplicationCall.respondMasked(
    status: HttpStatusCode,
    retryAfterSeconds: Long? = null,
    actionCode: String? = null
) {
    attributes.put(TELEFAM_EXPLICIT_ERROR, true)
    respond(status, ApiErrorResponse(retryAfterSeconds = retryAfterSeconds, actionCode = actionCode))
}

fun main() {
    val config = SecurityConfig.fromEnvironment(allowEphemeralTestSecrets = false)
    val primitives = SecurityPrimitives(config.tokenPepper)
    val repository: TelefamRepository = if (config.databaseUrl.isNotBlank()) {
        PostgresRlsRepository(config, primitives)
    } else {
        error("TELEFAM_DATABASE_URL must be configured.")
    }
    val verifier = ProductionIdentityVerifier(config)
    embeddedServer(Netty, port = System.getenv("PORT")?.toIntOrNull() ?: 8080) {
        telefamBackendModule(config, repository, verifier)
    }.start(wait = true)
}

fun Application.telefamBackendModule(
    config: SecurityConfig,
    repository: TelefamRepository = InMemoryRlsRepository(),
    verifier: IdentityAndAttestationVerifier = ProductionIdentityVerifier(config)
) {
    val primitives = SecurityPrimitives(config.tokenPepper)
    val jwtService = JwtSessionService(config, primitives, repository)
    val mediaSanitizer = MediaSanitizer(File(config.mediaStorageDir))
    val realtimeHub = TelefamRealtimeHub()
    val chatRepository: ChatRepository = (repository as? PostgresRlsRepository)?.let { pg ->
        PostgresChatRepository(pg.jdbcDataSource, repository, primitives, realtimeHub)
    } ?: InMemoryChatRepository(repository, primitives, realtimeHub)
    val stickerService = StickerAtlasProxyService()
    val sseJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    install(WebSockets) {
        pingPeriodMillis = 20_000L
        timeoutMillis = 30_000L
        maxFrameSize = 1_048_576L
    }

    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Cache-Control", "no-store")
        header("Strict-Transport-Security", "max-age=63072000; includeSubDomains; preload")
    }

    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        })
    }

    install(CallLogging)

    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.application.environment.log.error(
                "Unhandled ${call.request.httpMethod.value} ${call.request.path()} " +
                    "${cause::class.simpleName}: ${cause.message ?: "no message"}",
                cause
            )
            call.respond(HttpStatusCode.InternalServerError, ApiErrorResponse())
        }
        status(
            HttpStatusCode.BadRequest,
            HttpStatusCode.Unauthorized,
            HttpStatusCode.Forbidden,
            HttpStatusCode.NotFound,
            HttpStatusCode.MethodNotAllowed
        ) { call, status ->
            if (!call.attributes.contains(TELEFAM_EXPLICIT_ERROR) && !call.response.isSent) {
                call.respond(status, ApiErrorResponse())
            }
        }
    }

    install(Authentication) {
        jwt("telefam-jwt") {
            verifier(jwtService.jwtVerifier)
            validate { credential ->
                val userIdStr = credential.payload.subject ?: return@validate null
                val sessionIdStr = credential.payload.getClaim("sid").asString() ?: return@validate null
                val userId = runCatching { UUID.fromString(userIdStr) }.getOrNull() ?: return@validate null
                val sessionId = runCatching { UUID.fromString(sessionIdStr) }.getOrNull() ?: return@validate null
                val session = repository.findSessionById(sessionId) ?: return@validate null
                if (session.userId != userId || session.revokedAt != null) return@validate null
                JWTPrincipal(credential.payload)
            }
            challenge { _, _ ->
                call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
            }
        }
    }

    fun clientIpHash(call: ApplicationCall): String {
        val raw = call.request.headers["X-Forwarded-For"]?.split(",")?.firstOrNull()?.trim()
            ?: call.request.local.remoteAddress
        return primitives.hmacSha256Hex(raw)
    }

    suspend fun enforceRateLimit(
        call: ApplicationCall,
        action: String,
        key: String,
        maxPerWindow: Int,
        windowSeconds: Long
    ): Boolean {
        val quota = repository.checkAndConsumeActionQuota(
            actionName = action,
            keyHash = primitives.hmacSha256Hex(key),
            maxPerWindow = maxPerWindow,
            windowSeconds = windowSeconds
        )
        if (!quota.allowed) {
            call.respond(
                HttpStatusCode.TooManyRequests,
                ApiErrorResponse(retryAfterSeconds = quota.retryAfterSeconds)
            )
            return false
        }
        return true
    }

    routing {
        get("/v1/health") {
            call.respond(mapOf("status" to "ok"))
        }

        get("/v1/media/{mediaId}") {
            val id = runCatching { UUID.fromString(call.parameters["mediaId"]) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
            val exp = call.request.queryParameters["exp"]
            val sig = call.request.queryParameters["sig"]
            if (!primitives.verifyMediaSignature(id, exp, sig)) {
                return@get call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            }
            val asset = repository.findMediaAsset(id)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
            val file = mediaSanitizer.resolveConfinement(asset.storageKey)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiErrorResponse())

            call.response.header("X-Content-Type-Options", "nosniff")
            call.response.header("Content-Security-Policy", "default-src 'none'")
            call.response.header("Cache-Control", "private, max-age=1800")
            call.respondBytes(file.readBytes(), ContentType.Image.JPEG)
        }

        route("/v1/auth") {
            post("/otp/challenge") {
                val rawBody = call.receiveText()
                val req = runCatching { Json.decodeFromString<OtpChallengeRequest>(rawBody) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                if (!verifyRequestPop(call.request, rawBody.toByteArray(), req.devicePublicKeyB64, primitives)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                }

                val risk = verifier.evaluateDeviceRisk(req.platform, req.attestationToken, req.clientRiskSignals)
                if (risk != DeviceRiskVerdict.TRUSTED && req.clientRiskSignals.suspectedTamper) {
                    repository.recordAudit(null, null, "OTP_BLOCKED_TAMPER", null, primitives.hmacSha256Hex(req.deviceId))
                    return@post call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                }

                val e164 = primitives.normalizeAndValidatePhone(req.phoneNumber, req.suggestedCountryIso)
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                val clientIp = call.request.headers["X-Forwarded-For"]?.split(",")?.firstOrNull()?.trim()
                    ?: call.request.local.remoteAddress
                val quota = repository.checkAndConsumeOtpQuota(
                    deviceHash = primitives.hmacSha256Hex(req.deviceId),
                    ipHash = primitives.hmacSha256Hex(clientIp),
                    phoneHash = primitives.hmacSha256Hex(e164)
                )

                if (!quota.allowed) {
                    repository.recordAudit(null, null, "OTP_RATE_LIMITED", primitives.hmacSha256Hex(clientIp), primitives.hmacSha256Hex(req.deviceId))
                    return@post call.respond(
                        HttpStatusCode.TooManyRequests,
                        ApiErrorResponse(error = "Error has occurred, try again", retryAfterSeconds = quota.retryAfterSeconds)
                    )
                }

                call.respond(
                    OtpChallengeResponse(
                        allowed = true,
                        normalizedPhoneE164 = e164,
                        remainingAttemptsHour = quota.remainingAttempts,
                        retryAfterSeconds = 0L,
                        riskStatus = risk.name
                    )
                )
            }

            post("/otp/verify") {
                val rawBody = call.receiveText()
                val req = runCatching { Json.decodeFromString<OtpVerifyRequest>(rawBody) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                if (!enforceRateLimit(call, "AUTH_OTP_VERIFY", "${clientIpHash(call)}:${req.deviceId}", 10, 900)) return@post

                if (!verifyRequestPop(call.request, rawBody.toByteArray(), req.devicePublicKeyB64, primitives)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                }

                val verifiedPhone = verifier.verifyFirebasePhoneToken(req.firebaseIdToken)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                val risk = verifier.evaluateDeviceRisk(req.platform, req.attestationToken, ClientRiskSignals())
                val user = repository.upsertPhoneUser(verifiedPhone.firebaseUid, verifiedPhone.phoneE164, req.suggestedCountryIso)
                val sessionResp = jwtService.issueNewSession(user, req.deviceId, req.devicePublicKeyB64, req.platform, risk)
                repository.recordAudit(user.id, null, "AUTH_PHONE_VERIFIED", null, primitives.hmacSha256Hex(req.deviceId))
                call.respond(sessionResp)
            }

            post("/google") {
                var stage = "receive"
                try {
                    val rawBody = call.receiveText()
                    stage = "parse"
                    val req = runCatching { Json.decodeFromString<SocialAuthRequest>(rawBody) }.getOrNull()
                        ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                    stage = "rate_limit"
                    if (!enforceRateLimit(call, "AUTH_GOOGLE", "${clientIpHash(call)}:${req.deviceId}", 12, 900)) return@post

                    stage = "proof"
                    if (!verifyRequestPop(call.request, rawBody.toByteArray(), req.devicePublicKeyB64, primitives)) {
                        return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                    }

                    stage = "google_token"
                    val verified = verifier.verifyGoogleIdToken(req.idToken)
                        ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                    stage = "risk"
                    val risk = verifier.evaluateDeviceRisk(req.platform, req.attestationToken, req.clientRiskSignals)
                    stage = "user_upsert"
                    val user = repository.upsertSocialUser(
                        "google",
                        verified.subject,
                        verified.firebaseUid,
                        verified.displayName,
                        verified.avatarUrl,
                        req.suggestedCountryIso
                    )
                    stage = "session"
                    val sessionResp = jwtService.issueNewSession(user, req.deviceId, req.devicePublicKeyB64, req.platform, risk)
                    stage = "audit"
                    repository.recordAudit(user.id, null, "AUTH_GOOGLE_VERIFIED", null, primitives.hmacSha256Hex(req.deviceId))
                    stage = "response"
                    call.respond(sessionResp)
                } catch (cause: Throwable) {
                    call.application.environment.log.error(
                        "AUTH_GOOGLE_FAILURE stage=$stage type=${cause::class.simpleName ?: "Unknown"}"
                    )
                    call.respond(HttpStatusCode.InternalServerError, ApiErrorResponse())
                }
            }

            post("/apple") {
                val rawBody = call.receiveText()
                val req = runCatching { Json.decodeFromString<SocialAuthRequest>(rawBody) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                if (!enforceRateLimit(call, "AUTH_APPLE", "${clientIpHash(call)}:${req.deviceId}", 12, 900)) return@post

                if (!verifyRequestPop(call.request, rawBody.toByteArray(), req.devicePublicKeyB64, primitives)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                }

                val verified = verifier.verifyAppleIdToken(req.idToken, req.nonce)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                val risk = verifier.evaluateDeviceRisk(req.platform, req.attestationToken, req.clientRiskSignals)
                val user = repository.upsertSocialUser(
                    "apple",
                    verified.subject,
                    null,
                    verified.displayName,
                    null,
                    req.suggestedCountryIso
                )
                val sessionResp = jwtService.issueNewSession(user, req.deviceId, req.devicePublicKeyB64, req.platform, risk)
                repository.recordAudit(user.id, null, "AUTH_APPLE_VERIFIED", null, primitives.hmacSha256Hex(req.deviceId))
                call.respond(sessionResp)
            }

            post("/refresh") {
                val rawBody = call.receiveText()
                val req = runCatching { Json.decodeFromString<RefreshTokenRequest>(rawBody) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                if (!enforceRateLimit(call, "AUTH_REFRESH", "${clientIpHash(call)}:${req.deviceId}", 40, 900)) return@post

                val refreshed = jwtService.rotateSession(req.refreshToken, req.deviceId)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                call.respond(refreshed)
            }
        }

        authenticate("telefam-jwt") {
            post("/v1/auth/logout") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                repository.revokeSession(userId, sessionId)
                repository.recordAudit(userId, sessionId, "AUTH_LOGOUT", null, null)
                call.respond(mapOf("revoked" to true))
            }

            post("/v1/auth/phone/link") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                if (!enforceRateLimit(call, "AUTH_PHONE_LINK", "$userId:${clientIpHash(call)}", 5, 3600)) return@post

                val rawBody = call.receiveText()
                val req = runCatching { Json.decodeFromString<LinkPhoneRequest>(rawBody) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                if (!verifyRequestPop(call.request, rawBody.toByteArray(), req.devicePublicKeyB64, primitives)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                }

                val verifiedPhone = verifier.verifyFirebasePhoneToken(req.firebaseIdToken)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                val linked = repository.linkVerifiedPhoneToUser(
                    userId = userId,
                    sessionId = sessionId,
                    firebaseUid = verifiedPhone.firebaseUid,
                    phoneE164 = verifiedPhone.phoneE164,
                    countryIso = req.suggestedCountryIso
                ) ?: return@post call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())

                repository.recordAudit(userId, sessionId, "AUTH_PHONE_LINKED", clientIpHash(call), primitives.hmacSha256Hex(req.deviceId))
                call.respond(jwtService.toProfileDto(linked.first, linked.second.riskLevel))
            }

            get("/v1/profile/me") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionRisk = principal.payload.getClaim("risk").asString() ?: "TRUSTED"
                if (!enforceRateLimit(call, "PROFILE_READ", userId.toString(), 60, 60)) return@get
                val user = repository.findUserByIdRls(userId)
                    ?: return@get call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                call.respond(jwtService.toProfileDto(user, sessionRisk))
            }

            put("/v1/profile/me") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                val sessionRisk = principal.payload.getClaim("risk").asString() ?: "TRUSTED"

                if (!enforceRateLimit(call, "PROFILE_UPDATE", "$userId:${clientIpHash(call)}", 20, 3600)) return@put

                val currentUser = repository.findUserByIdRls(userId)
                    ?: return@put call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                val integritySignalHeader = call.request.headers["X-Telefam-Risk-Signal"]
                val suspiciousGoogle = currentUser.authProvider.equals("GOOGLE", ignoreCase = true) &&
                    !currentUser.phoneVerified &&
                    (sessionRisk != "TRUSTED" ||
                        integritySignalHeader.equals("ELEVATED", ignoreCase = true) ||
                        integritySignalHeader.equals("SUSPICIOUS", ignoreCase = true))

                if (suspiciousGoogle) {
                    repository.recordAudit(userId, sessionId, "GOOGLE_STEPUP_PHONE_REQUIRED", clientIpHash(call), null)
                    return@put call.respondMasked(
                        HttpStatusCode.Forbidden,
                        actionCode = "STEP_UP_PHONE_REQUIRED"
                    )
                }

                val req = runCatching { Json.decodeFromString<UpdateProfileRequest>(call.receiveText()) }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                val cleanName = primitives.sanitizeProfileText(req.displayName, 50, allowEmpty = false)
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val cleanUsername = primitives.sanitizeUsername(req.username)
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val cleanBio = primitives.sanitizeProfileText(req.bio, 160, allowEmpty = true)
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                val parsedDob = if (!req.dateOfBirth.isNullOrBlank()) {
                    primitives.validateDobAge13Plus(req.dateOfBirth)
                        ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                } else null

                val cleanGender = if (!req.gender.isNullOrBlank()) {
                    primitives.sanitizeGender(req.gender)
                        ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                } else null

                val cleanCountry = primitives.sanitizeCountryIso(req.countryIso)

                when (val updated = repository.updateProfileRls(userId, cleanName, cleanUsername, cleanBio, parsedDob, cleanGender, cleanCountry)) {
                    is ProfileUpdateResult.Updated -> {
                        repository.recordAudit(userId, sessionId, "PROFILE_UPDATED", clientIpHash(call), null)
                        val dto = jwtService.toProfileDto(updated.user, sessionRisk)
                        val recipients = listOf(userId) + repository.listConnectedUserIdsRls(userId)
                        realtimeHub.publishToUsers(
                            recipients,
                            RealtimeEventDto(
                                type = "PROFILE_UPDATED",
                                actorUserId = userId.toString(),
                                targetUserId = userId.toString(),
                                displayName = dto.displayName,
                                username = dto.username,
                                bio = dto.bio,
                                avatarUrl = dto.avatarUrl,
                                backgroundPhotos = dto.backgroundPhotos,
                                followersCount = dto.followersCount,
                                followingCount = dto.followingCount,
                                subscribersCount = dto.subscribersCount
                            )
                        )
                        call.respond(dto)
                    }
                    ProfileUpdateResult.UsernameTaken, ProfileUpdateResult.NotFound -> {
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    }
                }
            }

            post("/v1/profile/media") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                val sessionRisk = principal.payload.getClaim("risk").asString() ?: "TRUSTED"

                if (!enforceRateLimit(call, "MEDIA_UPLOAD", "$userId:${clientIpHash(call)}", 15, 3600)) return@post

                val currentUser = repository.findUserByIdRls(userId)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                val integritySignalHeader = call.request.headers["X-Telefam-Risk-Signal"]
                if (currentUser.authProvider.equals("GOOGLE", ignoreCase = true) &&
                    !currentUser.phoneVerified &&
                    (sessionRisk != "TRUSTED" ||
                        integritySignalHeader.equals("ELEVATED", ignoreCase = true) ||
                        integritySignalHeader.equals("SUSPICIOUS", ignoreCase = true))
                ) {
                    repository.recordAudit(userId, sessionId, "GOOGLE_MEDIA_STEPUP_REQUIRED", clientIpHash(call), null)
                    return@post call.respondMasked(
                        HttpStatusCode.Forbidden,
                        actionCode = "STEP_UP_PHONE_REQUIRED"
                    )
                }

                var kindStr: String? = null
                var slotIndex = 0
                var fileBytes: ByteArray? = null
                var claimedMime: String? = null
                var claimedExt: String? = null

                val multipart = call.receiveMultipart()
                multipart.forEachPart { part ->
                    when (part) {
                        is PartData.FormItem -> {
                            when (part.name) {
                                "kind" -> kindStr = part.value.trim().uppercase()
                                "slotIndex" -> slotIndex = part.value.trim().toIntOrNull()?.coerceIn(0, 4) ?: 0
                            }
                        }
                        is PartData.FileItem -> {
                            if (part.name == "image" && fileBytes == null) {
                                claimedMime = part.contentType?.toString()
                                val origName = part.originalFileName.orEmpty()
                                claimedExt = origName.substringAfterLast('.', "")
                                fileBytes = part.provider().toByteArray()
                            }
                        }
                        else -> Unit
                    }
                    part.dispose()
                }

                val kind = runCatching { MediaKind.valueOf(kindStr ?: "") }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val bytes = fileBytes ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                val sanitized = mediaSanitizer.inspectAndSanitize(
                    userId = userId,
                    kind = kind,
                    rawBytes = bytes,
                    claimedMimeType = claimedMime,
                    claimedExtension = claimedExt
                ) ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                val publicUrl = "/v1/media/${sanitized.mediaId}"
                val updatedUser = repository.saveMediaAssetRls(userId, kind, slotIndex, sanitized, publicUrl)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                repository.recordAudit(userId, sessionId, "MEDIA_UPLOADED_${kind.name}", clientIpHash(call), null)
                val signedAvatar = primitives.signMediaUrl(updatedUser.avatarUrl)
                val signedBgs = updatedUser.backgroundPhotos.mapNotNull { primitives.signMediaUrl(it) }
                val recipients = listOf(userId) + repository.listConnectedUserIdsRls(userId)
                realtimeHub.publishToUsers(
                    recipients,
                    RealtimeEventDto(
                        type = "PROFILE_UPDATED",
                        actorUserId = userId.toString(),
                        targetUserId = userId.toString(),
                        displayName = updatedUser.displayName,
                        username = updatedUser.username,
                        bio = updatedUser.bio,
                        avatarUrl = signedAvatar,
                        backgroundPhotos = signedBgs
                    )
                )
                call.respond(
                    MediaUploadResponse(
                        mediaId = sanitized.mediaId.toString(),
                        url = primitives.signMediaUrl(publicUrl) ?: publicUrl,
                        kind = kind.name,
                        slotIndex = slotIndex,
                        avatarUrl = signedAvatar,
                        backgroundPhotos = signedBgs,
                        syncVersion = updatedUser.syncVersion
                    )
                )
            }

            delete("/v1/profile/media/background/{slot}") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                val sessionRisk = principal.payload.getClaim("risk").asString() ?: "TRUSTED"

                if (!enforceRateLimit(call, "MEDIA_DELETE", userId.toString(), 30, 3600)) return@delete

                val slot = call.parameters["slot"]?.toIntOrNull()?.takeIf { it in 0..4 }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                val updated = repository.removeBackgroundSlotRls(userId, slot)
                    ?: return@delete call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())

                repository.recordAudit(userId, sessionId, "MEDIA_BG_REMOVED", clientIpHash(call), null)
                val dto = jwtService.toProfileDto(updated, sessionRisk)
                val recipients = listOf(userId) + repository.listConnectedUserIdsRls(userId)
                realtimeHub.publishToUsers(
                    recipients,
                    RealtimeEventDto(
                        type = "PROFILE_UPDATED",
                        actorUserId = userId.toString(),
                        targetUserId = userId.toString(),
                        displayName = dto.displayName,
                        username = dto.username,
                        bio = dto.bio,
                        avatarUrl = dto.avatarUrl,
                        backgroundPhotos = dto.backgroundPhotos
                    )
                )
                call.respond(dto)
            }

            get("/v1/contacts") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                if (!enforceRateLimit(call, "CONTACTS_READ", userId.toString(), 60, 60)) return@get

                val tab = call.request.queryParameters["tab"] ?: "ALL"
                val query = call.request.queryParameters["q"] ?: ""
                val country = call.request.queryParameters["country"]
                val sort = call.request.queryParameters["sort"] ?: "DEFAULT"
                val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 20
                val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0

                val page = repository.listContactsRls(
                    viewerId = userId,
                    tab = tab,
                    query = query,
                    countryIso = country,
                    sort = sort,
                    limit = limit,
                    offset = offset
                )
                call.respond(
                    ContactsPageResponse(
                        items = page.items.map { row ->
                            ContactUserDto(
                                id = row.id.toString(),
                                displayName = row.displayName,
                                customNickname = row.customNickname,
                                username = row.username,
                                countryIso = row.countryIso,
                                avatarUrl = row.avatarUrl,
                                iFollow = row.iFollow,
                                followsMe = row.followsMe,
                                isFriend = row.isFriend,
                                mutualCount = row.mutualCount,
                                suggestionScore = row.suggestionScore
                            )
                        },
                        nextOffset = page.nextOffset,
                        hasMore = page.hasMore,
                        serverEpochMs = page.serverEpochMs
                    )
                )
            }

            post("/v1/contacts/follow") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())

                val req = runCatching { Json.decodeFromString<FollowMutationRequest>(call.receiveText()) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val targetId = runCatching { UUID.fromString(req.targetUserId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val cleanKey = primitives.sanitizeIdempotencyKey(req.idempotencyKey)
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.mutateFollowWithLimitsRls(userId, targetId, req.follow, cleanKey)) {
                    is FollowMutationResult.Success -> {
                        repository.recordAudit(
                            userId,
                            sessionId,
                            if (req.follow) "FOLLOW_ADDED" else "FOLLOW_REMOVED",
                            clientIpHash(call),
                            null
                        )
                        val viewerCounts = repository.getProfileCountsRls(userId)
                        val targetCounts = repository.getProfileCountsRls(targetId)
                        realtimeHub.publishToUser(
                            userId,
                            RealtimeEventDto(
                                type = "FOLLOW_UPDATED",
                                actorUserId = userId.toString(),
                                targetUserId = targetId.toString(),
                                followersCount = targetCounts.followersCount,
                                followingCount = viewerCounts.followingCount,
                                subscribersCount = targetCounts.subscribersCount,
                                iFollow = result.iFollow,
                                followsMe = result.followsMe,
                                isFriend = result.isFriend,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishToUser(
                            targetId,
                            RealtimeEventDto(
                                type = "FOLLOW_UPDATED",
                                actorUserId = userId.toString(),
                                targetUserId = targetId.toString(),
                                followersCount = targetCounts.followersCount,
                                followingCount = targetCounts.followingCount,
                                subscribersCount = targetCounts.subscribersCount,
                                iFollow = result.followsMe,
                                followsMe = result.iFollow,
                                isFriend = result.isFriend,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        call.respond(
                            FollowMutationResponse(
                                targetUserId = result.targetUserId.toString(),
                                iFollow = result.iFollow,
                                followsMe = result.followsMe,
                                isFriend = result.isFriend,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                    }
                    is FollowMutationResult.RateLimited -> {
                        repository.recordAudit(userId, sessionId, "FOLLOW_RATE_LIMITED", clientIpHash(call), null)
                        call.respond(
                            HttpStatusCode.TooManyRequests,
                            ApiErrorResponse(
                                error = "Error has occurred, try again later",
                                retryAfterSeconds = result.retryAfterSeconds
                            )
                        )
                    }
                    FollowMutationResult.Blocked -> {
                        call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                    }
                    FollowMutationResult.InvalidTarget -> {
                        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    }
                    FollowMutationResult.NotFound -> {
                        call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                    }
                }
            }

            get("/v1/users/{targetUserId}/profile") {
                val principal = call.principal<JWTPrincipal>()!!
                val viewerId = UUID.fromString(principal.payload.subject)
                if (!enforceRateLimit(call, "PUBLIC_PROFILE_READ", viewerId.toString(), 90, 60)) return@get
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.getPublicProfileRls(viewerId, targetId)) {
                    is PublicProfileResult.Found -> {
                        val p = result.profile
                        call.respond(
                            PublicUserProfileResponse(
                                id = p.id.toString(),
                                displayName = p.displayName,
                                customNickname = p.customNickname,
                                username = p.username,
                                bio = p.bio,
                                countryIso = p.countryIso,
                                avatarUrl = p.avatarUrl,
                                backgroundPhotos = p.backgroundPhotos,
                                followersCount = p.followersCount,
                                followingCount = p.followingCount,
                                subscribersCount = p.subscribersCount,
                                iFollow = p.iFollow,
                                followsMe = p.followsMe,
                                isFriend = p.isFriend,
                                isBlockedByViewer = p.isBlockedByViewer,
                                hasBlockedViewer = p.hasBlockedViewer,
                                isAvailable = p.isAvailable,
                                isVerified = p.isVerified,
                                profileLink = if (p.isAvailable) "https://telefam.app/@${p.username}" else "",
                                syncVersion = p.syncVersion,
                                serverEpochMs = p.serverEpochMs
                            )
                        )
                    }
                    PublicProfileResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            get("/v1/users/{targetUserId}/connections") {
                val principal = call.principal<JWTPrincipal>()!!
                val viewerId = UUID.fromString(principal.payload.subject)
                if (!enforceRateLimit(call, "CONNECTIONS_READ", viewerId.toString(), 60, 60)) return@get
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val kind = call.request.queryParameters["kind"] ?: "FOLLOWERS"
                val query = call.request.queryParameters["q"] ?: ""
                val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 20
                val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0

                when (val result = repository.listUserConnectionsRls(viewerId, targetId, kind, query, limit, offset)) {
                    is ConnectionsAccessResult.Success -> {
                        call.respond(
                            ConnectionsPageResponse(
                                kind = result.kind,
                                targetUserId = result.targetUserId.toString(),
                                items = result.items.map { item ->
                                    ConnectionUserDto(
                                        id = item.id.toString(),
                                        displayName = item.displayName,
                                        customNickname = item.customNickname,
                                        username = item.username,
                                        countryIso = item.countryIso,
                                        avatarUrl = item.avatarUrl,
                                        iFollow = item.iFollow,
                                        followsMe = item.followsMe,
                                        isFriend = item.isFriend
                                    )
                                },
                                totalCount = result.totalCount,
                                nextOffset = result.nextOffset,
                                hasMore = result.hasMore,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                    }
                    ConnectionsAccessResult.InvalidKind -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    ConnectionsAccessResult.Blocked -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                    ConnectionsAccessResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            put("/v1/users/{targetUserId}/nickname") {
                val principal = call.principal<JWTPrincipal>()!!
                val viewerId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                if (!enforceRateLimit(call, "NICKNAME_WRITE", viewerId.toString(), 30, 3600)) return@put
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val req = runCatching { Json.decodeFromString<NicknameMutationRequest>(call.receiveText()) }.getOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.setNicknameRls(viewerId, targetId, req.nickname)) {
                    is NicknameMutationResult.Success -> {
                        repository.recordAudit(viewerId, sessionId, "NICKNAME_UPDATED", clientIpHash(call), null)
                        // Strict privacy: only emit to viewerId, never to targetUserId!
                        realtimeHub.publishToUser(
                            viewerId,
                            RealtimeEventDto(
                                type = "NICKNAME_UPDATED",
                                actorUserId = viewerId.toString(),
                                targetUserId = targetId.toString(),
                                customNickname = result.customNickname,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        call.respond(
                            NicknameMutationResponse(
                                targetUserId = result.targetUserId.toString(),
                                customNickname = result.customNickname,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                    }
                    NicknameMutationResult.InvalidTarget -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    NicknameMutationResult.Blocked -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                    NicknameMutationResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            delete("/v1/users/{targetUserId}/nickname") {
                val principal = call.principal<JWTPrincipal>()!!
                val viewerId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                if (!enforceRateLimit(call, "NICKNAME_WRITE", viewerId.toString(), 30, 3600)) return@delete
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.setNicknameRls(viewerId, targetId, "")) {
                    is NicknameMutationResult.Success -> {
                        repository.recordAudit(viewerId, sessionId, "NICKNAME_CLEARED", clientIpHash(call), null)
                        realtimeHub.publishToUser(
                            viewerId,
                            RealtimeEventDto(
                                type = "NICKNAME_UPDATED",
                                actorUserId = viewerId.toString(),
                                targetUserId = targetId.toString(),
                                customNickname = null,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        call.respond(
                            NicknameMutationResponse(
                                targetUserId = result.targetUserId.toString(),
                                customNickname = null,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                    }
                    NicknameMutationResult.InvalidTarget -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    NicknameMutationResult.Blocked -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                    NicknameMutationResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            post("/v1/users/{targetUserId}/block") {
                val principal = call.principal<JWTPrincipal>()!!
                val viewerId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                if (!enforceRateLimit(call, "BLOCK_MUTATE", viewerId.toString(), 30, 3600)) return@post
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.setBlockRls(viewerId, targetId, block = true)) {
                    is BlockMutationResult.Success -> {
                        repository.recordAudit(viewerId, sessionId, "USER_BLOCKED", clientIpHash(call), null)
                        val viewerCounts = repository.getProfileCountsRls(viewerId)
                        val targetCounts = repository.getProfileCountsRls(targetId)
                        realtimeHub.publishToUser(
                            viewerId,
                            RealtimeEventDto(
                                type = "BLOCK_UPDATED",
                                actorUserId = viewerId.toString(),
                                targetUserId = targetId.toString(),
                                followersCount = viewerCounts.followersCount,
                                followingCount = viewerCounts.followingCount,
                                isBlockedByViewer = true,
                                hasBlockedViewer = result.hasBlockedViewer,
                                iFollow = false,
                                followsMe = false,
                                isFriend = false,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishToUser(
                            targetId,
                            RealtimeEventDto(
                                type = "BLOCK_UPDATED",
                                actorUserId = viewerId.toString(),
                                targetUserId = viewerId.toString(),
                                followersCount = targetCounts.followersCount,
                                followingCount = targetCounts.followingCount,
                                isBlockedByViewer = result.hasBlockedViewer,
                                hasBlockedViewer = true,
                                iFollow = false,
                                followsMe = false,
                                isFriend = false,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishChatFrame(
                            viewerId,
                            ChatWsServerFrame(
                                type = "BLOCK_UPDATED",
                                actorUserId = targetId.toString(),
                                isBlockedByViewer = true,
                                hasBlockedViewer = result.hasBlockedViewer,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishChatFrame(
                            targetId,
                            ChatWsServerFrame(
                                type = "BLOCK_UPDATED",
                                actorUserId = viewerId.toString(),
                                isBlockedByViewer = result.hasBlockedViewer,
                                hasBlockedViewer = true,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        call.respond(
                            BlockMutationResponse(
                                targetUserId = result.targetUserId.toString(),
                                isBlockedByViewer = result.isBlockedByViewer,
                                hasBlockedViewer = result.hasBlockedViewer,
                                iFollow = result.iFollow,
                                followsMe = result.followsMe,
                                isFriend = result.isFriend,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                    }
                    BlockMutationResult.InvalidTarget -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    BlockMutationResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            delete("/v1/users/{targetUserId}/block") {
                val principal = call.principal<JWTPrincipal>()!!
                val viewerId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                if (!enforceRateLimit(call, "BLOCK_MUTATE", viewerId.toString(), 30, 3600)) return@delete
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.setBlockRls(viewerId, targetId, block = false)) {
                    is BlockMutationResult.Success -> {
                        repository.recordAudit(viewerId, sessionId, "USER_UNBLOCKED", clientIpHash(call), null)
                        realtimeHub.publishToUser(
                            viewerId,
                            RealtimeEventDto(
                                type = "BLOCK_UPDATED",
                                actorUserId = viewerId.toString(),
                                targetUserId = targetId.toString(),
                                isBlockedByViewer = false,
                                hasBlockedViewer = result.hasBlockedViewer,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishToUser(
                            targetId,
                            RealtimeEventDto(
                                type = "BLOCK_UPDATED",
                                actorUserId = viewerId.toString(),
                                targetUserId = viewerId.toString(),
                                isBlockedByViewer = result.hasBlockedViewer,
                                hasBlockedViewer = false,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishChatFrame(
                            viewerId,
                            ChatWsServerFrame(
                                type = "BLOCK_UPDATED",
                                actorUserId = targetId.toString(),
                                isBlockedByViewer = false,
                                hasBlockedViewer = result.hasBlockedViewer,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        realtimeHub.publishChatFrame(
                            targetId,
                            ChatWsServerFrame(
                                type = "BLOCK_UPDATED",
                                actorUserId = viewerId.toString(),
                                isBlockedByViewer = result.hasBlockedViewer,
                                hasBlockedViewer = false,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                        call.respond(
                            BlockMutationResponse(
                                targetUserId = result.targetUserId.toString(),
                                isBlockedByViewer = result.isBlockedByViewer,
                                hasBlockedViewer = result.hasBlockedViewer,
                                iFollow = result.iFollow,
                                followsMe = result.followsMe,
                                isFriend = result.isFriend,
                                serverEpochMs = result.serverEpochMs
                            )
                        )
                    }
                    BlockMutationResult.InvalidTarget -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    BlockMutationResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            post("/v1/users/{targetUserId}/report") {
                val principal = call.principal<JWTPrincipal>()!!
                val reporterId = UUID.fromString(principal.payload.subject)
                val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
                val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                val req = runCatching { Json.decodeFromString<ReportUserRequest>(call.receiveText()) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

                when (val result = repository.submitReportRls(reporterId, targetId, req.reason, req.details, req.alsoBlock, req.idempotencyKey)) {
                    is ReportSubmissionResult.Success -> {
                        repository.recordAudit(reporterId, sessionId, "USER_REPORTED_${result.reason}", clientIpHash(call), null)
                        if (result.blockedUser) {
                            realtimeHub.publishToUser(
                                reporterId,
                                RealtimeEventDto(
                                    type = "BLOCK_UPDATED",
                                    actorUserId = reporterId.toString(),
                                    targetUserId = targetId.toString(),
                                    isBlockedByViewer = true,
                                    serverEpochMs = result.createdAtEpochMs
                                )
                            )
                            realtimeHub.publishToUser(
                                targetId,
                                RealtimeEventDto(
                                    type = "BLOCK_UPDATED",
                                    actorUserId = reporterId.toString(),
                                    targetUserId = reporterId.toString(),
                                    hasBlockedViewer = true,
                                    serverEpochMs = result.createdAtEpochMs
                                )
                            )
                            realtimeHub.publishChatFrame(
                                reporterId,
                                ChatWsServerFrame(
                                    type = "BLOCK_UPDATED",
                                    actorUserId = targetId.toString(),
                                    isBlockedByViewer = true,
                                    serverEpochMs = result.createdAtEpochMs
                                )
                            )
                            realtimeHub.publishChatFrame(
                                targetId,
                                ChatWsServerFrame(
                                    type = "BLOCK_UPDATED",
                                    actorUserId = reporterId.toString(),
                                    hasBlockedViewer = true,
                                    serverEpochMs = result.createdAtEpochMs
                                )
                            )
                        }
                        call.respond(
                            ReportUserResponse(
                                reportId = result.reportId.toString(),
                                targetUserId = result.targetUserId.toString(),
                                reason = result.reason,
                                blockedUser = result.blockedUser,
                                createdAtEpochMs = result.createdAtEpochMs
                            )
                        )
                    }
                    is ReportSubmissionResult.RateLimited -> {
                        call.respond(
                            HttpStatusCode.TooManyRequests,
                            ApiErrorResponse(error = "Error has occurred, try again later", retryAfterSeconds = result.retryAfterSeconds)
                        )
                    }
                    ReportSubmissionResult.InvalidInput -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                    ReportSubmissionResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                }
            }

            get("/v1/realtime/events") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                call.response.header(HttpHeaders.CacheControl, "no-cache")
                call.respondTextWriter(ContentType.Text.EventStream) {
                    val connectedPayload = sseJson.encodeToString(
                        RealtimeEventDto(type = "CONNECTED", targetUserId = userId.toString())
                    )
                    write("event: telefam\ndata: $connectedPayload\n\n")
                    flush()

                    val flow = realtimeHub.subscribe(userId)
                    flow.collect { event ->
                        val encoded = sseJson.encodeToString(event)
                        write("event: telefam\ndata: $encoded\n\n")
                        flush()
                    }
                }
            }

            get("/v1/home/bootstrap") {
                val principal = call.principal<JWTPrincipal>()!!
                val userId = UUID.fromString(principal.payload.subject)
                if (!enforceRateLimit(call, "HOME_BOOTSTRAP", userId.toString(), 60, 60)) return@get
                val user = repository.findUserByIdRls(userId)
                    ?: return@get call.respond(HttpStatusCode.Unauthorized, ApiErrorResponse())
                call.respond(HomeBootstrapResponse(profileSyncVersion = user.syncVersion))
            }
        }

        telefamChatRoutes(
            telefamRepo = repository,
            chatRepo = chatRepository,
            mediaSanitizer = mediaSanitizer,
            stickerService = stickerService,
            realtimeHub = realtimeHub,
            primitives = primitives,
            enforceRateLimit = ::enforceRateLimit,
            clientIpHash = ::clientIpHash
        )
    }
}

private fun verifyRequestPop(
    request: ApplicationRequest,
    bodyBytes: ByteArray,
    publicKeyB64: String,
    primitives: SecurityPrimitives
): Boolean {
    val ts = request.headers["X-Telefam-Timestamp"]?.toLongOrNull() ?: return false
    val nonce = request.headers["X-Telefam-Nonce"] ?: return false
    val sig = request.headers["X-Telefam-Signature"] ?: return false
    return primitives.verifyPopSignature(
        method = request.httpMethod.value,
        path = request.path(),
        timestampSec = ts,
        nonce = nonce,
        bodyBytes = bodyBytes,
        publicKeyB64 = publicKeyB64,
        signatureB64 = sig
    )
}
