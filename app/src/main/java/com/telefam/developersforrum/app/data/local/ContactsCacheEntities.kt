package com.telefam.developersforrum.app.data.local

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Keep
@Entity(
    tableName = "cached_contacts",
    indices = [
        Index(value = ["cachedOrderIndex"]),
        Index(value = ["countryIso"]),
        Index(value = ["username"])
    ]
)
data class CachedContactEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val customNickname: String? = null,
    val username: String,
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val mutualCount: Int = 0,
    val suggestionScore: Int = 0,
    val cachedOrderIndex: Int = 0,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Keep
@Entity(tableName = "contacts_sync_meta")
data class ContactsSyncMetaEntity(
    @PrimaryKey val metaKey: String = "DEFAULT",
    val lastSyncedEpochMs: Long = 0L,
    val serverEpochMs: Long = 0L
)

object FollowSyncStatus {
    const val QUEUED = "QUEUED"
    const val SYNCING = "SYNCING"
    const val RATE_LIMITED = "RATE_LIMITED"
}

@Keep
@Entity(
    tableName = "pending_follow_actions",
    indices = [Index(value = ["targetUserId"]), Index(value = ["createdAtEpochMs"])]
)
data class PendingFollowEntity(
    @PrimaryKey val id: String,
    val targetUserId: String,
    val desiredFollow: Boolean,
    val previousIFollow: Boolean,
    val previousIsFriend: Boolean,
    val idempotencyKey: String,
    val status: String = FollowSyncStatus.QUEUED,
    val attemptCount: Int = 0,
    val lastErrorMessage: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
