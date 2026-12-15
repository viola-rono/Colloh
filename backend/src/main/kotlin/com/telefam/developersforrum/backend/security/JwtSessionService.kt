package com.telefam.developersforrum.backend.security

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.telefam.developersforrum.backend.config.SecurityConfig
import com.telefam.developersforrum.backend.data.AuthSessionRecord
import com.telefam.developersforrum.backend.data.TelefamRepository
import com.telefam.developersforrum.backend.data.UserRecord
import com.telefam.developersforrum.backend.model.AuthSessionResponse
import com.telefam.developersforrum.backend.model.UserProfileDto
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.UUID

class JwtSessionService(
    private val config: SecurityConfig,
    private val primitives: SecurityPrimitives,
    private val repository: TelefamRepository
) {
    private val algorithm = Algorithm.HMAC256(config.jwtSecret)
    private val random = SecureRandom()

    val jwtVerifier = JWT.require(algorithm)
        .withIssuer(config.jwtIssuer)
        .withAudience(config.jwtAudience)
        .build()

    fun issueNewSession(
        user: UserRecord,
        deviceId: String,
        devicePublicKeyB64: String,
        platform: String,
        riskVerdict: DeviceRiskVerdict
    ): AuthSessionResponse {
        val rawRefresh = generateOpaqueToken()
        val refreshHash = primitives.hmacSha256Hex(rawRefresh)
        val deviceHash = primitives.hmacSha256Hex(deviceId)
        val thumbprint = primitives.keyThumbprint(devicePublicKeyB64)
        val expiresAt = Instant.now().plusSeconds(config.refreshTokenTtlSeconds)

        val session = repository.createSessionAndRefreshToken(
            userId = user.id,
            deviceIdHash = deviceHash,
            deviceKeyThumbprint = thumbprint,
            devicePublicKeyB64 = devicePublicKeyB64,
            platform = platform,
            riskLevel = riskVerdict.name,
            refreshTokenHash = refreshHash,
            expiresAt = expiresAt
        )

        val accessToken = createAccessJwt(user, session)
        return AuthSessionResponse(
            accessToken = accessToken,
            refreshToken = rawRefresh,
            expiresInSeconds = config.accessTokenTtlSeconds,
            user = toProfileDto(user, session.riskLevel),
            riskStatus = riskVerdict.name
        )
    }

    fun rotateSession(rawRefreshToken: String, deviceId: String): AuthSessionResponse? {
        val presentedHash = primitives.hmacSha256Hex(rawRefreshToken)
        val newRawRefresh = generateOpaqueToken()
        val newHash = primitives.hmacSha256Hex(newRawRefresh)
        val deviceHash = primitives.hmacSha256Hex(deviceId)
        val expiresAt = Instant.now().plusSeconds(config.refreshTokenTtlSeconds)

        val rotated = repository.rotateRefreshToken(
            presentedTokenHash = presentedHash,
            newTokenHash = newHash,
            newExpiresAt = expiresAt,
            deviceIdHash = deviceHash
        ) ?: return null

        val (user, session) = rotated
        val accessToken = createAccessJwt(user, session)
        return AuthSessionResponse(
            accessToken = accessToken,
            refreshToken = newRawRefresh,
            expiresInSeconds = config.accessTokenTtlSeconds,
            user = toProfileDto(user, session.riskLevel),
            riskStatus = session.riskLevel
        )
    }

    fun toProfileDto(user: UserRecord, sessionRiskLevel: String = user.riskStatus): UserProfileDto {
        val requiresStepUp = user.authProvider.equals("GOOGLE", ignoreCase = true) &&
            !user.phoneVerified &&
            (!sessionRiskLevel.equals("TRUSTED", ignoreCase = true) || !user.riskStatus.equals("TRUSTED", ignoreCase = true))
        val counts = repository.getProfileCountsRls(user.id)
        return UserProfileDto(
            id = user.id.toString(),
            displayName = user.displayName,
            username = user.username,
            bio = user.bio,
            dateOfBirth = user.dateOfBirth,
            gender = user.gender,
            countryIso = user.countryIso,
            phoneMasked = primitives.maskPhone(user.phoneE164),
            authProvider = user.authProvider,
            phoneVerified = user.phoneVerified,
            avatarUrl = primitives.signMediaUrl(user.avatarUrl),
            backgroundPhotos = user.backgroundPhotos.mapNotNull { primitives.signMediaUrl(it) },
            requiresPhoneStepUp = requiresStepUp,
            isVerified = user.isVerified,
            riskStatus = user.riskStatus,
            syncVersion = user.syncVersion,
            updatedAtEpochMs = user.updatedAt.toEpochMilli(),
            followersCount = counts.followersCount,
            followingCount = counts.followingCount,
            subscribersCount = counts.subscribersCount
        )
    }

    private fun createAccessJwt(user: UserRecord, session: AuthSessionRecord): String {
        val now = Instant.now()
        val exp = now.plusSeconds(config.accessTokenTtlSeconds)
        return JWT.create()
            .withIssuer(config.jwtIssuer)
            .withAudience(config.jwtAudience)
            .withJWTId(UUID.randomUUID().toString())
            .withSubject(user.id.toString())
            .withClaim("sid", session.id.toString())
            .withClaim("cnf_jkt", session.deviceKeyThumbprint)
            .withClaim("risk", session.riskLevel)
            .withIssuedAt(Date.from(now))
            .withExpiresAt(Date.from(exp))
            .sign(algorithm)
    }

    private fun generateOpaqueToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
