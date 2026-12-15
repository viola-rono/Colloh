package com.telefam.developersforrum.backend.data

import com.telefam.developersforrum.backend.config.SecurityConfig
import com.telefam.developersforrum.backend.security.MediaKind
import com.telefam.developersforrum.backend.security.SanitizedMediaResult
import com.telefam.developersforrum.backend.security.SecurityPrimitives
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.flywaydb.core.Flyway
import java.sql.Connection
import java.sql.Date
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

data class UserRecord(
    val id: UUID,
    val firebaseUid: String?,
    val phoneE164: String?,
    val googleSub: String?,
    val appleSub: String?,
    val displayName: String,
    val username: String,
    val bio: String = "",
    val dateOfBirth: String? = null,
    val gender: String? = null,
    val countryIso: String? = null,
    val authProvider: String = "PHONE",
    val phoneVerified: Boolean = false,
    val avatarUrl: String? = null,
    val backgroundPhotos: List<String> = emptyList(),
    val isVerified: Boolean = false,
    val riskStatus: String = "TRUSTED",
    val syncVersion: Long = 1L,
    val updatedAt: Instant = Instant.now()
)

data class MediaAssetRecord(
    val id: UUID,
    val userId: UUID,
    val kind: MediaKind,
    val slotIndex: Int,
    val storageKey: String,
    val mimeType: String,
    val byteSize: Long,
    val width: Int,
    val height: Int,
    val sha256Hex: String
)

data class AuthSessionRecord(
    val id: UUID,
    val userId: UUID,
    val deviceIdHash: String,
    val deviceKeyThumbprint: String,
    val devicePublicKeyB64: String,
    val platform: String,
    val riskLevel: String,
    val revokedAt: Instant? = null
)

data class RefreshTokenRecord(
    val id: UUID,
    val sessionId: UUID,
    val userId: UUID,
    val tokenFamilyId: UUID,
    val tokenHash: String,
    val usedAt: Instant? = null,
    val revokedAt: Instant? = null,
    val expiresAt: Instant
)

data class OtpQuotaResult(
    val allowed: Boolean,
    val remainingAttempts: Int,
    val retryAfterSeconds: Long
)

sealed class ProfileUpdateResult {
    data class Updated(val user: UserRecord) : ProfileUpdateResult()
    data object UsernameTaken : ProfileUpdateResult()
    data object NotFound : ProfileUpdateResult()
}

data class ProfileCounts(
    val followersCount: Long,
    val followingCount: Long,
    val subscribersCount: Long = 0L
)

data class ContactDirectoryRow(
    val id: UUID,
    val displayName: String,
    val customNickname: String?,
    val username: String,
    val countryIso: String?,
    val avatarUrl: String?,
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean,
    val mutualCount: Int,
    val suggestionScore: Int
)

data class ContactsPageResult(
    val items: List<ContactDirectoryRow>,
    val nextOffset: Int,
    val hasMore: Boolean,
    val serverEpochMs: Long
)

data class PublicUserProfileRecord(
    val id: UUID,
    val displayName: String,
    val customNickname: String?,
    val username: String,
    val bio: String,
    val countryIso: String?,
    val avatarUrl: String?,
    val backgroundPhotos: List<String>,
    val followersCount: Long,
    val followingCount: Long,
    val subscribersCount: Long,
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean,
    val isBlockedByViewer: Boolean,
    val hasBlockedViewer: Boolean,
    val isAvailable: Boolean,
    val isVerified: Boolean,
    val syncVersion: Long,
    val serverEpochMs: Long
)

sealed class PublicProfileResult {
    data class Found(val profile: PublicUserProfileRecord) : PublicProfileResult()
    data object NotFound : PublicProfileResult()
}

data class ConnectionUserRow(
    val id: UUID,
    val displayName: String,
    val customNickname: String?,
    val username: String,
    val countryIso: String?,
    val avatarUrl: String?,
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean
)

sealed class ConnectionsAccessResult {
    data class Success(
        val kind: String,
        val targetUserId: UUID,
        val items: List<ConnectionUserRow>,
        val totalCount: Long,
        val nextOffset: Int,
        val hasMore: Boolean,
        val serverEpochMs: Long
    ) : ConnectionsAccessResult()

    data object NotFound : ConnectionsAccessResult()
    data object Blocked : ConnectionsAccessResult()
    data object InvalidKind : ConnectionsAccessResult()
}

sealed class NicknameMutationResult {
    data class Success(
        val targetUserId: UUID,
        val customNickname: String?,
        val serverEpochMs: Long
    ) : NicknameMutationResult()

    data object InvalidTarget : NicknameMutationResult()
    data object NotFound : NicknameMutationResult()
    data object Blocked : NicknameMutationResult()
}

sealed class BlockMutationResult {
    data class Success(
        val targetUserId: UUID,
        val isBlockedByViewer: Boolean,
        val hasBlockedViewer: Boolean,
        val iFollow: Boolean,
        val followsMe: Boolean,
        val isFriend: Boolean,
        val serverEpochMs: Long
    ) : BlockMutationResult()

    data object InvalidTarget : BlockMutationResult()
    data object NotFound : BlockMutationResult()
}

sealed class ReportSubmissionResult {
    data class Success(
        val reportId: UUID,
        val targetUserId: UUID,
        val reason: String,
        val blockedUser: Boolean,
        val createdAtEpochMs: Long
    ) : ReportSubmissionResult()

    data class RateLimited(val retryAfterSeconds: Long) : ReportSubmissionResult()
    data object InvalidInput : ReportSubmissionResult()
    data object NotFound : ReportSubmissionResult()
}

sealed class FollowMutationResult {
    data class Success(
        val targetUserId: UUID,
        val iFollow: Boolean,
        val followsMe: Boolean,
        val isFriend: Boolean,
        val serverEpochMs: Long
    ) : FollowMutationResult()

    data class RateLimited(val retryAfterSeconds: Long) : FollowMutationResult()
    data object Blocked : FollowMutationResult()
    data object InvalidTarget : FollowMutationResult()
    data object NotFound : FollowMutationResult()
}

private data class FollowIdempotencyEntry(
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean,
    val expiresAt: Instant
)

interface TelefamRepository {
    fun checkAndConsumeOtpQuota(
        deviceHash: String,
        ipHash: String,
        phoneHash: String,
        now: Instant = Instant.now()
    ): OtpQuotaResult

    fun checkAndConsumeActionQuota(
        actionName: String,
        keyHash: String,
        maxPerWindow: Int,
        windowSeconds: Long,
        now: Instant = Instant.now()
    ): OtpQuotaResult

    fun upsertPhoneUser(firebaseUid: String, phoneE164: String, suggestedCountryIso: String? = null): UserRecord

    fun upsertSocialUser(
        provider: String,
        subject: String,
        firebaseUid: String?,
        displayName: String,
        avatarUrl: String?,
        suggestedCountryIso: String? = null
    ): UserRecord

    fun findUserByIdRls(userId: UUID): UserRecord?

    fun updateProfileRls(
        userId: UUID,
        displayName: String,
        username: String,
        bio: String,
        dateOfBirth: LocalDate?,
        gender: String?,
        countryIso: String?
    ): ProfileUpdateResult

    fun saveMediaAssetRls(
        userId: UUID,
        kind: MediaKind,
        slotIndex: Int,
        sanitized: SanitizedMediaResult,
        publicUrl: String
    ): UserRecord?

    fun removeBackgroundSlotRls(userId: UUID, slotIndex: Int): UserRecord?

    fun findMediaAsset(mediaId: UUID): MediaAssetRecord?

    fun linkVerifiedPhoneToUser(
        userId: UUID,
        sessionId: UUID,
        firebaseUid: String,
        phoneE164: String,
        countryIso: String?
    ): Pair<UserRecord, AuthSessionRecord>?

    fun createSessionAndRefreshToken(
        userId: UUID,
        deviceIdHash: String,
        deviceKeyThumbprint: String,
        devicePublicKeyB64: String,
        platform: String,
        riskLevel: String,
        refreshTokenHash: String,
        expiresAt: Instant
    ): AuthSessionRecord

    fun findSessionById(sessionId: UUID): AuthSessionRecord?

    fun rotateRefreshToken(
        presentedTokenHash: String,
        newTokenHash: String,
        newExpiresAt: Instant,
        deviceIdHash: String,
        now: Instant = Instant.now()
    ): Pair<UserRecord, AuthSessionRecord>?

    fun listContactsRls(
        viewerId: UUID,
        tab: String,
        query: String,
        countryIso: String?,
        sort: String,
        limit: Int,
        offset: Int,
        now: Instant = Instant.now()
    ): ContactsPageResult

    fun mutateFollowWithLimitsRls(
        viewerId: UUID,
        targetUserId: UUID,
        follow: Boolean,
        idempotencyKey: String,
        now: Instant = Instant.now()
    ): FollowMutationResult

    fun getProfileCountsRls(userId: UUID): ProfileCounts

    fun getPublicProfileRls(
        viewerId: UUID,
        targetUserId: UUID,
        now: Instant = Instant.now()
    ): PublicProfileResult

    fun listUserConnectionsRls(
        viewerId: UUID,
        targetUserId: UUID,
        kind: String,
        query: String,
        limit: Int,
        offset: Int,
        now: Instant = Instant.now()
    ): ConnectionsAccessResult

    fun setNicknameRls(
        viewerId: UUID,
        targetUserId: UUID,
        nickname: String,
        now: Instant = Instant.now()
    ): NicknameMutationResult

    fun setBlockRls(
        viewerId: UUID,
        targetUserId: UUID,
        block: Boolean,
        now: Instant = Instant.now()
    ): BlockMutationResult

    fun submitReportRls(
        reporterId: UUID,
        targetUserId: UUID,
        reason: String,
        details: String,
        alsoBlock: Boolean,
        idempotencyKey: String,
        now: Instant = Instant.now()
    ): ReportSubmissionResult

    fun listConnectedUserIdsRls(userId: UUID): List<UUID>

    fun isBlockedBetween(userA: UUID, userB: UUID): Boolean
    fun getCustomNickname(viewerId: UUID, targetUserId: UUID): String?

    fun revokeSession(userId: UUID, sessionId: UUID)
    fun recordAudit(userId: UUID?, sessionId: UUID?, eventType: String, ipHash: String?, deviceIdHash: String?, detailsJson: String = "{}")
}

class PostgresRlsRepository(
    config: SecurityConfig,
    private val primitives: SecurityPrimitives
) : TelefamRepository {
    internal val jdbcDataSource: DataSource get() = dataSource
    private val dataSource: DataSource

    init {
        val hikari = HikariConfig().apply {
            jdbcUrl = config.databaseUrl
            username = config.databaseUser
            password = config.databasePassword
            maximumPoolSize = 16
            isAutoCommit = false
            addDataSourceProperty("sslmode", if (config.productionMode) "require" else "prefer")
        }
        dataSource = HikariDataSource(hikari)
        Flyway.configure()
            .dataSource(dataSource)
            .baselineOnMigrate(true)
            .baselineVersion("6")
            .load()
            .migrate()
    }

    private fun <T> withServiceRole(block: (Connection) -> T): T {
        dataSource.connection.use { conn ->
            try {
                conn.prepareStatement("SELECT set_config('app.service_role', 'telefam_auth_engine', true)").use { it.execute() }
                val res = block(conn)
                conn.commit()
                return res
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
    }

    private fun <T> withUserRls(userId: UUID, block: (Connection) -> T): T {
        dataSource.connection.use { conn ->
            try {
                conn.prepareStatement("SELECT set_config('app.service_role', '', true)").use { it.execute() }
                conn.prepareStatement("SELECT set_config('app.current_user_id', ?, true)").use { stmt ->
                    stmt.setString(1, userId.toString())
                    stmt.execute()
                }
                val res = block(conn)
                conn.commit()
                return res
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
    }

    override fun checkAndConsumeOtpQuota(
        deviceHash: String,
        ipHash: String,
        phoneHash: String,
        now: Instant
    ): OtpQuotaResult = withServiceRole { conn ->
        conn.prepareStatement("DELETE FROM otp_rate_limits WHERE expires_at <= ?").use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.executeUpdate()
        }

        val checks = listOf("DEVICE" to deviceHash, "IP" to ipHash, "PHONE" to phoneHash)
        var maxCount = 0
        var earliestExpiry: Instant? = null

        for ((type, hash) in checks) {
            conn.prepareStatement(
                "SELECT COUNT(*), MIN(expires_at) FROM otp_rate_limits WHERE bucket_type = ? AND bucket_key_hash = ? AND expires_at > ?"
            ).use { stmt ->
                stmt.setString(1, type)
                stmt.setString(2, hash)
                stmt.setTimestamp(3, Timestamp.from(now))
                stmt.executeQuery().use { rs ->
                    if (rs.next()) {
                        val cnt = rs.getInt(1)
                        val minExp = rs.getTimestamp(2)?.toInstant()
                        if (cnt > maxCount) maxCount = cnt
                        if (cnt >= 2 && minExp != null) {
                            if (earliestExpiry == null || minExp.isBefore(earliestExpiry)) {
                                earliestExpiry = minExp
                            }
                        }
                    }
                }
            }
        }

        if (maxCount >= 2) {
            val retry = ((earliestExpiry?.epochSecond ?: (now.epochSecond + 3600)) - now.epochSecond).coerceAtLeast(1L)
            return@withServiceRole OtpQuotaResult(allowed = false, remainingAttempts = 0, retryAfterSeconds = retry)
        }

        val expires = now.plusSeconds(3600)
        conn.prepareStatement(
            "INSERT INTO otp_rate_limits (bucket_type, bucket_key_hash, created_at, expires_at) VALUES (?, ?, ?, ?)"
        ).use { stmt ->
            for ((type, hash) in checks) {
                stmt.setString(1, type)
                stmt.setString(2, hash)
                stmt.setTimestamp(3, Timestamp.from(now))
                stmt.setTimestamp(4, Timestamp.from(expires))
                stmt.addBatch()
            }
            stmt.executeBatch()
        }

        OtpQuotaResult(allowed = true, remainingAttempts = (2 - (maxCount + 1)).coerceAtLeast(0), retryAfterSeconds = 0L)
    }

    override fun checkAndConsumeActionQuota(
        actionName: String,
        keyHash: String,
        maxPerWindow: Int,
        windowSeconds: Long,
        now: Instant
    ): OtpQuotaResult = withServiceRole { conn ->
        conn.prepareStatement("DELETE FROM api_rate_limits WHERE expires_at <= ?").use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.executeUpdate()
        }

        var count = 0
        var minExp: Instant? = null
        conn.prepareStatement(
            "SELECT COUNT(*), MIN(expires_at) FROM api_rate_limits WHERE action_name = ? AND bucket_key_hash = ? AND expires_at > ?"
        ).use { stmt ->
            stmt.setString(1, actionName)
            stmt.setString(2, keyHash)
            stmt.setTimestamp(3, Timestamp.from(now))
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    count = rs.getInt(1)
                    minExp = rs.getTimestamp(2)?.toInstant()
                }
            }
        }

        if (count >= maxPerWindow) {
            val retry = ((minExp?.epochSecond ?: (now.epochSecond + windowSeconds)) - now.epochSecond).coerceAtLeast(1L)
            return@withServiceRole OtpQuotaResult(false, 0, retry)
        }

        conn.prepareStatement(
            "INSERT INTO api_rate_limits (action_name, bucket_key_hash, created_at, expires_at) VALUES (?, ?, ?, ?)"
        ).use { stmt ->
            stmt.setString(1, actionName)
            stmt.setString(2, keyHash)
            stmt.setTimestamp(3, Timestamp.from(now))
            stmt.setTimestamp(4, Timestamp.from(now.plusSeconds(windowSeconds)))
            stmt.executeUpdate()
        }

        OtpQuotaResult(true, (maxPerWindow - (count + 1)).coerceAtLeast(0), 0L)
    }

    override fun upsertPhoneUser(firebaseUid: String, phoneE164: String, suggestedCountryIso: String?): UserRecord = withServiceRole { conn ->
        val defaultUsername = primitives.generateDefaultUsername("tele")
        val cleanCountry = primitives.sanitizeCountryIso(suggestedCountryIso)
        val sql = """
            INSERT INTO users (firebase_uid, phone_e164, is_verified, phone_verified, auth_provider, display_name, username, country_iso)
            VALUES (?, ?, TRUE, TRUE, 'PHONE', 'Telefam User', ?, ?)
            ON CONFLICT (phone_e164) DO UPDATE
            SET firebase_uid = COALESCE(users.firebase_uid, EXCLUDED.firebase_uid),
                is_verified = TRUE,
                phone_verified = TRUE,
                country_iso = COALESCE(users.country_iso, EXCLUDED.country_iso),
                username = COALESCE(users.username, EXCLUDED.username),
                updated_at = now(),
                sync_version = users.sync_version + 1
            RETURNING $USER_COLUMNS
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, firebaseUid)
            stmt.setString(2, phoneE164)
            stmt.setString(3, defaultUsername)
            stmt.setString(4, cleanCountry)
            stmt.executeQuery().use { rs ->
                rs.next()
                mapUser(rs)
            }
        }
    }

    override fun upsertSocialUser(
        provider: String,
        subject: String,
        firebaseUid: String?,
        displayName: String,
        avatarUrl: String?,
        suggestedCountryIso: String?
    ): UserRecord = withServiceRole { conn ->
        val column = if (provider == "apple") "apple_sub" else "google_sub"
        val authProv = if (provider == "apple") "APPLE" else "GOOGLE"
        val defaultName = primitives.generateDefaultDisplayName(authProv, displayName)
        val defaultUsername = primitives.generateDefaultUsername(if (provider == "google") "google" else "tele")
        val cleanCountry = primitives.sanitizeCountryIso(suggestedCountryIso)
        val sql = """
            INSERT INTO users ($column, firebase_uid, display_name, username, avatar_url, country_iso, auth_provider, is_verified)
            VALUES (?, ?, ?, ?, ?, ?, ?, TRUE)
            ON CONFLICT ($column) DO UPDATE
            SET country_iso = COALESCE(users.country_iso, EXCLUDED.country_iso),
                username = COALESCE(users.username, EXCLUDED.username),
                avatar_url = COALESCE(users.avatar_url, EXCLUDED.avatar_url),
                is_verified = TRUE,
                updated_at = now(),
                sync_version = users.sync_version + 1
            RETURNING $USER_COLUMNS
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, subject)
            stmt.setString(2, firebaseUid)
            stmt.setString(3, defaultName)
            stmt.setString(4, defaultUsername)
            stmt.setString(5, avatarUrl)
            stmt.setString(6, cleanCountry)
            stmt.setString(7, authProv)
            stmt.executeQuery().use { rs ->
                rs.next()
                mapUser(rs)
            }
        }
    }

    override fun findUserByIdRls(userId: UUID): UserRecord? = withUserRls(userId) { conn ->
        conn.prepareStatement("SELECT $USER_COLUMNS FROM users WHERE id = ?").use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) mapUser(rs) else null
            }
        }
    }

    override fun updateProfileRls(
        userId: UUID,
        displayName: String,
        username: String,
        bio: String,
        dateOfBirth: LocalDate?,
        gender: String?,
        countryIso: String?
    ): ProfileUpdateResult = withUserRls(userId) { conn ->
        conn.prepareStatement("SELECT id FROM users WHERE username = ? AND id <> ?").use { chk ->
            chk.setString(1, username)
            chk.setObject(2, userId)
            chk.executeQuery().use { rs ->
                if (rs.next()) return@withUserRls ProfileUpdateResult.UsernameTaken
            }
        }

        val sql = """
            UPDATE users
            SET display_name = ?,
                username = ?,
                bio = ?,
                date_of_birth = COALESCE(?, date_of_birth),
                gender = COALESCE(?, gender),
                country_iso = COALESCE(?, country_iso),
                updated_at = now(),
                sync_version = sync_version + 1
            WHERE id = ?
            RETURNING $USER_COLUMNS
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, displayName)
            stmt.setString(2, username)
            stmt.setString(3, bio)
            stmt.setDate(4, dateOfBirth?.let { Date.valueOf(it) })
            stmt.setString(5, gender)
            stmt.setString(6, countryIso)
            stmt.setObject(7, userId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) ProfileUpdateResult.Updated(mapUser(rs)) else ProfileUpdateResult.NotFound
            }
        }
    }

    override fun saveMediaAssetRls(
        userId: UUID,
        kind: MediaKind,
        slotIndex: Int,
        sanitized: SanitizedMediaResult,
        publicUrl: String
    ): UserRecord? = withUserRls(userId) { conn ->
        conn.prepareStatement(
            """
            INSERT INTO media_assets (id, user_id, kind, slot_index, storage_key, mime_type, byte_size, width, height, sha256_hex)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            stmt.setObject(1, sanitized.mediaId)
            stmt.setObject(2, userId)
            stmt.setString(3, kind.name)
            stmt.setInt(4, slotIndex.coerceIn(0, 4))
            stmt.setString(5, sanitized.storageKey)
            stmt.setString(6, sanitized.mimeType)
            stmt.setLong(7, sanitized.byteSize)
            stmt.setInt(8, sanitized.width)
            stmt.setInt(9, sanitized.height)
            stmt.setString(10, sanitized.sha256Hex)
            stmt.executeUpdate()
        }

        if (kind == MediaKind.AVATAR) {
            conn.prepareStatement(
                "UPDATE users SET avatar_url = ?, updated_at = now(), sync_version = sync_version + 1 WHERE id = ? RETURNING $USER_COLUMNS"
            ).use { stmt ->
                stmt.setString(1, publicUrl)
                stmt.setObject(2, userId)
                stmt.executeQuery().use { rs -> if (rs.next()) mapUser(rs) else null }
            }
        } else {
            val current = conn.prepareStatement("SELECT background_photos_json FROM users WHERE id = ?").use { s ->
                s.setObject(1, userId)
                s.executeQuery().use { rs ->
                    if (rs.next()) Json.decodeFromString<List<String>>(rs.getString(1)).toMutableList() else mutableListOf()
                }
            }
            val safeSlot = slotIndex.coerceIn(0, 4)
            if (safeSlot < current.size) {
                current[safeSlot] = publicUrl
            } else if (current.size < 5) {
                current.add(publicUrl)
            } else {
                current[4] = publicUrl
            }
            val encoded = Json.encodeToString(current.take(5))
            conn.prepareStatement(
                "UPDATE users SET background_photos_json = ?::jsonb, updated_at = now(), sync_version = sync_version + 1 WHERE id = ? RETURNING $USER_COLUMNS"
            ).use { stmt ->
                stmt.setString(1, encoded)
                stmt.setObject(2, userId)
                stmt.executeQuery().use { rs -> if (rs.next()) mapUser(rs) else null }
            }
        }
    }

    override fun removeBackgroundSlotRls(userId: UUID, slotIndex: Int): UserRecord? = withUserRls(userId) { conn ->
        val current = conn.prepareStatement("SELECT background_photos_json FROM users WHERE id = ?").use { s ->
            s.setObject(1, userId)
            s.executeQuery().use { rs ->
                if (rs.next()) Json.decodeFromString<List<String>>(rs.getString(1)).toMutableList() else return@withUserRls null
            }
        }
        if (slotIndex in current.indices) {
            current.removeAt(slotIndex)
        }
        val encoded = Json.encodeToString(current)
        conn.prepareStatement(
            "UPDATE users SET background_photos_json = ?::jsonb, updated_at = now(), sync_version = sync_version + 1 WHERE id = ? RETURNING $USER_COLUMNS"
        ).use { stmt ->
            stmt.setString(1, encoded)
            stmt.setObject(2, userId)
            stmt.executeQuery().use { rs -> if (rs.next()) mapUser(rs) else null }
        }
    }

    override fun findMediaAsset(mediaId: UUID): MediaAssetRecord? = withServiceRole { conn ->
        conn.prepareStatement(
            "SELECT id, user_id, kind, slot_index, storage_key, mime_type, byte_size, width, height, sha256_hex FROM media_assets WHERE id = ?"
        ).use { stmt ->
            stmt.setObject(1, mediaId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return@use null
                MediaAssetRecord(
                    id = rs.getObject(1, UUID::class.java),
                    userId = rs.getObject(2, UUID::class.java),
                    kind = MediaKind.valueOf(rs.getString(3)),
                    slotIndex = rs.getInt(4),
                    storageKey = rs.getString(5),
                    mimeType = rs.getString(6),
                    byteSize = rs.getLong(7),
                    width = rs.getInt(8),
                    height = rs.getInt(9),
                    sha256Hex = rs.getString(10)
                )
            }
        }
    }

    override fun linkVerifiedPhoneToUser(
        userId: UUID,
        sessionId: UUID,
        firebaseUid: String,
        phoneE164: String,
        countryIso: String?
    ): Pair<UserRecord, AuthSessionRecord>? = withServiceRole { conn ->
        conn.prepareStatement("SELECT id FROM users WHERE phone_e164 = ? AND id <> ?").use { chk ->
            chk.setString(1, phoneE164)
            chk.setObject(2, userId)
            chk.executeQuery().use { rs -> if (rs.next()) return@withServiceRole null }
        }

        val cleanCountry = primitives.sanitizeCountryIso(countryIso)
        val user = conn.prepareStatement(
            """
            UPDATE users
            SET phone_e164 = ?,
                firebase_uid = COALESCE(firebase_uid, ?),
                phone_verified = TRUE,
                risk_status = 'TRUSTED',
                country_iso = COALESCE(?, country_iso),
                updated_at = now(),
                sync_version = sync_version + 1
            WHERE id = ?
            RETURNING $USER_COLUMNS
            """.trimIndent()
        ).use { stmt ->
            stmt.setString(1, phoneE164)
            stmt.setString(2, firebaseUid)
            stmt.setString(3, cleanCountry)
            stmt.setObject(4, userId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return@withServiceRole null
                mapUser(rs)
            }
        }

        conn.prepareStatement("UPDATE auth_sessions SET risk_level = 'TRUSTED', last_seen_at = now() WHERE id = ? AND user_id = ?").use { s ->
            s.setObject(1, sessionId)
            s.setObject(2, userId)
            s.executeUpdate()
        }
        val session = findSessionById(sessionId) ?: return@withServiceRole null
        user to session
    }

    override fun createSessionAndRefreshToken(
        userId: UUID,
        deviceIdHash: String,
        deviceKeyThumbprint: String,
        devicePublicKeyB64: String,
        platform: String,
        riskLevel: String,
        refreshTokenHash: String,
        expiresAt: Instant
    ): AuthSessionRecord = withServiceRole { conn ->
        val sessionId = UUID.randomUUID()
        val familyId = UUID.randomUUID()
        conn.prepareStatement(
            """
            INSERT INTO auth_sessions (id, user_id, device_id_hash, device_key_thumbprint, device_public_key_b64, platform, risk_level)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            stmt.setObject(1, sessionId)
            stmt.setObject(2, userId)
            stmt.setString(3, deviceIdHash)
            stmt.setString(4, deviceKeyThumbprint)
            stmt.setString(5, devicePublicKeyB64)
            stmt.setString(6, platform.uppercase())
            stmt.setString(7, riskLevel)
            stmt.executeUpdate()
        }

        conn.prepareStatement(
            """
            INSERT INTO refresh_tokens (session_id, user_id, token_family_id, token_hash, expires_at)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            stmt.setObject(1, sessionId)
            stmt.setObject(2, userId)
            stmt.setObject(3, familyId)
            stmt.setString(4, refreshTokenHash)
            stmt.setTimestamp(5, Timestamp.from(expiresAt))
            stmt.executeUpdate()
        }

        AuthSessionRecord(sessionId, userId, deviceIdHash, deviceKeyThumbprint, devicePublicKeyB64, platform.uppercase(), riskLevel)
    }

    override fun findSessionById(sessionId: UUID): AuthSessionRecord? = withServiceRole { conn ->
        conn.prepareStatement(
            "SELECT id, user_id, device_id_hash, device_key_thumbprint, device_public_key_b64, platform, risk_level, revoked_at FROM auth_sessions WHERE id = ?"
        ).use { stmt ->
            stmt.setObject(1, sessionId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return@use null
                AuthSessionRecord(
                    id = rs.getObject(1, UUID::class.java),
                    userId = rs.getObject(2, UUID::class.java),
                    deviceIdHash = rs.getString(3),
                    deviceKeyThumbprint = rs.getString(4),
                    devicePublicKeyB64 = rs.getString(5),
                    platform = rs.getString(6),
                    riskLevel = rs.getString(7),
                    revokedAt = rs.getTimestamp(8)?.toInstant()
                )
            }
        }
    }

    override fun rotateRefreshToken(
        presentedTokenHash: String,
        newTokenHash: String,
        newExpiresAt: Instant,
        deviceIdHash: String,
        now: Instant
    ): Pair<UserRecord, AuthSessionRecord>? = withServiceRole { conn ->
        val tokenRow = conn.prepareStatement(
            "SELECT id, session_id, user_id, token_family_id, used_at, revoked_at, expires_at FROM refresh_tokens WHERE token_hash = ? FOR UPDATE"
        ).use { stmt ->
            stmt.setString(1, presentedTokenHash)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return@withServiceRole null
                RefreshTokenRecord(
                    id = rs.getObject(1, UUID::class.java),
                    sessionId = rs.getObject(2, UUID::class.java),
                    userId = rs.getObject(3, UUID::class.java),
                    tokenFamilyId = rs.getObject(4, UUID::class.java),
                    tokenHash = presentedTokenHash,
                    usedAt = rs.getTimestamp(5)?.toInstant(),
                    revokedAt = rs.getTimestamp(6)?.toInstant(),
                    expiresAt = rs.getTimestamp(7).toInstant()
                )
            }
        }

        if (tokenRow.usedAt != null) {
            conn.prepareStatement("UPDATE refresh_tokens SET revoked_at = ? WHERE token_family_id = ?").use { s ->
                s.setTimestamp(1, Timestamp.from(now))
                s.setObject(2, tokenRow.tokenFamilyId)
                s.executeUpdate()
            }
            conn.prepareStatement("UPDATE auth_sessions SET revoked_at = ? WHERE id = ?").use { s ->
                s.setTimestamp(1, Timestamp.from(now))
                s.setObject(2, tokenRow.sessionId)
                s.executeUpdate()
            }
            return@withServiceRole null
        }

        if (tokenRow.revokedAt != null || tokenRow.expiresAt.isBefore(now)) {
            return@withServiceRole null
        }

        val session = conn.prepareStatement(
            "SELECT id, user_id, device_id_hash, device_key_thumbprint, device_public_key_b64, platform, risk_level, revoked_at FROM auth_sessions WHERE id = ?"
        ).use { stmt ->
            stmt.setObject(1, tokenRow.sessionId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return@withServiceRole null
                AuthSessionRecord(
                    id = rs.getObject(1, UUID::class.java),
                    userId = rs.getObject(2, UUID::class.java),
                    deviceIdHash = rs.getString(3),
                    deviceKeyThumbprint = rs.getString(4),
                    devicePublicKeyB64 = rs.getString(5),
                    platform = rs.getString(6),
                    riskLevel = rs.getString(7),
                    revokedAt = rs.getTimestamp(8)?.toInstant()
                )
            }
        }

        if (session.revokedAt != null || session.deviceIdHash != deviceIdHash) {
            return@withServiceRole null
        }

        conn.prepareStatement("UPDATE refresh_tokens SET used_at = ? WHERE id = ?").use { stmt ->
            stmt.setTimestamp(1, Timestamp.from(now))
            stmt.setObject(2, tokenRow.id)
            stmt.executeUpdate()
        }

        conn.prepareStatement(
            "INSERT INTO refresh_tokens (session_id, user_id, token_family_id, token_hash, expires_at) VALUES (?, ?, ?, ?, ?)"
        ).use { stmt ->
            stmt.setObject(1, session.id)
            stmt.setObject(2, session.userId)
            stmt.setObject(3, tokenRow.tokenFamilyId)
            stmt.setString(4, newTokenHash)
            stmt.setTimestamp(5, Timestamp.from(newExpiresAt))
            stmt.executeUpdate()
        }

        val user = conn.prepareStatement("SELECT $USER_COLUMNS FROM users WHERE id = ?").use { stmt ->
            stmt.setObject(1, session.userId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return@withServiceRole null
                mapUser(rs)
            }
        }

        user to session
    }

    override fun listContactsRls(
        viewerId: UUID,
        tab: String,
        query: String,
        countryIso: String?,
        sort: String,
        limit: Int,
        offset: Int,
        now: Instant
    ): ContactsPageResult = withServiceRole { conn ->
        val safeTab = primitives.sanitizeContactsTab(tab)
        val safeSort = primitives.sanitizeContactsSort(sort)
        val safeCountry = primitives.sanitizeCountryIso(countryIso)
        val cleanQuery = primitives.sanitizeSearchQuery(query)
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)

        var viewerCountry: String? = null
        conn.prepareStatement("SELECT country_iso FROM users WHERE id = ?").use { s ->
            s.setObject(1, viewerId)
            s.executeQuery().use { rs ->
                if (rs.next()) viewerCountry = rs.getString(1)
            }
        }

        val matchingIsos = if (cleanQuery.isNotBlank()) primitives.matchingCountryIsos(cleanQuery) else emptyList()
        val likePattern = "%${cleanQuery.lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")}%"
        val recentThreshold = Timestamp.from(now.minusSeconds(7L * 86400L))

        val orderClause = when (safeSort) {
            "NAME" -> "LOWER(c.display_name) ASC, LOWER(c.username) ASC, c.id ASC"
            "COUNTRY" -> "COALESCE(c.country_iso, 'ZZ') ASC, c.suggestion_score DESC, c.id ASC"
            "MUTUAL" -> "c.mutual_count DESC, c.follows_me DESC, c.suggestion_score DESC, c.id ASC"
            else -> "c.suggestion_score DESC, c.updated_at DESC, c.id ASC"
        }

        val tabFilter = when (safeTab) {
            "FOLLOWERS" -> "AND c.follows_me = TRUE"
            "FOLLOWING" -> "AND c.i_follow = TRUE"
            else -> ""
        }

        val countryFilter = if (safeCountry != null) "AND u.country_iso = ?" else ""
        val searchFilter = if (cleanQuery.isNotBlank()) {
            """
            AND (
                LOWER(u.display_name) LIKE ? ESCAPE '\'
                OR LOWER(COALESCE(u.username, '')) LIKE ? ESCAPE '\'
                OR LOWER(COALESCE(u.country_iso, '')) LIKE ? ESCAPE '\'
                ${if (matchingIsos.isNotEmpty()) "OR u.country_iso = ANY(?)" else ""}
            )
            """.trimIndent()
        } else ""

        val sql = """
            WITH candidates AS (
                SELECT
                    u.id,
                    u.display_name,
                    (
                        SELECT n.nickname FROM user_nicknames n
                        WHERE n.viewer_id = ? AND n.target_user_id = u.id
                    ) AS custom_nickname,
                    COALESCE(u.username, 'tele283838') AS username,
                    u.country_iso,
                    u.avatar_url,
                    u.updated_at,
                    EXISTS(
                        SELECT 1 FROM user_follows f1
                        WHERE f1.follower_id = ? AND f1.followee_id = u.id
                    ) AS i_follow,
                    EXISTS(
                        SELECT 1 FROM user_follows f2
                        WHERE f2.follower_id = u.id AND f2.followee_id = ?
                    ) AS follows_me,
                    (
                        SELECT COUNT(*)::INT
                        FROM user_follows vf
                        JOIN user_follows cf ON vf.followee_id = cf.follower_id
                        WHERE vf.follower_id = ? AND cf.followee_id = u.id
                    ) AS mutual_count,
                    (
                        CASE WHEN EXISTS(SELECT 1 FROM user_follows f2 WHERE f2.follower_id = u.id AND f2.followee_id = ?) THEN 50 ELSE 0 END
                        + CASE WHEN (
                            SELECT COUNT(*) FROM user_follows vf
                            JOIN user_follows cf ON vf.followee_id = cf.follower_id
                            WHERE vf.follower_id = ? AND cf.followee_id = u.id
                        ) > 0 THEN 35 + LEAST((
                            SELECT COUNT(*) FROM user_follows vf
                            JOIN user_follows cf ON vf.followee_id = cf.follower_id
                            WHERE vf.follower_id = ? AND cf.followee_id = u.id
                        )::INT, 5) * 5 ELSE 0 END
                        + CASE WHEN ? IS NOT NULL AND u.country_iso = ? THEN 25 ELSE 0 END
                        + CASE WHEN u.avatar_url IS NOT NULL AND u.avatar_url <> '' THEN 10 ELSE 0 END
                        + CASE WHEN u.updated_at >= ? THEN 15 ELSE 0 END
                    ) AS suggestion_score
                FROM users u
                WHERE u.id <> ?
                AND NOT EXISTS (
                    SELECT 1 FROM user_blocks b
                    WHERE (b.blocker_id = ? AND b.blocked_id = u.id)
                       OR (b.blocker_id = u.id AND b.blocked_id = ?)
                )
                $countryFilter
                $searchFilter
            )
            SELECT
                c.id,
                c.display_name,
                c.custom_nickname,
                c.username,
                c.country_iso,
                c.avatar_url,
                c.i_follow,
                c.follows_me,
                (c.i_follow AND c.follows_me) AS is_friend,
                c.mutual_count,
                c.suggestion_score
            FROM candidates c
            WHERE TRUE
            $tabFilter
            ORDER BY $orderClause
            LIMIT ? OFFSET ?
        """.trimIndent()

        val rows = mutableListOf<ContactDirectoryRow>()
        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setString(idx++, viewerCountry)
            stmt.setString(idx++, viewerCountry)
            stmt.setTimestamp(idx++, recentThreshold)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            if (safeCountry != null) {
                stmt.setString(idx++, safeCountry)
            }
            if (cleanQuery.isNotBlank()) {
                stmt.setString(idx++, likePattern)
                stmt.setString(idx++, likePattern)
                stmt.setString(idx++, likePattern)
                if (matchingIsos.isNotEmpty()) {
                    stmt.setArray(idx++, conn.createArrayOf("text", matchingIsos.toTypedArray()))
                }
            }
            stmt.setInt(idx++, safeLimit + 1)
            stmt.setInt(idx, safeOffset)

            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    rows.add(
                        ContactDirectoryRow(
                            id = rs.getObject(1, UUID::class.java),
                            displayName = rs.getString(2),
                            customNickname = rs.getString(3),
                            username = rs.getString(4),
                            countryIso = rs.getString(5),
                            avatarUrl = primitives.signMediaUrl(rs.getString(6)),
                            iFollow = rs.getBoolean(7),
                            followsMe = rs.getBoolean(8),
                            isFriend = rs.getBoolean(9),
                            mutualCount = rs.getInt(10),
                            suggestionScore = rs.getInt(11)
                        )
                    )
                }
            }
        }

        val hasMore = rows.size > safeLimit
        val pageItems = rows.take(safeLimit)
        ContactsPageResult(
            items = pageItems,
            nextOffset = safeOffset + pageItems.size,
            hasMore = hasMore,
            serverEpochMs = now.toEpochMilli()
        )
    }

    override fun mutateFollowWithLimitsRls(
        viewerId: UUID,
        targetUserId: UUID,
        follow: Boolean,
        idempotencyKey: String,
        now: Instant
    ): FollowMutationResult = withServiceRole { conn ->
        if (viewerId == targetUserId) return@withServiceRole FollowMutationResult.InvalidTarget

        val targetExists = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { it.next() }
        }
        if (!targetExists) return@withServiceRole FollowMutationResult.NotFound

        val blockedBetween = conn.prepareStatement(
            "SELECT 1 FROM user_blocks WHERE (blocker_id = ? AND blocked_id = ?) OR (blocker_id = ? AND blocked_id = ?)"
        ).use { s ->
            s.setObject(1, viewerId)
            s.setObject(2, targetUserId)
            s.setObject(3, targetUserId)
            s.setObject(4, viewerId)
            s.executeQuery().use { it.next() }
        }
        if (blockedBetween) return@withServiceRole FollowMutationResult.Blocked

        conn.prepareStatement("DELETE FROM follow_idempotency WHERE expires_at <= ?").use { s ->
            s.setTimestamp(1, Timestamp.from(now))
            s.executeUpdate()
        }

        conn.prepareStatement(
            "SELECT result_i_follow, result_follows_me, result_is_friend FROM follow_idempotency WHERE idempotency_key = ? AND user_id = ? AND expires_at > ?"
        ).use { s ->
            s.setString(1, idempotencyKey)
            s.setObject(2, viewerId)
            s.setTimestamp(3, Timestamp.from(now))
            s.executeQuery().use { rs ->
                if (rs.next()) {
                    return@withServiceRole FollowMutationResult.Success(
                        targetUserId = targetUserId,
                        iFollow = rs.getBoolean(1),
                        followsMe = rs.getBoolean(2),
                        isFriend = rs.getBoolean(3),
                        serverEpochMs = now.toEpochMilli()
                    )
                }
            }
        }

        conn.prepareStatement("DELETE FROM api_rate_limits WHERE expires_at <= ?").use { s ->
            s.setTimestamp(1, Timestamp.from(now))
            s.executeUpdate()
        }

        val keyHash = primitives.hmacSha256Hex(viewerId.toString())
        val windows = listOf(
            Triple("FOLLOW_MIN", 10, 60L),
            Triple("FOLLOW_HOUR", 60, 3600L),
            Triple("FOLLOW_DAY", 250, 86400L)
        )
        var maxRetryAfter = 0L
        for ((actionName, cap, windowSec) in windows) {
            conn.prepareStatement(
                "SELECT COUNT(*), MIN(expires_at) FROM api_rate_limits WHERE action_name = ? AND bucket_key_hash = ? AND expires_at > ?"
            ).use { s ->
                s.setString(1, actionName)
                s.setString(2, keyHash)
                s.setTimestamp(3, Timestamp.from(now))
                s.executeQuery().use { rs ->
                    if (rs.next()) {
                        val cnt = rs.getInt(1)
                        val minExp = rs.getTimestamp(2)?.toInstant()
                        if (cnt >= cap) {
                            val retry = ((minExp?.epochSecond ?: (now.epochSecond + windowSec)) - now.epochSecond).coerceAtLeast(1L)
                            if (retry > maxRetryAfter) maxRetryAfter = retry
                        }
                    }
                }
            }
        }

        if (maxRetryAfter > 0L) {
            return@withServiceRole FollowMutationResult.RateLimited(maxRetryAfter)
        }

        conn.prepareStatement(
            "INSERT INTO api_rate_limits (action_name, bucket_key_hash, created_at, expires_at) VALUES (?, ?, ?, ?)"
        ).use { s ->
            for ((actionName, _, windowSec) in windows) {
                s.setString(1, actionName)
                s.setString(2, keyHash)
                s.setTimestamp(3, Timestamp.from(now))
                s.setTimestamp(4, Timestamp.from(now.plusSeconds(windowSec)))
                s.addBatch()
            }
            s.executeBatch()
        }

        if (follow) {
            conn.prepareStatement(
                "INSERT INTO user_follows (follower_id, followee_id, created_at) VALUES (?, ?, ?) ON CONFLICT (follower_id, followee_id) DO NOTHING"
            ).use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.setTimestamp(3, Timestamp.from(now))
                s.executeUpdate()
            }
        } else {
            conn.prepareStatement("DELETE FROM user_follows WHERE follower_id = ? AND followee_id = ?").use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.executeUpdate()
            }
        }

        val followsMe = conn.prepareStatement("SELECT 1 FROM user_follows WHERE follower_id = ? AND followee_id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.setObject(2, viewerId)
            s.executeQuery().use { it.next() }
        }
        val isFriend = follow && followsMe

        conn.prepareStatement(
            """
            INSERT INTO follow_idempotency (idempotency_key, user_id, target_user_id, follow_action, result_i_follow, result_follows_me, result_is_friend, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (idempotency_key, user_id) DO NOTHING
            """.trimIndent()
        ).use { s ->
            s.setString(1, idempotencyKey)
            s.setObject(2, viewerId)
            s.setObject(3, targetUserId)
            s.setBoolean(4, follow)
            s.setBoolean(5, follow)
            s.setBoolean(6, followsMe)
            s.setBoolean(7, isFriend)
            s.setTimestamp(8, Timestamp.from(now))
            s.setTimestamp(9, Timestamp.from(now.plusSeconds(86400L)))
            s.executeUpdate()
        }

        FollowMutationResult.Success(
            targetUserId = targetUserId,
            iFollow = follow,
            followsMe = followsMe,
            isFriend = isFriend,
            serverEpochMs = now.toEpochMilli()
        )
    }

    override fun getProfileCountsRls(userId: UUID): ProfileCounts = withServiceRole { conn ->
        val followersCount = conn.prepareStatement("SELECT COUNT(*) FROM user_follows WHERE followee_id = ?").use { s ->
            s.setObject(1, userId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
        val followingCount = conn.prepareStatement("SELECT COUNT(*) FROM user_follows WHERE follower_id = ?").use { s ->
            s.setObject(1, userId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
        ProfileCounts(followersCount = followersCount, followingCount = followingCount, subscribersCount = 0L)
    }

    override fun getPublicProfileRls(viewerId: UUID, targetUserId: UUID, now: Instant): PublicProfileResult = withServiceRole { conn ->
        val target = conn.prepareStatement("SELECT $USER_COLUMNS FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { rs -> if (rs.next()) mapUser(rs) else null }
        } ?: return@withServiceRole PublicProfileResult.NotFound

        val isBlockedByViewer = if (viewerId == targetUserId) false else {
            conn.prepareStatement("SELECT 1 FROM user_blocks WHERE blocker_id = ? AND blocked_id = ?").use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.executeQuery().use { it.next() }
            }
        }
        val hasBlockedViewer = if (viewerId == targetUserId) false else {
            conn.prepareStatement("SELECT 1 FROM user_blocks WHERE blocker_id = ? AND blocked_id = ?").use { s ->
                s.setObject(1, targetUserId)
                s.setObject(2, viewerId)
                s.executeQuery().use { it.next() }
            }
        }
        val customNickname = if (viewerId == targetUserId) null else {
            conn.prepareStatement("SELECT nickname FROM user_nicknames WHERE viewer_id = ? AND target_user_id = ?").use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
            }
        }

        if (hasBlockedViewer) {
            return@withServiceRole PublicProfileResult.Found(
                PublicUserProfileRecord(
                    id = target.id,
                    displayName = "Telefam User",
                    customNickname = null,
                    username = target.username,
                    bio = "",
                    countryIso = null,
                    avatarUrl = null,
                    backgroundPhotos = emptyList(),
                    followersCount = 0L,
                    followingCount = 0L,
                    subscribersCount = 0L,
                    iFollow = false,
                    followsMe = false,
                    isFriend = false,
                    isBlockedByViewer = isBlockedByViewer,
                    hasBlockedViewer = true,
                    isAvailable = false,
                    isVerified = false,
                    syncVersion = target.syncVersion,
                    serverEpochMs = now.toEpochMilli()
                )
            )
        }

        if (isBlockedByViewer) {
            return@withServiceRole PublicProfileResult.Found(
                PublicUserProfileRecord(
                    id = target.id,
                    displayName = target.displayName,
                    customNickname = customNickname,
                    username = target.username,
                    bio = "",
                    countryIso = target.countryIso,
                    avatarUrl = null,
                    backgroundPhotos = emptyList(),
                    followersCount = 0L,
                    followingCount = 0L,
                    subscribersCount = 0L,
                    iFollow = false,
                    followsMe = false,
                    isFriend = false,
                    isBlockedByViewer = true,
                    hasBlockedViewer = false,
                    isAvailable = false,
                    isVerified = target.isVerified,
                    syncVersion = target.syncVersion,
                    serverEpochMs = now.toEpochMilli()
                )
            )
        }

        val counts = getProfileCountsRls(targetUserId)
        val iFollow = if (viewerId == targetUserId) false else {
            conn.prepareStatement("SELECT 1 FROM user_follows WHERE follower_id = ? AND followee_id = ?").use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.executeQuery().use { it.next() }
            }
        }
        val followsMe = if (viewerId == targetUserId) false else {
            conn.prepareStatement("SELECT 1 FROM user_follows WHERE follower_id = ? AND followee_id = ?").use { s ->
                s.setObject(1, targetUserId)
                s.setObject(2, viewerId)
                s.executeQuery().use { it.next() }
            }
        }

        PublicProfileResult.Found(
            PublicUserProfileRecord(
                id = target.id,
                displayName = target.displayName,
                customNickname = customNickname,
                username = target.username,
                bio = target.bio,
                countryIso = target.countryIso,
                avatarUrl = primitives.signMediaUrl(target.avatarUrl),
                backgroundPhotos = target.backgroundPhotos.mapNotNull { primitives.signMediaUrl(it) },
                followersCount = counts.followersCount,
                followingCount = counts.followingCount,
                subscribersCount = counts.subscribersCount,
                iFollow = iFollow,
                followsMe = followsMe,
                isFriend = iFollow && followsMe,
                isBlockedByViewer = false,
                hasBlockedViewer = false,
                isAvailable = true,
                isVerified = target.isVerified,
                syncVersion = target.syncVersion,
                serverEpochMs = now.toEpochMilli()
            )
        )
    }

    override fun listUserConnectionsRls(
        viewerId: UUID,
        targetUserId: UUID,
        kind: String,
        query: String,
        limit: Int,
        offset: Int,
        now: Instant
    ): ConnectionsAccessResult = withServiceRole { conn ->
        val safeKind = primitives.sanitizeConnectionKind(kind) ?: return@withServiceRole ConnectionsAccessResult.InvalidKind
        val targetExists = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { it.next() }
        }
        if (!targetExists) return@withServiceRole ConnectionsAccessResult.NotFound

        if (viewerId != targetUserId) {
            val blocked = conn.prepareStatement(
                "SELECT 1 FROM user_blocks WHERE (blocker_id = ? AND blocked_id = ?) OR (blocker_id = ? AND blocked_id = ?)"
            ).use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.setObject(3, targetUserId)
                s.setObject(4, viewerId)
                s.executeQuery().use { it.next() }
            }
            if (blocked) return@withServiceRole ConnectionsAccessResult.Blocked
        }

        if (safeKind == "SUBSCRIBERS") {
            return@withServiceRole ConnectionsAccessResult.Success(
                kind = safeKind,
                targetUserId = targetUserId,
                items = emptyList(),
                totalCount = 0L,
                nextOffset = offset.coerceAtLeast(0),
                hasMore = false,
                serverEpochMs = now.toEpochMilli()
            )
        }

        val cleanQuery = primitives.sanitizeSearchQuery(query)
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val likePattern = "%${cleanQuery.lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")}%"

        val joinCondition = if (safeKind == "FOLLOWERS") {
            "JOIN user_follows uf ON uf.follower_id = u.id AND uf.followee_id = ?"
        } else {
            "JOIN user_follows uf ON uf.followee_id = u.id AND uf.follower_id = ?"
        }
        val searchClause = if (cleanQuery.isNotBlank()) {
            """
            AND (
                LOWER(u.display_name) LIKE ? ESCAPE '\'
                OR LOWER(COALESCE(u.username, '')) LIKE ? ESCAPE '\'
                OR EXISTS (
                    SELECT 1 FROM user_nicknames un
                    WHERE un.viewer_id = ? AND un.target_user_id = u.id AND LOWER(un.nickname) LIKE ? ESCAPE '\'
                )
            )
            """.trimIndent()
        } else ""

        val totalCount = conn.prepareStatement(
            """
            SELECT COUNT(*)
            FROM users u
            $joinCondition
            WHERE NOT EXISTS (
                SELECT 1 FROM user_blocks b
                WHERE (b.blocker_id = ? AND b.blocked_id = u.id)
                   OR (b.blocker_id = u.id AND b.blocked_id = ?)
            )
            """.trimIndent()
        ).use { s ->
            s.setObject(1, targetUserId)
            s.setObject(2, viewerId)
            s.setObject(3, viewerId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }

        val sql = """
            SELECT
                u.id,
                u.display_name,
                (
                    SELECT n.nickname FROM user_nicknames n
                    WHERE n.viewer_id = ? AND n.target_user_id = u.id
                ) AS custom_nickname,
                COALESCE(u.username, 'tele283838') AS username,
                u.country_iso,
                u.avatar_url,
                EXISTS(SELECT 1 FROM user_follows f1 WHERE f1.follower_id = ? AND f1.followee_id = u.id) AS i_follow,
                EXISTS(SELECT 1 FROM user_follows f2 WHERE f2.follower_id = u.id AND f2.followee_id = ?) AS follows_me
            FROM users u
            $joinCondition
            WHERE NOT EXISTS (
                SELECT 1 FROM user_blocks b
                WHERE (b.blocker_id = ? AND b.blocked_id = u.id)
                   OR (b.blocker_id = u.id AND b.blocked_id = ?)
            )
            $searchClause
            ORDER BY uf.created_at DESC, LOWER(u.display_name) ASC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val rows = mutableListOf<ConnectionUserRow>()
        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, targetUserId)
            stmt.setObject(idx++, viewerId)
            stmt.setObject(idx++, viewerId)
            if (cleanQuery.isNotBlank()) {
                stmt.setString(idx++, likePattern)
                stmt.setString(idx++, likePattern)
                stmt.setObject(idx++, viewerId)
                stmt.setString(idx++, likePattern)
            }
            stmt.setInt(idx++, safeLimit + 1)
            stmt.setInt(idx, safeOffset)

            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val iFollow = rs.getBoolean(7)
                    val followsMe = rs.getBoolean(8)
                    rows.add(
                        ConnectionUserRow(
                            id = rs.getObject(1, UUID::class.java),
                            displayName = rs.getString(2),
                            customNickname = rs.getString(3),
                            username = rs.getString(4),
                            countryIso = rs.getString(5),
                            avatarUrl = primitives.signMediaUrl(rs.getString(6)),
                            iFollow = iFollow,
                            followsMe = followsMe,
                            isFriend = iFollow && followsMe
                        )
                    )
                }
            }
        }

        val hasMore = rows.size > safeLimit
        val items = rows.take(safeLimit)
        ConnectionsAccessResult.Success(
            kind = safeKind,
            targetUserId = targetUserId,
            items = items,
            totalCount = totalCount,
            nextOffset = safeOffset + items.size,
            hasMore = hasMore,
            serverEpochMs = now.toEpochMilli()
        )
    }

    override fun setNicknameRls(
        viewerId: UUID,
        targetUserId: UUID,
        nickname: String,
        now: Instant
    ): NicknameMutationResult = withUserRls(viewerId) { conn ->
        if (viewerId == targetUserId) return@withUserRls NicknameMutationResult.InvalidTarget

        val targetExists = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { it.next() }
        }
        if (!targetExists) return@withUserRls NicknameMutationResult.NotFound

        val blocked = conn.prepareStatement(
            "SELECT 1 FROM user_blocks WHERE (blocker_id = ? AND blocked_id = ?) OR (blocker_id = ? AND blocked_id = ?)"
        ).use { s ->
            s.setObject(1, viewerId)
            s.setObject(2, targetUserId)
            s.setObject(3, targetUserId)
            s.setObject(4, viewerId)
            s.executeQuery().use { it.next() }
        }
        if (blocked) return@withUserRls NicknameMutationResult.Blocked

        val cleanNickname = primitives.sanitizeNickname(nickname).orEmpty()
        if (cleanNickname.isBlank()) {
            conn.prepareStatement("DELETE FROM user_nicknames WHERE viewer_id = ? AND target_user_id = ?").use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.executeUpdate()
            }
            return@withUserRls NicknameMutationResult.Success(targetUserId, null, now.toEpochMilli())
        }

        conn.prepareStatement(
            """
            INSERT INTO user_nicknames (viewer_id, target_user_id, nickname, updated_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (viewer_id, target_user_id)
            DO UPDATE SET nickname = EXCLUDED.nickname, updated_at = EXCLUDED.updated_at
            """.trimIndent()
        ).use { s ->
            s.setObject(1, viewerId)
            s.setObject(2, targetUserId)
            s.setString(3, cleanNickname)
            s.setTimestamp(4, Timestamp.from(now))
            s.executeUpdate()
        }
        NicknameMutationResult.Success(targetUserId, cleanNickname, now.toEpochMilli())
    }

    override fun setBlockRls(
        viewerId: UUID,
        targetUserId: UUID,
        block: Boolean,
        now: Instant
    ): BlockMutationResult = withServiceRole { conn ->
        if (viewerId == targetUserId) return@withServiceRole BlockMutationResult.InvalidTarget
        val targetExists = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { it.next() }
        }
        if (!targetExists) return@withServiceRole BlockMutationResult.NotFound

        if (block) {
            conn.prepareStatement(
                "INSERT INTO user_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?) ON CONFLICT (blocker_id, blocked_id) DO NOTHING"
            ).use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.setTimestamp(3, Timestamp.from(now))
                s.executeUpdate()
            }
            conn.prepareStatement(
                "DELETE FROM user_follows WHERE (follower_id = ? AND followee_id = ?) OR (follower_id = ? AND followee_id = ?)"
            ).use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.setObject(3, targetUserId)
                s.setObject(4, viewerId)
                s.executeUpdate()
            }
        } else {
            conn.prepareStatement("DELETE FROM user_blocks WHERE blocker_id = ? AND blocked_id = ?").use { s ->
                s.setObject(1, viewerId)
                s.setObject(2, targetUserId)
                s.executeUpdate()
            }
        }

        val hasBlockedViewer = conn.prepareStatement("SELECT 1 FROM user_blocks WHERE blocker_id = ? AND blocked_id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.setObject(2, viewerId)
            s.executeQuery().use { it.next() }
        }

        BlockMutationResult.Success(
            targetUserId = targetUserId,
            isBlockedByViewer = block,
            hasBlockedViewer = hasBlockedViewer,
            iFollow = false,
            followsMe = false,
            isFriend = false,
            serverEpochMs = now.toEpochMilli()
        )
    }

    override fun submitReportRls(
        reporterId: UUID,
        targetUserId: UUID,
        reason: String,
        details: String,
        alsoBlock: Boolean,
        idempotencyKey: String,
        now: Instant
    ): ReportSubmissionResult = withServiceRole { conn ->
        if (reporterId == targetUserId) return@withServiceRole ReportSubmissionResult.InvalidInput
        val cleanReason = primitives.sanitizeReportReason(reason) ?: return@withServiceRole ReportSubmissionResult.InvalidInput
        val cleanKey = primitives.sanitizeIdempotencyKey(idempotencyKey) ?: return@withServiceRole ReportSubmissionResult.InvalidInput
        val cleanDetails = primitives.sanitizeReportDetails(details)

        val targetExists = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { it.next() }
        }
        if (!targetExists) return@withServiceRole ReportSubmissionResult.NotFound

        conn.prepareStatement(
            "SELECT id, reason, created_at FROM user_reports WHERE reporter_id = ? AND idempotency_key = ?"
        ).use { s ->
            s.setObject(1, reporterId)
            s.setString(2, cleanKey)
            s.executeQuery().use { rs ->
                if (rs.next()) {
                    return@withServiceRole ReportSubmissionResult.Success(
                        reportId = rs.getObject(1, UUID::class.java),
                        targetUserId = targetUserId,
                        reason = rs.getString(2),
                        blockedUser = alsoBlock,
                        createdAtEpochMs = rs.getTimestamp(3).toInstant().toEpochMilli()
                    )
                }
            }
        }

        conn.prepareStatement("DELETE FROM api_rate_limits WHERE expires_at <= ?").use { s ->
            s.setTimestamp(1, Timestamp.from(now))
            s.executeUpdate()
        }
        val keyHash = primitives.hmacSha256Hex(reporterId.toString())
        var count = 0
        var minExp: Instant? = null
        conn.prepareStatement(
            "SELECT COUNT(*), MIN(expires_at) FROM api_rate_limits WHERE action_name = 'REPORT_HOUR' AND bucket_key_hash = ? AND expires_at > ?"
        ).use { s ->
            s.setString(1, keyHash)
            s.setTimestamp(2, Timestamp.from(now))
            s.executeQuery().use { rs ->
                if (rs.next()) {
                    count = rs.getInt(1)
                    minExp = rs.getTimestamp(2)?.toInstant()
                }
            }
        }
        if (count >= 5) {
            val retry = ((minExp?.epochSecond ?: (now.epochSecond + 3600L)) - now.epochSecond).coerceAtLeast(1L)
            return@withServiceRole ReportSubmissionResult.RateLimited(retry)
        }

        conn.prepareStatement(
            "INSERT INTO api_rate_limits (action_name, bucket_key_hash, created_at, expires_at) VALUES ('REPORT_HOUR', ?, ?, ?)"
        ).use { s ->
            s.setString(1, keyHash)
            s.setTimestamp(2, Timestamp.from(now))
            s.setTimestamp(3, Timestamp.from(now.plusSeconds(3600L)))
            s.executeUpdate()
        }

        val reportId = UUID.randomUUID()
        conn.prepareStatement(
            "INSERT INTO user_reports (id, reporter_id, target_user_id, reason, details, idempotency_key, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)"
        ).use { s ->
            s.setObject(1, reportId)
            s.setObject(2, reporterId)
            s.setObject(3, targetUserId)
            s.setString(4, cleanReason)
            s.setString(5, cleanDetails)
            s.setString(6, cleanKey)
            s.setTimestamp(7, Timestamp.from(now))
            s.executeUpdate()
        }

        if (alsoBlock) {
            conn.prepareStatement(
                "INSERT INTO user_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?) ON CONFLICT (blocker_id, blocked_id) DO NOTHING"
            ).use { s ->
                s.setObject(1, reporterId)
                s.setObject(2, targetUserId)
                s.setTimestamp(3, Timestamp.from(now))
                s.executeUpdate()
            }
            conn.prepareStatement(
                "DELETE FROM user_follows WHERE (follower_id = ? AND followee_id = ?) OR (follower_id = ? AND followee_id = ?)"
            ).use { s ->
                s.setObject(1, reporterId)
                s.setObject(2, targetUserId)
                s.setObject(3, targetUserId)
                s.setObject(4, reporterId)
                s.executeUpdate()
            }
        }

        ReportSubmissionResult.Success(
            reportId = reportId,
            targetUserId = targetUserId,
            reason = cleanReason,
            blockedUser = alsoBlock,
            createdAtEpochMs = now.toEpochMilli()
        )
    }

    override fun listConnectedUserIdsRls(userId: UUID): List<UUID> = withServiceRole { conn ->
        val ids = linkedSetOf<UUID>()
        conn.prepareStatement(
            "SELECT follower_id FROM user_follows WHERE followee_id = ? UNION SELECT followee_id FROM user_follows WHERE follower_id = ?"
        ).use { s ->
            s.setObject(1, userId)
            s.setObject(2, userId)
            s.executeQuery().use { rs ->
                while (rs.next()) {
                    ids.add(rs.getObject(1, UUID::class.java))
                }
            }
        }
        ids.toList()
    }

    override fun isBlockedBetween(userA: UUID, userB: UUID): Boolean = withServiceRole { conn ->
        conn.prepareStatement(
            "SELECT 1 FROM user_blocks WHERE (blocker_id = ? AND blocked_id = ?) OR (blocker_id = ? AND blocked_id = ?) LIMIT 1"
        ).use { s ->
            s.setObject(1, userA)
            s.setObject(2, userB)
            s.setObject(3, userB)
            s.setObject(4, userA)
            s.executeQuery().use { it.next() }
        }
    }

    override fun getCustomNickname(viewerId: UUID, targetUserId: UUID): String? = withUserRls(viewerId) { conn ->
        conn.prepareStatement("SELECT nickname FROM user_nicknames WHERE viewer_id = ? AND target_user_id = ?").use { s ->
            s.setObject(1, viewerId)
            s.setObject(2, targetUserId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }
    }

    override fun revokeSession(userId: UUID, sessionId: UUID) = withUserRls(userId) { conn ->
        val now = Timestamp.from(Instant.now())
        conn.prepareStatement("UPDATE auth_sessions SET revoked_at = ? WHERE id = ? AND user_id = ?").use { stmt ->
            stmt.setTimestamp(1, now)
            stmt.setObject(2, sessionId)
            stmt.setObject(3, userId)
            stmt.executeUpdate()
        }
        conn.prepareStatement("UPDATE refresh_tokens SET revoked_at = ? WHERE session_id = ? AND user_id = ?").use { stmt ->
            stmt.setTimestamp(1, now)
            stmt.setObject(2, sessionId)
            stmt.setObject(3, userId)
            stmt.executeUpdate()
        }
        Unit
    }

    override fun recordAudit(
        userId: UUID?,
        sessionId: UUID?,
        eventType: String,
        ipHash: String?,
        deviceIdHash: String?,
        detailsJson: String
    ) = withServiceRole { conn ->
        conn.prepareStatement(
            "INSERT INTO audit_logs (user_id, session_id, event_type, ip_hash, device_id_hash, metadata) VALUES (?, ?, ?, ?, ?, ?::jsonb)"
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, sessionId)
            stmt.setString(3, eventType)
            stmt.setString(4, ipHash)
            stmt.setString(5, deviceIdHash)
            stmt.setString(6, detailsJson)
            stmt.executeUpdate()
        }
        Unit
    }

    private fun mapUser(rs: java.sql.ResultSet): UserRecord {
        val bgJson = rs.getString(16) ?: "[]"
        val bgList = runCatching { Json.decodeFromString<List<String>>(bgJson) }.getOrDefault(emptyList())
        return UserRecord(
            id = rs.getObject(1, UUID::class.java),
            firebaseUid = rs.getString(2),
            phoneE164 = rs.getString(3),
            googleSub = rs.getString(4),
            appleSub = rs.getString(5),
            displayName = rs.getString(6),
            username = rs.getString(7) ?: "tele283838",
            bio = rs.getString(8) ?: "",
            dateOfBirth = rs.getDate(9)?.toLocalDate()?.toString(),
            gender = rs.getString(10),
            countryIso = rs.getString(11),
            authProvider = rs.getString(12) ?: "PHONE",
            phoneVerified = rs.getBoolean(13),
            avatarUrl = rs.getString(14),
            isVerified = rs.getBoolean(15),
            backgroundPhotos = bgList,
            riskStatus = rs.getString(17),
            syncVersion = rs.getLong(18),
            updatedAt = rs.getTimestamp(19).toInstant()
        )
    }

    companion object {
        private const val USER_COLUMNS = """
            id, firebase_uid, phone_e164, google_sub, apple_sub,
            display_name, username, bio, date_of_birth, gender, country_iso,
            auth_provider, phone_verified, avatar_url, is_verified,
            background_photos_json::text, risk_status, sync_version, updated_at
        """
    }
}

class InMemoryRlsRepository(
    private val primitives: SecurityPrimitives = SecurityPrimitives("test-pepper-01234567890123456789012345")
) : TelefamRepository {
    private val users = ConcurrentHashMap<UUID, UserRecord>()
    private val sessions = ConcurrentHashMap<UUID, AuthSessionRecord>()
    private val refreshTokens = ConcurrentHashMap<String, RefreshTokenRecord>()
    private val mediaAssets = ConcurrentHashMap<UUID, MediaAssetRecord>()
    private val rateBuckets = mutableMapOf<String, MutableList<Instant>>()
    private val follows = mutableSetOf<Pair<UUID, UUID>>()
    private val followIdempotency = ConcurrentHashMap<Pair<String, UUID>, FollowIdempotencyEntry>()
    private val nicknames = ConcurrentHashMap<Pair<UUID, UUID>, String>()
    private val blocks = mutableSetOf<Pair<UUID, UUID>>()
    private val reports = ConcurrentHashMap<Pair<UUID, String>, ReportSubmissionResult.Success>()
    val auditEvents = mutableListOf<String>()

    @Synchronized
    override fun checkAndConsumeOtpQuota(deviceHash: String, ipHash: String, phoneHash: String, now: Instant): OtpQuotaResult {
        val keys = listOf("D:$deviceHash", "I:$ipHash", "P:$phoneHash")
        val windowStart = now.minusSeconds(3600)
        var maxCount = 0
        var earliest: Instant? = null

        for (key in keys) {
            val entries = rateBuckets.getOrPut(key) { mutableListOf() }
            entries.removeIf { !it.isAfter(windowStart) }
            if (entries.size > maxCount) maxCount = entries.size
            if (entries.size >= 2) {
                val first = entries.minOrNull()
                if (first != null && (earliest == null || first.isBefore(earliest))) {
                    earliest = first
                }
            }
        }

        if (maxCount >= 2) {
            val exp = (earliest ?: now).plusSeconds(3600)
            val retry = (exp.epochSecond - now.epochSecond).coerceAtLeast(1L)
            return OtpQuotaResult(allowed = false, remainingAttempts = 0, retryAfterSeconds = retry)
        }

        for (key in keys) {
            rateBuckets.getOrPut(key) { mutableListOf() }.add(now)
        }
        return OtpQuotaResult(allowed = true, remainingAttempts = (2 - (maxCount + 1)).coerceAtLeast(0), retryAfterSeconds = 0L)
    }

    @Synchronized
    override fun checkAndConsumeActionQuota(
        actionName: String,
        keyHash: String,
        maxPerWindow: Int,
        windowSeconds: Long,
        now: Instant
    ): OtpQuotaResult {
        val bucketKey = "A:$actionName:$keyHash"
        val windowStart = now.minusSeconds(windowSeconds)
        val entries = rateBuckets.getOrPut(bucketKey) { mutableListOf() }
        entries.removeIf { !it.isAfter(windowStart) }
        if (entries.size >= maxPerWindow) {
            val exp = (entries.minOrNull() ?: now).plusSeconds(windowSeconds)
            val retry = (exp.epochSecond - now.epochSecond).coerceAtLeast(1L)
            return OtpQuotaResult(false, 0, retry)
        }
        entries.add(now)
        return OtpQuotaResult(true, (maxPerWindow - entries.size).coerceAtLeast(0), 0L)
    }

    @Synchronized
    override fun upsertPhoneUser(firebaseUid: String, phoneE164: String, suggestedCountryIso: String?): UserRecord {
        val cleanCountry = primitives.sanitizeCountryIso(suggestedCountryIso)
        val existing = users.values.firstOrNull { it.phoneE164 == phoneE164 }
        val updated = existing?.copy(
            firebaseUid = existing.firebaseUid ?: firebaseUid,
            isVerified = true,
            phoneVerified = true,
            countryIso = existing.countryIso ?: cleanCountry,
            syncVersion = existing.syncVersion + 1,
            updatedAt = Instant.now()
        ) ?: UserRecord(
            id = UUID.randomUUID(),
            firebaseUid = firebaseUid,
            phoneE164 = phoneE164,
            googleSub = null,
            appleSub = null,
            displayName = "Telefam User",
            username = primitives.generateDefaultUsername("tele"),
            countryIso = cleanCountry,
            authProvider = "PHONE",
            phoneVerified = true,
            isVerified = true,
            riskStatus = "TRUSTED",
            syncVersion = 1L,
            updatedAt = Instant.now()
        )
        users[updated.id] = updated
        return updated
    }

    @Synchronized
    override fun upsertSocialUser(
        provider: String,
        subject: String,
        firebaseUid: String?,
        displayName: String,
        avatarUrl: String?,
        suggestedCountryIso: String?
    ): UserRecord {
        val authProv = if (provider == "apple") "APPLE" else "GOOGLE"
        val cleanCountry = primitives.sanitizeCountryIso(suggestedCountryIso)
        val existing = users.values.firstOrNull {
            if (provider == "apple") it.appleSub == subject else it.googleSub == subject
        }
        val updated = existing?.copy(
            countryIso = existing.countryIso ?: cleanCountry,
            avatarUrl = existing.avatarUrl ?: avatarUrl,
            isVerified = true,
            syncVersion = existing.syncVersion + 1,
            updatedAt = Instant.now()
        ) ?: UserRecord(
            id = UUID.randomUUID(),
            firebaseUid = firebaseUid,
            phoneE164 = null,
            googleSub = if (provider == "google") subject else null,
            appleSub = if (provider == "apple") subject else null,
            displayName = primitives.generateDefaultDisplayName(authProv, displayName),
            username = primitives.generateDefaultUsername(if (provider == "google") "google" else "tele"),
            countryIso = cleanCountry,
            authProvider = authProv,
            phoneVerified = false,
            avatarUrl = avatarUrl,
            isVerified = true,
            riskStatus = "TRUSTED",
            syncVersion = 1L,
            updatedAt = Instant.now()
        )
        users[updated.id] = updated
        return updated
    }

    override fun findUserByIdRls(userId: UUID): UserRecord? = users[userId]

    @Synchronized
    override fun updateProfileRls(
        userId: UUID,
        displayName: String,
        username: String,
        bio: String,
        dateOfBirth: LocalDate?,
        gender: String?,
        countryIso: String?
    ): ProfileUpdateResult {
        val current = users[userId] ?: return ProfileUpdateResult.NotFound
        if (users.values.any { it.id != userId && it.username.equals(username, ignoreCase = true) }) {
            return ProfileUpdateResult.UsernameTaken
        }
        val updated = current.copy(
            displayName = displayName,
            username = username,
            bio = bio,
            dateOfBirth = dateOfBirth?.toString() ?: current.dateOfBirth,
            gender = gender ?: current.gender,
            countryIso = countryIso ?: current.countryIso,
            syncVersion = current.syncVersion + 1,
            updatedAt = Instant.now()
        )
        users[userId] = updated
        return ProfileUpdateResult.Updated(updated)
    }

    @Synchronized
    override fun saveMediaAssetRls(
        userId: UUID,
        kind: MediaKind,
        slotIndex: Int,
        sanitized: SanitizedMediaResult,
        publicUrl: String
    ): UserRecord? {
        val current = users[userId] ?: return null
        mediaAssets[sanitized.mediaId] = MediaAssetRecord(
            id = sanitized.mediaId,
            userId = userId,
            kind = kind,
            slotIndex = slotIndex.coerceIn(0, 4),
            storageKey = sanitized.storageKey,
            mimeType = sanitized.mimeType,
            byteSize = sanitized.byteSize,
            width = sanitized.width,
            height = sanitized.height,
            sha256Hex = sanitized.sha256Hex
        )
        val updated = if (kind == MediaKind.AVATAR) {
            current.copy(
                avatarUrl = publicUrl,
                syncVersion = current.syncVersion + 1,
                updatedAt = Instant.now()
            )
        } else {
            val list = current.backgroundPhotos.toMutableList()
            val safeSlot = slotIndex.coerceIn(0, 4)
            if (safeSlot < list.size) {
                list[safeSlot] = publicUrl
            } else if (list.size < 5) {
                list.add(publicUrl)
            } else {
                list[4] = publicUrl
            }
            current.copy(
                backgroundPhotos = list.take(5),
                syncVersion = current.syncVersion + 1,
                updatedAt = Instant.now()
            )
        }
        users[userId] = updated
        return updated
    }

    @Synchronized
    override fun removeBackgroundSlotRls(userId: UUID, slotIndex: Int): UserRecord? {
        val current = users[userId] ?: return null
        val list = current.backgroundPhotos.toMutableList()
        if (slotIndex in list.indices) {
            list.removeAt(slotIndex)
        }
        val updated = current.copy(
            backgroundPhotos = list,
            syncVersion = current.syncVersion + 1,
            updatedAt = Instant.now()
        )
        users[userId] = updated
        return updated
    }

    override fun findMediaAsset(mediaId: UUID): MediaAssetRecord? = mediaAssets[mediaId]

    @Synchronized
    override fun linkVerifiedPhoneToUser(
        userId: UUID,
        sessionId: UUID,
        firebaseUid: String,
        phoneE164: String,
        countryIso: String?
    ): Pair<UserRecord, AuthSessionRecord>? {
        val current = users[userId] ?: return null
        if (users.values.any { it.id != userId && it.phoneE164 == phoneE164 }) return null
        val updated = current.copy(
            phoneE164 = phoneE164,
            firebaseUid = current.firebaseUid ?: firebaseUid,
            phoneVerified = true,
            riskStatus = "TRUSTED",
            countryIso = primitives.sanitizeCountryIso(countryIso) ?: current.countryIso,
            syncVersion = current.syncVersion + 1,
            updatedAt = Instant.now()
        )
        users[userId] = updated
        val session = sessions[sessionId]?.copy(riskLevel = "TRUSTED") ?: return null
        sessions[sessionId] = session
        return updated to session
    }

    override fun createSessionAndRefreshToken(
        userId: UUID,
        deviceIdHash: String,
        deviceKeyThumbprint: String,
        devicePublicKeyB64: String,
        platform: String,
        riskLevel: String,
        refreshTokenHash: String,
        expiresAt: Instant
    ): AuthSessionRecord {
        val sessionId = UUID.randomUUID()
        val session = AuthSessionRecord(sessionId, userId, deviceIdHash, deviceKeyThumbprint, devicePublicKeyB64, platform.uppercase(), riskLevel)
        sessions[sessionId] = session
        refreshTokens[refreshTokenHash] = RefreshTokenRecord(
            id = UUID.randomUUID(),
            sessionId = sessionId,
            userId = userId,
            tokenFamilyId = UUID.randomUUID(),
            tokenHash = refreshTokenHash,
            expiresAt = expiresAt
        )
        return session
    }

    override fun findSessionById(sessionId: UUID): AuthSessionRecord? = sessions[sessionId]

    @Synchronized
    override fun rotateRefreshToken(
        presentedTokenHash: String,
        newTokenHash: String,
        newExpiresAt: Instant,
        deviceIdHash: String,
        now: Instant
    ): Pair<UserRecord, AuthSessionRecord>? {
        val token = refreshTokens[presentedTokenHash] ?: return null
        if (token.usedAt != null) {
            refreshTokens.entries.filter { it.value.tokenFamilyId == token.tokenFamilyId }
                .forEach { refreshTokens[it.key] = it.value.copy(revokedAt = now) }
            sessions[token.sessionId]?.let { sessions[token.sessionId] = it.copy(revokedAt = now) }
            return null
        }
        if (token.revokedAt != null || token.expiresAt.isBefore(now)) return null
        val session = sessions[token.sessionId] ?: return null
        if (session.revokedAt != null || session.deviceIdHash != deviceIdHash) return null

        refreshTokens[presentedTokenHash] = token.copy(usedAt = now)
        refreshTokens[newTokenHash] = RefreshTokenRecord(
            id = UUID.randomUUID(),
            sessionId = session.id,
            userId = session.userId,
            tokenFamilyId = token.tokenFamilyId,
            tokenHash = newTokenHash,
            expiresAt = newExpiresAt
        )
        val user = users[session.userId] ?: return null
        return user to session
    }

    @Synchronized
    override fun listContactsRls(
        viewerId: UUID,
        tab: String,
        query: String,
        countryIso: String?,
        sort: String,
        limit: Int,
        offset: Int,
        now: Instant
    ): ContactsPageResult {
        val safeTab = primitives.sanitizeContactsTab(tab)
        val safeSort = primitives.sanitizeContactsSort(sort)
        val safeCountry = primitives.sanitizeCountryIso(countryIso)
        val cleanQuery = primitives.sanitizeSearchQuery(query)
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)

        val viewer = users[viewerId]
        val viewerCountry = viewer?.countryIso
        val viewerFollowing = follows.filter { it.first == viewerId }.map { it.second }.toSet()
        val recentCutoff = now.minusSeconds(7L * 86400L)
        val matchingIsos = if (cleanQuery.isNotBlank()) primitives.matchingCountryIsos(cleanQuery).toSet() else emptySet()
        val qLower = cleanQuery.lowercase()

        val candidates = users.values
            .filter { it.id != viewerId }
            .filter { !blocks.contains(viewerId to it.id) && !blocks.contains(it.id to viewerId) }
            .filter { safeCountry == null || it.countryIso == safeCountry }
            .filter { u ->
                if (cleanQuery.isBlank()) true
                else {
                    val nick = nicknames[viewerId to u.id]?.lowercase().orEmpty()
                    u.displayName.lowercase().contains(qLower) ||
                        nick.contains(qLower) ||
                        u.username.lowercase().contains(qLower) ||
                        (u.countryIso?.lowercase()?.contains(qLower) == true) ||
                        (u.countryIso != null && u.countryIso in matchingIsos)
                }
            }
            .map { u ->
                val iFollow = follows.contains(viewerId to u.id)
                val followsMe = follows.contains(u.id to viewerId)
                val mutualCount = viewerFollowing.count { mid -> follows.contains(mid to u.id) }
                val score = (if (followsMe) 50 else 0) +
                    (if (mutualCount > 0) 35 + mutualCount.coerceAtMost(5) * 5 else 0) +
                    (if (viewerCountry != null && u.countryIso == viewerCountry) 25 else 0) +
                    (if (!u.avatarUrl.isNullOrBlank()) 10 else 0) +
                    (if (!u.updatedAt.isBefore(recentCutoff)) 15 else 0)
                u to ContactDirectoryRow(
                    id = u.id,
                    displayName = u.displayName,
                    customNickname = nicknames[viewerId to u.id],
                    username = u.username,
                    countryIso = u.countryIso,
                    avatarUrl = primitives.signMediaUrl(u.avatarUrl),
                    iFollow = iFollow,
                    followsMe = followsMe,
                    isFriend = iFollow && followsMe,
                    mutualCount = mutualCount,
                    suggestionScore = score
                )
            }
            .filter { (_, row) ->
                when (safeTab) {
                    "FOLLOWERS" -> row.followsMe
                    "FOLLOWING" -> row.iFollow
                    else -> true
                }
            }
            .sortedWith { (u1, r1), (u2, r2) ->
                when (safeSort) {
                    "NAME" -> compareValuesBy(
                        r1 to r1,
                        r2 to r2,
                        { it.first.displayName.lowercase() },
                        { it.first.username.lowercase() },
                        { it.first.id }
                    )
                    "COUNTRY" -> compareValuesBy(
                        r1,
                        r2,
                        { it.countryIso ?: "ZZ" },
                        { -it.suggestionScore },
                        { it.id }
                    )
                    "MUTUAL" -> compareValuesBy(
                        r1,
                        r2,
                        { -it.mutualCount },
                        { if (it.followsMe) 0 else 1 },
                        { -it.suggestionScore },
                        { it.id }
                    )
                    else -> {
                        val s = r2.suggestionScore.compareTo(r1.suggestionScore)
                        if (s != 0) s
                        else {
                            val t = u2.updatedAt.compareTo(u1.updatedAt)
                            if (t != 0) t else r1.id.compareTo(r2.id)
                        }
                    }
                }
            }
            .map { it.second }

        val sliced = candidates.drop(safeOffset).take(safeLimit + 1)
        val hasMore = sliced.size > safeLimit
        val items = sliced.take(safeLimit)
        return ContactsPageResult(
            items = items,
            nextOffset = safeOffset + items.size,
            hasMore = hasMore,
            serverEpochMs = now.toEpochMilli()
        )
    }

    @Synchronized
    override fun mutateFollowWithLimitsRls(
        viewerId: UUID,
        targetUserId: UUID,
        follow: Boolean,
        idempotencyKey: String,
        now: Instant
    ): FollowMutationResult {
        if (viewerId == targetUserId) return FollowMutationResult.InvalidTarget
        if (!users.containsKey(targetUserId)) return FollowMutationResult.NotFound
        if (blocks.contains(viewerId to targetUserId) || blocks.contains(targetUserId to viewerId)) {
            return FollowMutationResult.Blocked
        }

        followIdempotency.entries.removeIf { !it.value.expiresAt.isAfter(now) }
        val existing = followIdempotency[idempotencyKey to viewerId]
        if (existing != null && existing.expiresAt.isAfter(now)) {
            return FollowMutationResult.Success(
                targetUserId = targetUserId,
                iFollow = existing.iFollow,
                followsMe = existing.followsMe,
                isFriend = existing.isFriend,
                serverEpochMs = now.toEpochMilli()
            )
        }

        val keyHash = primitives.hmacSha256Hex(viewerId.toString())
        val windows = listOf(
            Triple("FOLLOW_MIN", 10, 60L),
            Triple("FOLLOW_HOUR", 60, 3600L),
            Triple("FOLLOW_DAY", 250, 86400L)
        )
        var maxRetryAfter = 0L
        for ((actionName, cap, windowSec) in windows) {
            val bucketKey = "A:$actionName:$keyHash"
            val cutoff = now.minusSeconds(windowSec)
            val entries = rateBuckets.getOrPut(bucketKey) { mutableListOf() }
            entries.removeIf { !it.isAfter(cutoff) }
            if (entries.size >= cap) {
                val exp = (entries.minOrNull() ?: now).plusSeconds(windowSec)
                val retry = (exp.epochSecond - now.epochSecond).coerceAtLeast(1L)
                if (retry > maxRetryAfter) maxRetryAfter = retry
            }
        }
        if (maxRetryAfter > 0L) {
            return FollowMutationResult.RateLimited(maxRetryAfter)
        }

        for ((actionName, _, _) in windows) {
            rateBuckets.getOrPut("A:$actionName:$keyHash") { mutableListOf() }.add(now)
        }

        if (follow) {
            follows.add(viewerId to targetUserId)
        } else {
            follows.remove(viewerId to targetUserId)
        }

        val followsMe = follows.contains(targetUserId to viewerId)
        val isFriend = follow && followsMe
        followIdempotency[idempotencyKey to viewerId] = FollowIdempotencyEntry(
            iFollow = follow,
            followsMe = followsMe,
            isFriend = isFriend,
            expiresAt = now.plusSeconds(86400L)
        )

        return FollowMutationResult.Success(
            targetUserId = targetUserId,
            iFollow = follow,
            followsMe = followsMe,
            isFriend = isFriend,
            serverEpochMs = now.toEpochMilli()
        )
    }

    @Synchronized
    override fun getProfileCountsRls(userId: UUID): ProfileCounts {
        val followersCount = follows.count { it.second == userId }.toLong()
        val followingCount = follows.count { it.first == userId }.toLong()
        return ProfileCounts(followersCount = followersCount, followingCount = followingCount, subscribersCount = 0L)
    }

    @Synchronized
    override fun getPublicProfileRls(viewerId: UUID, targetUserId: UUID, now: Instant): PublicProfileResult {
        val target = users[targetUserId] ?: return PublicProfileResult.NotFound
        val isBlockedByViewer = viewerId != targetUserId && blocks.contains(viewerId to targetUserId)
        val hasBlockedViewer = viewerId != targetUserId && blocks.contains(targetUserId to viewerId)
        val customNickname = if (viewerId == targetUserId) null else nicknames[viewerId to targetUserId]

        if (hasBlockedViewer) {
            return PublicProfileResult.Found(
                PublicUserProfileRecord(
                    id = target.id,
                    displayName = "Telefam User",
                    customNickname = null,
                    username = target.username,
                    bio = "",
                    countryIso = null,
                    avatarUrl = null,
                    backgroundPhotos = emptyList(),
                    followersCount = 0L,
                    followingCount = 0L,
                    subscribersCount = 0L,
                    iFollow = false,
                    followsMe = false,
                    isFriend = false,
                    isBlockedByViewer = isBlockedByViewer,
                    hasBlockedViewer = true,
                    isAvailable = false,
                    isVerified = false,
                    syncVersion = target.syncVersion,
                    serverEpochMs = now.toEpochMilli()
                )
            )
        }
        if (isBlockedByViewer) {
            return PublicProfileResult.Found(
                PublicUserProfileRecord(
                    id = target.id,
                    displayName = target.displayName,
                    customNickname = customNickname,
                    username = target.username,
                    bio = "",
                    countryIso = target.countryIso,
                    avatarUrl = null,
                    backgroundPhotos = emptyList(),
                    followersCount = 0L,
                    followingCount = 0L,
                    subscribersCount = 0L,
                    iFollow = false,
                    followsMe = false,
                    isFriend = false,
                    isBlockedByViewer = true,
                    hasBlockedViewer = false,
                    isAvailable = false,
                    isVerified = target.isVerified,
                    syncVersion = target.syncVersion,
                    serverEpochMs = now.toEpochMilli()
                )
            )
        }

        val counts = getProfileCountsRls(targetUserId)
        val iFollow = viewerId != targetUserId && follows.contains(viewerId to targetUserId)
        val followsMe = viewerId != targetUserId && follows.contains(targetUserId to viewerId)
        return PublicProfileResult.Found(
            PublicUserProfileRecord(
                id = target.id,
                displayName = target.displayName,
                customNickname = customNickname,
                username = target.username,
                bio = target.bio,
                countryIso = target.countryIso,
                avatarUrl = primitives.signMediaUrl(target.avatarUrl),
                backgroundPhotos = target.backgroundPhotos.mapNotNull { primitives.signMediaUrl(it) },
                followersCount = counts.followersCount,
                followingCount = counts.followingCount,
                subscribersCount = counts.subscribersCount,
                iFollow = iFollow,
                followsMe = followsMe,
                isFriend = iFollow && followsMe,
                isBlockedByViewer = false,
                hasBlockedViewer = false,
                isAvailable = true,
                isVerified = target.isVerified,
                syncVersion = target.syncVersion,
                serverEpochMs = now.toEpochMilli()
            )
        )
    }

    @Synchronized
    override fun listUserConnectionsRls(
        viewerId: UUID,
        targetUserId: UUID,
        kind: String,
        query: String,
        limit: Int,
        offset: Int,
        now: Instant
    ): ConnectionsAccessResult {
        val safeKind = primitives.sanitizeConnectionKind(kind) ?: return ConnectionsAccessResult.InvalidKind
        if (!users.containsKey(targetUserId)) return ConnectionsAccessResult.NotFound
        if (viewerId != targetUserId && (blocks.contains(viewerId to targetUserId) || blocks.contains(targetUserId to viewerId))) {
            return ConnectionsAccessResult.Blocked
        }
        if (safeKind == "SUBSCRIBERS") {
            return ConnectionsAccessResult.Success(
                kind = safeKind,
                targetUserId = targetUserId,
                items = emptyList(),
                totalCount = 0L,
                nextOffset = offset.coerceAtLeast(0),
                hasMore = false,
                serverEpochMs = now.toEpochMilli()
            )
        }

        val cleanQuery = primitives.sanitizeSearchQuery(query).lowercase()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val peerIds = if (safeKind == "FOLLOWERS") {
            follows.filter { it.second == targetUserId }.map { it.first }
        } else {
            follows.filter { it.first == targetUserId }.map { it.second }
        }
        val unblockedUsers = peerIds.distinct()
            .mapNotNull { users[it] }
            .filter { !blocks.contains(viewerId to it.id) && !blocks.contains(it.id to viewerId) }
        val totalCount = unblockedUsers.size.toLong()
        val filtered = unblockedUsers
            .filter { u ->
                if (cleanQuery.isBlank()) true
                else {
                    val nick = nicknames[viewerId to u.id]?.lowercase().orEmpty()
                    u.displayName.lowercase().contains(cleanQuery) ||
                        u.username.lowercase().contains(cleanQuery) ||
                        nick.contains(cleanQuery)
                }
            }
            .sortedBy { it.displayName.lowercase() }
            .map { u ->
                val iFollow = viewerId != u.id && follows.contains(viewerId to u.id)
                val followsMe = viewerId != u.id && follows.contains(u.id to viewerId)
                ConnectionUserRow(
                    id = u.id,
                    displayName = u.displayName,
                    customNickname = if (viewerId == u.id) null else nicknames[viewerId to u.id],
                    username = u.username,
                    countryIso = u.countryIso,
                    avatarUrl = primitives.signMediaUrl(u.avatarUrl),
                    iFollow = iFollow,
                    followsMe = followsMe,
                    isFriend = iFollow && followsMe
                )
            }
        val sliced = filtered.drop(safeOffset).take(safeLimit + 1)
        val items = sliced.take(safeLimit)
        return ConnectionsAccessResult.Success(
            kind = safeKind,
            targetUserId = targetUserId,
            items = items,
            totalCount = totalCount,
            nextOffset = safeOffset + items.size,
            hasMore = sliced.size > safeLimit,
            serverEpochMs = now.toEpochMilli()
        )
    }

    @Synchronized
    override fun setNicknameRls(
        viewerId: UUID,
        targetUserId: UUID,
        nickname: String,
        now: Instant
    ): NicknameMutationResult {
        if (viewerId == targetUserId) return NicknameMutationResult.InvalidTarget
        if (!users.containsKey(targetUserId)) return NicknameMutationResult.NotFound
        if (blocks.contains(viewerId to targetUserId) || blocks.contains(targetUserId to viewerId)) {
            return NicknameMutationResult.Blocked
        }
        val clean = primitives.sanitizeNickname(nickname).orEmpty()
        if (clean.isBlank()) {
            nicknames.remove(viewerId to targetUserId)
            return NicknameMutationResult.Success(targetUserId, null, now.toEpochMilli())
        }
        nicknames[viewerId to targetUserId] = clean
        return NicknameMutationResult.Success(targetUserId, clean, now.toEpochMilli())
    }

    @Synchronized
    override fun setBlockRls(
        viewerId: UUID,
        targetUserId: UUID,
        block: Boolean,
        now: Instant
    ): BlockMutationResult {
        if (viewerId == targetUserId) return BlockMutationResult.InvalidTarget
        if (!users.containsKey(targetUserId)) return BlockMutationResult.NotFound
        if (block) {
            blocks.add(viewerId to targetUserId)
            follows.remove(viewerId to targetUserId)
            follows.remove(targetUserId to viewerId)
        } else {
            blocks.remove(viewerId to targetUserId)
        }
        return BlockMutationResult.Success(
            targetUserId = targetUserId,
            isBlockedByViewer = block,
            hasBlockedViewer = blocks.contains(targetUserId to viewerId),
            iFollow = false,
            followsMe = false,
            isFriend = false,
            serverEpochMs = now.toEpochMilli()
        )
    }

    @Synchronized
    override fun submitReportRls(
        reporterId: UUID,
        targetUserId: UUID,
        reason: String,
        details: String,
        alsoBlock: Boolean,
        idempotencyKey: String,
        now: Instant
    ): ReportSubmissionResult {
        if (reporterId == targetUserId) return ReportSubmissionResult.InvalidInput
        val cleanReason = primitives.sanitizeReportReason(reason) ?: return ReportSubmissionResult.InvalidInput
        val cleanKey = primitives.sanitizeIdempotencyKey(idempotencyKey) ?: return ReportSubmissionResult.InvalidInput
        if (!users.containsKey(targetUserId)) return ReportSubmissionResult.NotFound
        reports[reporterId to cleanKey]?.let { return it }

        val keyHash = primitives.hmacSha256Hex(reporterId.toString())
        val quota = checkAndConsumeActionQuota("REPORT_HOUR", keyHash, 5, 3600L, now)
        if (!quota.allowed) return ReportSubmissionResult.RateLimited(quota.retryAfterSeconds)

        if (alsoBlock) {
            blocks.add(reporterId to targetUserId)
            follows.remove(reporterId to targetUserId)
            follows.remove(targetUserId to reporterId)
        }
        val result = ReportSubmissionResult.Success(
            reportId = UUID.randomUUID(),
            targetUserId = targetUserId,
            reason = cleanReason,
            blockedUser = alsoBlock,
            createdAtEpochMs = now.toEpochMilli()
        )
        reports[reporterId to cleanKey] = result
        return result
    }

    @Synchronized
    override fun listConnectedUserIdsRls(userId: UUID): List<UUID> {
        val ids = linkedSetOf<UUID>()
        follows.forEach { (follower, followee) ->
            if (follower == userId) ids.add(followee)
            if (followee == userId) ids.add(follower)
        }
        return ids.toList()
    }

    @Synchronized
    override fun isBlockedBetween(userA: UUID, userB: UUID): Boolean =
        blocks.contains(userA to userB) || blocks.contains(userB to userA)

    @Synchronized
    override fun getCustomNickname(viewerId: UUID, targetUserId: UUID): String? =
        nicknames[viewerId to targetUserId]

    @Synchronized
    override fun revokeSession(userId: UUID, sessionId: UUID) {
        val now = Instant.now()
        val session = sessions[sessionId] ?: return
        if (session.userId != userId) return
        sessions[sessionId] = session.copy(revokedAt = now)
        refreshTokens.entries.filter { it.value.sessionId == sessionId && it.value.userId == userId }
            .forEach { refreshTokens[it.key] = it.value.copy(revokedAt = now) }
    }

    @Synchronized
    override fun recordAudit(userId: UUID?, sessionId: UUID?, eventType: String, ipHash: String?, deviceIdHash: String?, detailsJson: String) {
        auditEvents.add("$eventType:$userId:$sessionId")
    }
}
