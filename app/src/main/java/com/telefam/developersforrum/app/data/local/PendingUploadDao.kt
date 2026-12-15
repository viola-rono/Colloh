package com.telefam.developersforrum.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingUploadDao {
    @Query("SELECT * FROM pending_uploads ORDER BY createdAtEpochMs ASC")
    fun observeAll(): Flow<List<PendingUploadEntity>>

    @Query("SELECT * FROM pending_uploads WHERE status IN ('QUEUED', 'UPLOADING', 'FAILED') ORDER BY createdAtEpochMs ASC")
    fun observeActive(): Flow<List<PendingUploadEntity>>

    @Query("SELECT * FROM pending_uploads WHERE status IN ('QUEUED', 'FAILED') ORDER BY createdAtEpochMs ASC")
    suspend fun getRetryableQueue(): List<PendingUploadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingUploadEntity)

    @Query("UPDATE pending_uploads SET status = :status, progressPercent = :progress, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateProgress(id: String, status: String, progress: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE pending_uploads SET status = 'FAILED', attemptCount = attemptCount + 1, lastErrorMessage = :errorMessage, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun markFailed(id: String, errorMessage: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE pending_uploads SET status = 'QUEUED', attemptCount = attemptCount + 1, lastErrorMessage = :errorMessage, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun markRequeued(id: String, errorMessage: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM pending_uploads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM pending_uploads")
    suspend fun clearAll()
}
