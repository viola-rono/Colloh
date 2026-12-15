package com.telefam.developersforrum.app.data.local

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Keep
@Entity(tableName = "cached_public_profiles")
data class CachedPublicProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val customNickname: String? = null,
    val username: String,
    val bio: String = "",
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val backgroundPhotosJson: String = "[]",
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val subscribersCount: Long = 0L,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false,
    val isAvailable: Boolean = true,
    val isVerified: Boolean = false,
    val profileLink: String = "",
    val syncVersion: Long = 1L,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Keep
@Entity(
    tableName = "cached_connections",
    primaryKeys = ["targetUserId", "kind", "peerUserId"],
    indices = [
        Index(value = ["targetUserId", "kind", "orderIndex"]),
        Index(value = ["peerUserId"])
    ]
)
data class CachedConnectionEntity(
    val targetUserId: String,
    val kind: String,
    val peerUserId: String,
    val displayName: String,
    val customNickname: String? = null,
    val username: String,
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val orderIndex: Int = 0,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

object ProfileActionType {
    const val SET_NICKNAME = "SET_NICKNAME"
    const val CLEAR_NICKNAME = "CLEAR_NICKNAME"
    const val BLOCK_USER = "BLOCK_USER"
    const val UNBLOCK_USER = "UNBLOCK_USER"
}

@Keep
@Entity(
    tableName = "pending_profile_actions",
    indices = [Index(value = ["targetUserId"]), Index(value = ["createdAtEpochMs"])]
)
data class PendingProfileActionEntity(
    @PrimaryKey val id: String,
    val targetUserId: String,
    val actionType: String,
    val encryptedPayload: String = "",
    val idempotencyKey: String,
    val status: String = FollowSyncStatus.QUEUED,
    val attemptCount: Int = 0,
    val lastErrorMessage: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
