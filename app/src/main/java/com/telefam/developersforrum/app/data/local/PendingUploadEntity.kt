package com.telefam.developersforrum.app.data.local

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey

object UploadOperationType {
    const val PROFILE_UPDATE = "PROFILE_UPDATE"
    const val AVATAR_UPLOAD = "AVATAR_UPLOAD"
    const val BACKGROUND_UPLOAD = "BACKGROUND_UPLOAD"
    const val BACKGROUND_DELETE = "BACKGROUND_DELETE"
}

object UploadSyncStatus {
    const val QUEUED = "QUEUED"
    const val UPLOADING = "UPLOADING"
    const val FAILED = "FAILED"
    const val SYNCED = "SYNCED"
}

@Keep
@Entity(tableName = "pending_uploads")
data class PendingUploadEntity(
    @PrimaryKey val id: String,
    val operationType: String,
    val slotIndex: Int = 0,
    val localFilePath: String? = null,
    val encryptedPayload: String = "",
    val status: String = UploadSyncStatus.QUEUED,
    val progressPercent: Int = 0,
    val attemptCount: Int = 0,
    val lastErrorMessage: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
