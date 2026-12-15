package com.telefam.developersforrum.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PublicProfileDao {
    @Query("SELECT * FROM cached_public_profiles WHERE userId = :userId LIMIT 1")
    fun observePublicProfile(userId: String): Flow<CachedPublicProfileEntity?>

    @Query("SELECT * FROM cached_public_profiles WHERE userId = :userId LIMIT 1")
    suspend fun getPublicProfileSnapshot(userId: String): CachedPublicProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPublicProfile(entity: CachedPublicProfileEntity)

    @Query(
        "UPDATE cached_public_profiles SET customNickname = :customNickname, updatedAtEpochMs = :updatedAt WHERE userId = :userId"
    )
    suspend fun updateProfileNickname(
        userId: String,
        customNickname: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE cached_public_profiles SET iFollow = :iFollow, followsMe = :followsMe, isFriend = :isFriend, followersCount = :followersCount, updatedAtEpochMs = :updatedAt WHERE userId = :userId"
    )
    suspend fun updateProfileFollowState(
        userId: String,
        iFollow: Boolean,
        followsMe: Boolean,
        isFriend: Boolean,
        followersCount: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE cached_public_profiles SET iFollow = :iFollow, followsMe = :followsMe, isFriend = :isFriend, updatedAtEpochMs = :updatedAt WHERE userId = :userId"
    )
    suspend fun updateProfileRelationshipOnly(
        userId: String,
        iFollow: Boolean,
        followsMe: Boolean,
        isFriend: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE cached_public_profiles SET isBlockedByViewer = :blockedByViewer, hasBlockedViewer = :hasBlockedViewer, isAvailable = :isAvailable, iFollow = 0, followsMe = 0, isFriend = 0, updatedAtEpochMs = :updatedAt WHERE userId = :userId"
    )
    suspend fun updateProfileBlockState(
        userId: String,
        blockedByViewer: Boolean,
        hasBlockedViewer: Boolean,
        isAvailable: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM cached_connections WHERE targetUserId = :targetUserId AND kind = :kind ORDER BY orderIndex ASC")
    fun observeConnections(targetUserId: String, kind: String): Flow<List<CachedConnectionEntity>>

    @Query("SELECT * FROM cached_connections WHERE targetUserId = :targetUserId AND kind = :kind ORDER BY orderIndex ASC")
    suspend fun getConnectionsSnapshot(targetUserId: String, kind: String): List<CachedConnectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConnections(items: List<CachedConnectionEntity>)

    @Query("DELETE FROM cached_connections WHERE targetUserId = :targetUserId AND kind = :kind")
    suspend fun clearConnections(targetUserId: String, kind: String)

    @Transaction
    suspend fun replaceConnections(targetUserId: String, kind: String, items: List<CachedConnectionEntity>) {
        clearConnections(targetUserId, kind)
        if (items.isNotEmpty()) {
            upsertConnections(items)
        }
    }

    @Query("UPDATE cached_connections SET customNickname = :customNickname WHERE peerUserId = :peerUserId")
    suspend fun updateConnectionNickname(peerUserId: String, customNickname: String?)

    @Query("UPDATE cached_connections SET iFollow = :iFollow, followsMe = :followsMe, isFriend = :isFriend WHERE peerUserId = :peerUserId")
    suspend fun updateConnectionFollowState(peerUserId: String, iFollow: Boolean, followsMe: Boolean, isFriend: Boolean)

    @Query("DELETE FROM cached_connections WHERE peerUserId = :userId OR targetUserId = :userId")
    suspend fun purgeConnectionsForUser(userId: String)

    @Query("SELECT * FROM pending_profile_actions WHERE status IN ('QUEUED', 'SYNCING') ORDER BY createdAtEpochMs ASC")
    suspend fun getRetryableActions(): List<PendingProfileActionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingAction(action: PendingProfileActionEntity)

    @Query("UPDATE pending_profile_actions SET status = :status, attemptCount = attemptCount + 1, lastErrorMessage = :errorMessage, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updatePendingActionStatus(
        id: String,
        status: String,
        errorMessage: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM pending_profile_actions WHERE id = :id")
    suspend fun deletePendingActionById(id: String)

    @Query("DELETE FROM pending_profile_actions WHERE targetUserId = :targetUserId AND actionType IN (:actionTypes)")
    suspend fun deletePendingByTargetAndTypes(targetUserId: String, actionTypes: List<String>)

    @Query("DELETE FROM cached_public_profiles")
    suspend fun clearAllProfiles()

    @Query("DELETE FROM cached_connections")
    suspend fun clearAllConnections()

    @Query("DELETE FROM pending_profile_actions")
    suspend fun clearAllPendingActions()

    @Transaction
    suspend fun clearAllPublicProfileCache() {
        clearAllProfiles()
        clearAllConnections()
        clearAllPendingActions()
    }
}
