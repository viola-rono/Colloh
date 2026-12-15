package com.telefam.developersforrum.app.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.telefam.developersforrum.app.data.local.TelefamDatabase
import com.telefam.developersforrum.app.data.local.UploadOperationType
import com.telefam.developersforrum.app.data.local.UploadSyncStatus
import com.telefam.developersforrum.app.security.DeviceIntegrityChecker
import com.telefam.developersforrum.app.security.DeviceKeystoreManager
import com.telefam.developersforrum.app.security.TinkEncryptedVault
import com.squareup.moshi.Moshi
import java.io.File
import java.util.concurrent.TimeUnit

class ProfileSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val vault = TinkEncryptedVault(applicationContext)
        val current = vault.readSession() ?: return Result.success()
        if (current.refreshToken.isBlank()) return Result.success()

        val dao = TelefamDatabase.getInstance(applicationContext).pendingUploadDao()
        val apiClient = TelefamApiClient(
            context = applicationContext,
            keystoreManager = DeviceKeystoreManager(),
            vault = vault
        )
        val integrity = DeviceIntegrityChecker(applicationContext).evaluate()
        val moshi = Moshi.Builder().build()

        // First verify backend reachability before draining Room queue
        if (apiClient.verifyReachability() == ReachabilityStatus.NO_INTERNET) {
            return Result.retry()
        }

        val queue = dao.getRetryableQueue()
        for (item in queue) {
            dao.updateProgress(item.id, UploadSyncStatus.UPLOADING, 10)
            val outcome: TelefamOutcome<*> = when (item.operationType) {
                UploadOperationType.PROFILE_UPDATE -> {
                    val json = vault.decryptPayloadString(item.encryptedPayload)
                    val payload = json?.let { runCatching { moshi.adapter(UpdateProfilePayload::class.java).fromJson(it) }.getOrNull() }
                    if (payload == null) {
                        dao.markFailed(item.id, "Error has occurred, try again")
                        continue
                    }
                    dao.updateProgress(item.id, UploadSyncStatus.UPLOADING, 45)
                    apiClient.updateProfile(payload, integrity)
                }
                UploadOperationType.AVATAR_UPLOAD, UploadOperationType.BACKGROUND_UPLOAD -> {
                    val file = item.localFilePath?.let { File(it) }?.takeIf { it.exists() }
                    if (file == null) {
                        dao.markFailed(item.id, "Error has occurred, try again")
                        continue
                    }
                    val kind = if (item.operationType == UploadOperationType.AVATAR_UPLOAD) "AVATAR" else "BACKGROUND"
                    apiClient.uploadSanitizedMedia(kind, item.slotIndex, file, integrity) { pct ->
                        // Best-effort sync callback inside worker
                    }
                }
                UploadOperationType.BACKGROUND_DELETE -> {
                    dao.updateProgress(item.id, UploadSyncStatus.UPLOADING, 50)
                    apiClient.deleteBackgroundSlot(item.slotIndex)
                }
                else -> TelefamOutcome.MaskedError
            }

            when (outcome) {
                is TelefamOutcome.Success -> {
                    dao.updateProgress(item.id, UploadSyncStatus.SYNCED, 100)
                    dao.deleteById(item.id)
                }
                is TelefamOutcome.NoInternet -> {
                    dao.markRequeued(item.id, "No internet, try again")
                    return Result.retry()
                }
                is TelefamOutcome.RateLimited -> {
                    dao.markRequeued(item.id, "Error has occurred, try again")
                    return Result.retry()
                }
                is TelefamOutcome.StepUpPhoneRequired -> {
                    dao.markFailed(item.id, "Phone verification required")
                    val latest = vault.readSession()
                    if (latest != null) {
                        vault.saveSession(latest.copy(requiresPhoneStepUp = true))
                    }
                    return Result.failure()
                }
                is TelefamOutcome.MaskedError -> {
                    dao.markFailed(item.id, "Error has occurred, try again")
                }
            }
        }

        // Flush any offline-queued follow/unfollow actions; server enforces per-account rate limits
        val contactsDao = TelefamDatabase.getInstance(applicationContext).contactsDao()
        val followQueue = contactsDao.getRetryableFollowActions()
        for (followAction in followQueue) {
            when (
                val res = apiClient.mutateFollowWithAutoRefresh(
                    FollowMutationPayload(
                        targetUserId = followAction.targetUserId,
                        follow = followAction.desiredFollow,
                        idempotencyKey = followAction.idempotencyKey
                    )
                )
            ) {
                is TelefamOutcome.Success -> {
                    contactsDao.updateFollowState(
                        userId = res.data.targetUserId,
                        iFollow = res.data.iFollow,
                        followsMe = res.data.followsMe,
                        isFriend = res.data.isFriend
                    )
                    contactsDao.deletePendingFollowById(followAction.id)
                }
                is TelefamOutcome.NoInternet -> {
                    return Result.retry()
                }
                is TelefamOutcome.RateLimited, is TelefamOutcome.StepUpPhoneRequired, is TelefamOutcome.MaskedError -> {
                    val existing = contactsDao.getContactById(followAction.targetUserId)
                    contactsDao.updateFollowState(
                        userId = followAction.targetUserId,
                        iFollow = followAction.previousIFollow,
                        followsMe = existing?.followsMe ?: false,
                        isFriend = followAction.previousIsFriend
                    )
                    contactsDao.deletePendingFollowById(followAction.id)
                }
            }
        }

        // Flush any offline-queued nickname or block actions
        val publicProfileDao = TelefamDatabase.getInstance(applicationContext).publicProfileDao()
        val profileQueue = publicProfileDao.getRetryableActions()
        for (profileAction in profileQueue) {
            val res: TelefamOutcome<*> = when (profileAction.actionType) {
                com.telefam.developersforrum.app.data.local.ProfileActionType.SET_NICKNAME -> {
                    val nick = vault.decryptPayloadString(profileAction.encryptedPayload).orEmpty()
                    apiClient.setNicknameWithAutoRefresh(profileAction.targetUserId, nick)
                }
                com.telefam.developersforrum.app.data.local.ProfileActionType.CLEAR_NICKNAME -> {
                    apiClient.setNicknameWithAutoRefresh(profileAction.targetUserId, "")
                }
                com.telefam.developersforrum.app.data.local.ProfileActionType.BLOCK_USER -> {
                    apiClient.setBlockWithAutoRefresh(profileAction.targetUserId, block = true)
                }
                com.telefam.developersforrum.app.data.local.ProfileActionType.UNBLOCK_USER -> {
                    apiClient.setBlockWithAutoRefresh(profileAction.targetUserId, block = false)
                }
                else -> TelefamOutcome.MaskedError
            }
            when (res) {
                is TelefamOutcome.Success -> publicProfileDao.deletePendingActionById(profileAction.id)
                is TelefamOutcome.NoInternet -> return Result.retry()
                else -> publicProfileDao.deletePendingActionById(profileAction.id)
            }
        }

        // Finally pull authoritative profile snapshot
        return when (val outcome = apiClient.fetchProfileWithAutoRefresh()) {
            is TelefamOutcome.Success -> {
                val latest = vault.readSession() ?: current
                vault.saveSession(
                    latest.copy(
                        displayName = outcome.data.displayName,
                        username = outcome.data.username,
                        bio = outcome.data.bio,
                        dateOfBirth = outcome.data.dateOfBirth,
                        gender = outcome.data.gender,
                        countryIso = outcome.data.countryIso ?: latest.countryIso,
                        phoneMasked = outcome.data.phoneMasked,
                        authProvider = outcome.data.authProvider,
                        phoneVerified = outcome.data.phoneVerified,
                        avatarUrl = apiClient.resolveMediaAbsoluteUrl(outcome.data.avatarUrl) ?: latest.avatarUrl,
                        backgroundPhotos = outcome.data.backgroundPhotos.mapNotNull { apiClient.resolveMediaAbsoluteUrl(it) },
                        requiresPhoneStepUp = outcome.data.requiresPhoneStepUp,
                        isVerified = outcome.data.isVerified,
                        riskStatus = outcome.data.riskStatus,
                        syncVersion = outcome.data.syncVersion,
                        lastSyncedEpochMs = System.currentTimeMillis(),
                        followersCount = outcome.data.followersCount,
                        followingCount = outcome.data.followingCount,
                        subscribersCount = outcome.data.subscribersCount
                    )
                )
                Result.success()
            }
            is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        private const val UNIQUE_SYNC_WORK = "telefam_profile_background_sync"

        fun scheduleWhenConnected(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<ProfileSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_SYNC_WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
