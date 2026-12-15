package com.telefam.developersforrum.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ContactsDao {
    @Query("SELECT * FROM cached_contacts ORDER BY cachedOrderIndex ASC")
    fun observeAllContacts(): Flow<List<CachedContactEntity>>

    @Query("SELECT * FROM cached_contacts ORDER BY cachedOrderIndex ASC")
    suspend fun getAllContactsSnapshot(): List<CachedContactEntity>

    @Query("SELECT * FROM cached_contacts WHERE id = :userId LIMIT 1")
    suspend fun getContactById(userId: String): CachedContactEntity?

    @Query("SELECT COUNT(*) FROM cached_contacts")
    suspend fun countContacts(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContacts(items: List<CachedContactEntity>)

    @Query("DELETE FROM cached_contacts")
    suspend fun clearContacts()

    @Query("SELECT * FROM contacts_sync_meta WHERE metaKey = :metaKey LIMIT 1")
    suspend fun getMeta(metaKey: String = "DEFAULT"): ContactsSyncMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: ContactsSyncMetaEntity)

    @Transaction
    suspend fun replaceDefaultDirectory(items: List<CachedContactEntity>, meta: ContactsSyncMetaEntity) {
        clearContacts()
        if (items.isNotEmpty()) {
            upsertContacts(items)
        }
        upsertMeta(meta)
    }

    @Query(
        "UPDATE cached_contacts SET iFollow = :iFollow, followsMe = :followsMe, isFriend = :isFriend, updatedAtEpochMs = :updatedAt WHERE id = :userId"
    )
    suspend fun updateFollowState(
        userId: String,
        iFollow: Boolean,
        followsMe: Boolean,
        isFriend: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE cached_contacts SET customNickname = :customNickname, updatedAtEpochMs = :updatedAt WHERE id = :userId")
    suspend fun updateContactNickname(
        userId: String,
        customNickname: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM cached_contacts WHERE id = :userId")
    suspend fun deleteContactById(userId: String)

    @Query("SELECT * FROM pending_follow_actions WHERE status IN ('QUEUED', 'SYNCING') ORDER BY createdAtEpochMs ASC")
    suspend fun getRetryableFollowActions(): List<PendingFollowEntity>

    @Query("SELECT COUNT(*) FROM pending_follow_actions WHERE status IN ('QUEUED', 'SYNCING')")
    fun observePendingFollowCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingFollow(action: PendingFollowEntity)

    @Query("UPDATE pending_follow_actions SET status = :status, attemptCount = attemptCount + 1, lastErrorMessage = :errorMessage, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updatePendingFollowStatus(
        id: String,
        status: String,
        errorMessage: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM pending_follow_actions WHERE id = :id")
    suspend fun deletePendingFollowById(id: String)

    @Query("DELETE FROM pending_follow_actions WHERE targetUserId = :targetUserId")
    suspend fun deletePendingFollowByTarget(targetUserId: String)

    @Query("DELETE FROM pending_follow_actions")
    suspend fun clearPendingFollows()

    @Query("DELETE FROM contacts_sync_meta")
    suspend fun clearMeta()

    @Transaction
    suspend fun clearAllContactsData() {
        clearContacts()
        clearPendingFollows()
        clearMeta()
    }
}
