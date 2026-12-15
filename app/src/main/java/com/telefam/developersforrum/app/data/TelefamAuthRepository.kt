package com.telefam.developersforrum.app.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.local.CachedConnectionEntity
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.data.local.CachedPublicProfileEntity
import com.telefam.developersforrum.app.data.local.ContactsSyncMetaEntity
import com.telefam.developersforrum.app.data.local.FollowSyncStatus
import com.telefam.developersforrum.app.data.local.PendingFollowEntity
import com.telefam.developersforrum.app.data.local.PendingProfileActionEntity
import com.telefam.developersforrum.app.data.local.PendingUploadEntity
import com.telefam.developersforrum.app.data.local.ProfileActionType
import com.telefam.developersforrum.app.data.local.TelefamDatabase
import com.telefam.developersforrum.app.data.local.UploadOperationType
import com.telefam.developersforrum.app.data.local.UploadSyncStatus
import com.telefam.developersforrum.app.security.CropViewportParams
import com.telefam.developersforrum.app.security.DeviceIntegrityChecker
import com.telefam.developersforrum.app.security.DeviceIntegrityReport
import com.telefam.developersforrum.app.security.DeviceKeystoreManager
import com.telefam.developersforrum.app.security.MediaSanitizerClient
import com.telefam.developersforrum.app.security.SignalE2eeManager
import com.telefam.developersforrum.app.security.TinkEncryptedVault
import com.telefam.developersforrum.app.security.VaultSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

sealed class OtpDispatchOutcome {
    data class CodeSent(
        val verificationId: String,
        val normalizedE164: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken?
    ) : OtpDispatchOutcome()

    data class AutoVerified(val session: VaultSessionState) : OtpDispatchOutcome()
    data class RateLimited(val retryAfterSeconds: Long) : OtpDispatchOutcome()
    data object NoInternet : OtpDispatchOutcome()
    data object MaskedError : OtpDispatchOutcome()
}

sealed class GoogleSignInOutcome {
    data class Success(val session: VaultSessionState) : GoogleSignInOutcome()
    data object Cancelled : GoogleSignInOutcome()
    data object NoInternet : GoogleSignInOutcome()
    data object MaskedError : GoogleSignInOutcome()
}

data class ContactsSyncResult(
    val items: List<CachedContactEntity>,
    val nextOffset: Int,
    val hasMore: Boolean,
    val fromCache: Boolean
)

data class ConnectionsSyncResult(
    val kind: String,
    val targetUserId: String,
    val items: List<CachedConnectionEntity>,
    val totalCount: Long,
    val nextOffset: Int,
    val hasMore: Boolean,
    val fromCache: Boolean
)

class TelefamAuthRepository(private val context: Context) {
    private val appContext = context.applicationContext
    private val vault = TinkEncryptedVault(appContext)
    private val keystoreManager = DeviceKeystoreManager()
    private val integrityChecker = DeviceIntegrityChecker(appContext)
    private val apiClient = TelefamApiClient(appContext, keystoreManager, vault)
    private val credentialManager = CredentialManager.create(appContext)
    private val mediaSanitizer = MediaSanitizerClient(appContext)
    private val database = TelefamDatabase.getInstance(appContext)
    private val uploadDao = database.pendingUploadDao()
    private val contactsDao = database.contactsDao()
    private val publicProfileDao = database.publicProfileDao()
    private val reachabilityMonitor = ServerReachabilityMonitor(appContext)
    private val moshi = Moshi.Builder().build()
    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )
    private val queueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val followMutex = Mutex()
    private val profileActionMutex = Mutex()
    private var realtimeJob: Job? = null

    fun observePendingUploads(): Flow<List<PendingUploadEntity>> = uploadDao.observeActive()

    fun observeCachedContacts(): Flow<List<CachedContactEntity>> = contactsDao.observeAllContacts()

    fun observePendingFollowCount(): Flow<Int> = contactsDao.observePendingFollowCount()

    fun observePublicProfile(userId: String): Flow<CachedPublicProfileEntity?> =
        publicProfileDao.observePublicProfile(userId)

    fun observeConnections(targetUserId: String, kind: String): Flow<List<CachedConnectionEntity>> =
        publicProfileDao.observeConnections(targetUserId, kind)

    fun createChatRepository(): TelefamChatRepository = TelefamChatRepository(
        appContext = appContext,
        apiClient = apiClient,
        vault = vault,
        chatDao = database.chatDao(),
        signalE2eeManager = SignalE2eeManager(appContext, vault)
    )

    fun startConnectivityAutoSync(
        onProfileUpdated: (VaultSessionState) -> Unit,
        onContactsSynced: () -> Unit = {},
        onRealtimeEvent: (RealtimeEventReply) -> Unit = {}
    ) {
        reachabilityMonitor.start {
            queueScope.launch(Dispatchers.IO) {
                val updated = flushPendingUploads(onProgressCallback = {})
                if (updated != null) {
                    onProfileUpdated(updated)
                }
                val profileActionRes = flushPendingProfileActions()
                val followRes = flushPendingFollowActions()
                if (followRes is TelefamOutcome.Success ||
                    followRes is TelefamOutcome.RateLimited ||
                    profileActionRes is TelefamOutcome.Success
                ) {
                    onContactsSynced()
                }
            }
        }
        startRealtimeStream(onProfileUpdated, onRealtimeEvent)
    }

    fun stopConnectivityAutoSync() {
        reachabilityMonitor.stop()
        stopRealtimeStream()
    }

    fun startRealtimeStream(
        onOwnerSessionUpdated: (VaultSessionState) -> Unit,
        onRealtimeEvent: (RealtimeEventReply) -> Unit
    ) {
        if (realtimeJob?.isActive == true) return
        realtimeJob = queueScope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (true) {
                val session = vault.readSession()
                if (session == null || session.refreshToken.isBlank()) {
                    delay(3_000L)
                    continue
                }
                val startedAt = System.currentTimeMillis()
                runCatching {
                    apiClient.streamRealtimeEvents { event ->
                        val updatedOwner = applyRealtimeEvent(event)
                        if (updatedOwner != null) {
                            onOwnerSessionUpdated(updatedOwner)
                        }
                        onRealtimeEvent(event)
                    }
                }
                val livedMs = System.currentTimeMillis() - startedAt
                backoffMs = if (livedMs > 15_000L) 2_000L else (backoffMs * 2L).coerceAtMost(30_000L)
                delay(backoffMs)
            }
        }
    }

    fun stopRealtimeStream() {
        realtimeJob?.cancel()
        realtimeJob = null
    }

    fun readCachedSession(): VaultSessionState? = vault.readSession()

    suspend fun evaluateIntegrity(): DeviceIntegrityReport = integrityChecker.evaluate()

    suspend fun stageMediaForCrop(uri: Uri): Pair<File, Bitmap>? {
        val staged = mediaSanitizer.inspectAndStagePreview(uri) ?: return null
        val bmp = mediaSanitizer.decodePreviewBitmap(staged)
        if (bmp == null) {
            staged.delete()
            return null
        }
        return staged to bmp
    }

    /**
     * Offline-first Owner Profile edit:
     * 1. Sanitizes inputs locally and persists optimistic update to encrypted vault.
     * 2. Inserts Tink-encrypted payload into local Room pending_uploads FIRST.
     * 3. Checks real background server reachability & attempts immediate upload, or auto-retries when internet returns.
     */
    suspend fun enqueueProfileUpdate(
        displayName: String,
        username: String,
        bio: String,
        dateOfBirth: String?,
        gender: String?,
        countryIso: String?
    ): TelefamOutcome<VaultSessionState> {
        val cached = vault.readSession() ?: return TelefamOutcome.MaskedError
        val cleanName = NativeCoreEngine.sanitizeProfileText(displayName, 50, allowEmpty = false)
            ?: return TelefamOutcome.MaskedError
        val cleanUsername = NativeCoreEngine.sanitizeUsername(username)
            ?: return TelefamOutcome.MaskedError
        val cleanBio = NativeCoreEngine.sanitizeProfileText(bio, 160, allowEmpty = true)
            ?: return TelefamOutcome.MaskedError
        if (!dateOfBirth.isNullOrBlank() && !NativeCoreEngine.validateDobAge13Plus(dateOfBirth)) {
            return TelefamOutcome.MaskedError
        }

        // Google suspicious-action local check before even sending
        val integrity = integrityChecker.evaluate()
        if (cached.authProvider.equals("GOOGLE", ignoreCase = true) &&
            !cached.phoneVerified &&
            (integrity.suspectedTamper || integrity.riskLevel != "TRUSTED" || cached.requiresPhoneStepUp)
        ) {
            val flagged = cached.copy(requiresPhoneStepUp = true)
            vault.saveSession(flagged)
            return TelefamOutcome.StepUpPhoneRequired
        }

        val optimistic = cached.copy(
            displayName = cleanName,
            username = cleanUsername,
            bio = cleanBio,
            dateOfBirth = dateOfBirth ?: cached.dateOfBirth,
            gender = gender ?: cached.gender,
            countryIso = countryIso ?: cached.countryIso,
            lastSyncedEpochMs = System.currentTimeMillis()
        )
        vault.saveSession(optimistic)

        val payload = UpdateProfilePayload(
            displayName = cleanName,
            username = cleanUsername,
            bio = cleanBio,
            dateOfBirth = dateOfBirth,
            gender = gender,
            countryIso = countryIso
        )
        val encryptedJson = vault.encryptPayloadString(moshi.adapter(UpdateProfilePayload::class.java).toJson(payload))
        val uploadId = UUID.randomUUID().toString()
        uploadDao.upsert(
            PendingUploadEntity(
                id = uploadId,
                operationType = UploadOperationType.PROFILE_UPDATE,
                encryptedPayload = encryptedJson,
                status = UploadSyncStatus.QUEUED,
                progressPercent = 15
            )
        )

        return flushSingleOrQueue(uploadId, optimistic)
    }

    /**
     * Offline-first cropped image upload:
     * 1. Crops, strips EXIF/metadata, re-encodes compressed JPEG, and assigns random UUID file name.
     * 2. Updates local preview immediately and writes job into Room pending_uploads FIRST.
     * 3. Streams upload with real progress updates (10..100%) or schedules WorkManager retry on loss.
     */
    suspend fun enqueueCroppedMediaUpload(
        stagedFile: File,
        isAvatar: Boolean,
        slotIndex: Int,
        crop: CropViewportParams
    ): TelefamOutcome<VaultSessionState> {
        val cached = vault.readSession() ?: run {
            stagedFile.delete()
            return TelefamOutcome.MaskedError
        }
        val integrity = integrityChecker.evaluate()
        if (cached.authProvider.equals("GOOGLE", ignoreCase = true) &&
            !cached.phoneVerified &&
            (integrity.suspectedTamper || integrity.riskLevel != "TRUSTED" || cached.requiresPhoneStepUp)
        ) {
            stagedFile.delete()
            vault.saveSession(cached.copy(requiresPhoneStepUp = true))
            return TelefamOutcome.StepUpPhoneRequired
        }

        val sanitized = mediaSanitizer.cropReencodeAndCompress(stagedFile, isAvatar, crop)
            ?: return TelefamOutcome.MaskedError

        val safeSlot = slotIndex.coerceIn(0, 4)
        val updatedLocalBgs = cached.localBackgroundPaths.toMutableList()
        val updatedSession = if (isAvatar) {
            cached.copy(localAvatarPath = sanitized.sanitizedFile.absolutePath)
        } else {
            if (safeSlot < updatedLocalBgs.size) {
                updatedLocalBgs[safeSlot] = sanitized.sanitizedFile.absolutePath
            } else if (updatedLocalBgs.size < 5) {
                updatedLocalBgs.add(sanitized.sanitizedFile.absolutePath)
            } else {
                updatedLocalBgs[4] = sanitized.sanitizedFile.absolutePath
            }
            cached.copy(localBackgroundPaths = updatedLocalBgs.take(5))
        }
        vault.saveSession(updatedSession)

        val uploadId = UUID.randomUUID().toString()
        uploadDao.upsert(
            PendingUploadEntity(
                id = uploadId,
                operationType = if (isAvatar) UploadOperationType.AVATAR_UPLOAD else UploadOperationType.BACKGROUND_UPLOAD,
                slotIndex = safeSlot,
                localFilePath = sanitized.sanitizedFile.absolutePath,
                status = UploadSyncStatus.QUEUED,
                progressPercent = 10
            )
        )

        return flushSingleOrQueue(uploadId, updatedSession)
    }

    suspend fun enqueueRemoveBackgroundPhoto(slotIndex: Int): TelefamOutcome<VaultSessionState> {
        val cached = vault.readSession() ?: return TelefamOutcome.MaskedError
        val localList = cached.localBackgroundPaths.toMutableList()
        if (slotIndex in localList.indices) localList.removeAt(slotIndex)
        val remoteList = cached.backgroundPhotos.toMutableList()
        if (slotIndex in remoteList.indices) remoteList.removeAt(slotIndex)
        val updated = cached.copy(localBackgroundPaths = localList, backgroundPhotos = remoteList)
        vault.saveSession(updated)

        val uploadId = UUID.randomUUID().toString()
        uploadDao.upsert(
            PendingUploadEntity(
                id = uploadId,
                operationType = UploadOperationType.BACKGROUND_DELETE,
                slotIndex = slotIndex,
                status = UploadSyncStatus.QUEUED,
                progressPercent = 15
            )
        )
        return flushSingleOrQueue(uploadId, updated)
    }

    suspend fun retryPendingUploads(): VaultSessionState? = flushPendingUploads {}

    suspend fun dismissFailedUpload(id: String) {
        uploadDao.deleteById(id)
    }

    private suspend fun flushSingleOrQueue(
        targetId: String,
        fallbackSession: VaultSessionState
    ): TelefamOutcome<VaultSessionState> {
        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            uploadDao.markRequeued(targetId, appContext.getString(R.string.error_no_internet))
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }
        val latest = flushPendingUploads {}
        val finalSession = latest ?: vault.readSession() ?: fallbackSession
        val remaining = uploadDao.getRetryableQueue().firstOrNull { it.id == targetId }
        return when {
            remaining == null -> TelefamOutcome.Success(finalSession)
            finalSession.requiresPhoneStepUp -> TelefamOutcome.StepUpPhoneRequired
            remaining.lastErrorMessage == appContext.getString(R.string.error_no_internet) -> TelefamOutcome.NoInternet
            else -> TelefamOutcome.MaskedError
        }
    }

    suspend fun flushPendingUploads(onProgressCallback: (Int) -> Unit): VaultSessionState? = queueMutex.withLock {
        val current = vault.readSession() ?: return@withLock null
        if (current.refreshToken.isBlank()) return@withLock current
        val integrity = integrityChecker.evaluate()
        val queue = uploadDao.getRetryableQueue()
        if (queue.isEmpty()) return@withLock current

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return@withLock current
        }

        var workingSession = current
        for (item in queue) {
            uploadDao.updateProgress(item.id, UploadSyncStatus.UPLOADING, 12)
            val outcome: TelefamOutcome<*> = when (item.operationType) {
                UploadOperationType.PROFILE_UPDATE -> {
                    val json = vault.decryptPayloadString(item.encryptedPayload)
                    val payload = json?.let { runCatching { moshi.adapter(UpdateProfilePayload::class.java).fromJson(it) }.getOrNull() }
                    if (payload == null) {
                        uploadDao.markFailed(item.id, appContext.getString(R.string.error_generic))
                        continue
                    }
                    uploadDao.updateProgress(item.id, UploadSyncStatus.UPLOADING, 55)
                    apiClient.updateProfile(payload, integrity)
                }
                UploadOperationType.AVATAR_UPLOAD, UploadOperationType.BACKGROUND_UPLOAD -> {
                    val file = item.localFilePath?.let { File(it) }?.takeIf { it.exists() }
                    if (file == null) {
                        uploadDao.markFailed(item.id, appContext.getString(R.string.error_generic))
                        continue
                    }
                    val kind = if (item.operationType == UploadOperationType.AVATAR_UPLOAD) "AVATAR" else "BACKGROUND"
                    apiClient.uploadSanitizedMedia(kind, item.slotIndex, file, integrity) { pct ->
                        onProgressCallback(pct)
                        queueScope.launch(Dispatchers.IO) {
                            uploadDao.updateProgress(item.id, UploadSyncStatus.UPLOADING, pct)
                        }
                    }
                }
                UploadOperationType.BACKGROUND_DELETE -> {
                    uploadDao.updateProgress(item.id, UploadSyncStatus.UPLOADING, 50)
                    apiClient.deleteBackgroundSlot(item.slotIndex)
                }
                else -> TelefamOutcome.MaskedError
            }

            when (outcome) {
                is TelefamOutcome.Success -> {
                    when (val data = outcome.data) {
                        is UserProfileReply -> workingSession = mergeProfileReply(workingSession, data)
                        is MediaUploadReply -> {
                            workingSession = workingSession.copy(
                                avatarUrl = apiClient.resolveMediaAbsoluteUrl(data.avatarUrl) ?: workingSession.avatarUrl,
                                backgroundPhotos = data.backgroundPhotos.mapNotNull { apiClient.resolveMediaAbsoluteUrl(it) },
                                syncVersion = data.syncVersion,
                                lastSyncedEpochMs = System.currentTimeMillis()
                            )
                        }
                    }
                    vault.saveSession(workingSession)
                    uploadDao.updateProgress(item.id, UploadSyncStatus.SYNCED, 100)
                    uploadDao.deleteById(item.id)
                }
                is TelefamOutcome.NoInternet -> {
                    uploadDao.markRequeued(item.id, appContext.getString(R.string.error_no_internet))
                    ProfileSyncWorker.scheduleWhenConnected(appContext)
                    return@withLock workingSession
                }
                is TelefamOutcome.RateLimited -> {
                    uploadDao.markRequeued(item.id, appContext.getString(R.string.error_generic))
                    ProfileSyncWorker.scheduleWhenConnected(appContext)
                    return@withLock workingSession
                }
                is TelefamOutcome.StepUpPhoneRequired -> {
                    uploadDao.markFailed(item.id, appContext.getString(R.string.stepup_phone_required_banner))
                    workingSession = workingSession.copy(requiresPhoneStepUp = true)
                    vault.saveSession(workingSession)
                    return@withLock workingSession
                }
                is TelefamOutcome.MaskedError -> {
                    uploadDao.markFailed(item.id, appContext.getString(R.string.error_generic))
                }
            }
        }
        workingSession
    }

    suspend fun syncProfileOrScheduleBackground(): TelefamOutcome<VaultSessionState> {
        val cached = vault.readSession() ?: return TelefamOutcome.MaskedError
        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }
        flushPendingUploads {}
        return when (val outcome = apiClient.fetchProfileWithAutoRefresh()) {
            is TelefamOutcome.Success -> {
                val updated = mergeProfileReply(vault.readSession() ?: cached, outcome.data)
                vault.saveSession(updated)
                TelefamOutcome.Success(updated)
            }
            is TelefamOutcome.NoInternet -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(outcome.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> {
                val flagged = cached.copy(requiresPhoneStepUp = true)
                vault.saveSession(flagged)
                TelefamOutcome.StepUpPhoneRequired
            }
            is TelefamOutcome.MaskedError -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.MaskedError
            }
        }
    }

    private fun mergeProfileReply(base: VaultSessionState, reply: UserProfileReply): VaultSessionState {
        return base.copy(
            displayName = reply.displayName,
            username = reply.username.ifBlank { base.username },
            bio = reply.bio,
            dateOfBirth = reply.dateOfBirth ?: base.dateOfBirth,
            gender = reply.gender ?: base.gender,
            countryIso = reply.countryIso ?: base.countryIso,
            phoneMasked = reply.phoneMasked ?: base.phoneMasked,
            authProvider = reply.authProvider,
            phoneVerified = reply.phoneVerified,
            avatarUrl = apiClient.resolveMediaAbsoluteUrl(reply.avatarUrl) ?: base.avatarUrl,
            backgroundPhotos = reply.backgroundPhotos.mapNotNull { apiClient.resolveMediaAbsoluteUrl(it) },
            requiresPhoneStepUp = reply.requiresPhoneStepUp,
            isVerified = reply.isVerified,
            riskStatus = reply.riskStatus,
            syncVersion = reply.syncVersion,
            lastSyncedEpochMs = System.currentTimeMillis(),
            followersCount = reply.followersCount,
            followingCount = reply.followingCount,
            subscribersCount = reply.subscribersCount
        )
    }

    suspend fun attemptSilentGoogleSignIn(activityContext: Context): GoogleSignInOutcome {
        val cached = vault.readSession()
        if (cached != null && cached.refreshToken.isNotBlank()) {
            return GoogleSignInOutcome.Success(cached)
        }
        val activity = activityContext.findActivity() ?: return GoogleSignInOutcome.Cancelled
        val clientId = runCatching { activityContext.getString(R.string.default_web_client_id) }.getOrNull()
            ?: return GoogleSignInOutcome.Cancelled
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
        return try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val rawToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                exchangeGoogleIdTokenWithServer(rawToken)
            } else {
                GoogleSignInOutcome.Cancelled
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            GoogleSignInOutcome.Cancelled
        }
    }

    suspend fun signInWithGoogleInteractive(activityContext: Context): GoogleSignInOutcome {
        val activity = activityContext.findActivity() ?: return GoogleSignInOutcome.MaskedError
        val clientId = runCatching { activityContext.getString(R.string.default_web_client_id) }.getOrNull()
            ?: return GoogleSignInOutcome.MaskedError

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
        return try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val rawGoogleIdToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                exchangeGoogleIdTokenWithServer(rawGoogleIdToken)
            } else {
                GoogleSignInOutcome.MaskedError
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInOutcome.Cancelled
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            when (apiClient.verifyReachability()) {
                ReachabilityStatus.NO_INTERNET -> GoogleSignInOutcome.NoInternet
                else -> GoogleSignInOutcome.MaskedError
            }
        }
    }

    private suspend fun exchangeGoogleIdTokenWithServer(googleIdToken: String): GoogleSignInOutcome {
        val integrity = integrityChecker.evaluate()
        if (integrity.suspectedTamper) return GoogleSignInOutcome.MaskedError
        val deviceCountryIso = NativeCoreEngine.suggestInitialCountry(appContext).isoCode

        return try {
            // Firebase ID-token exchange is preferred when Firebase is configured. If the
            // Android package has only the Google OAuth client configured, send the original
            // Google ID token so the backend can verify it against TELEFAM_GOOGLE_WEB_CLIENT_ID.
            val firebaseToken = runCatching {
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(googleIdToken, null)).await()
                Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull() ?: googleIdToken

            when (val reply = apiClient.signInWithGoogleToken(firebaseToken, deviceCountryIso, integrity)) {
                is TelefamOutcome.Success -> {
                    apiClient.persistSessionReply(reply.data)
                    val saved = vault.readSession()!!
                    val normalized = saved.copy(
                        displayName = if (saved.displayName.startsWith("Google ", ignoreCase = true)) saved.displayName
                        else NativeCoreEngine.generateDefaultDisplayName(isGoogle = true, rawGoogleName = saved.displayName),
                        countryIso = saved.countryIso ?: deviceCountryIso,
                        authProvider = "GOOGLE"
                    )
                    vault.saveSession(normalized)
                    GoogleSignInOutcome.Success(normalized)
                }
                is TelefamOutcome.NoInternet -> GoogleSignInOutcome.NoInternet
                else -> GoogleSignInOutcome.MaskedError
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (TelefamErrorMapper.classifyNetworkExceptionVerified(appContext, e)) {
                TelefamOutcome.NoInternet -> GoogleSignInOutcome.NoInternet
                else -> GoogleSignInOutcome.MaskedError
            }
        }
    }

    suspend fun requestPhoneOtp(
        activityContext: Context,
        e164Phone: String,
        suggestedCountryIso: String?,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null
    ): OtpDispatchOutcome {
        val activity = activityContext.findActivity() ?: return OtpDispatchOutcome.MaskedError
        val integrity = integrityChecker.evaluate()
        if (integrity.suspectedTamper) return OtpDispatchOutcome.MaskedError

        val challenge = apiClient.requestOtpChallenge(e164Phone, suggestedCountryIso, integrity)
        val normalized = when (challenge) {
            is TelefamOutcome.Success -> challenge.data.normalizedPhoneE164
            is TelefamOutcome.RateLimited -> return OtpDispatchOutcome.RateLimited(challenge.retryAfterSeconds)
            is TelefamOutcome.NoInternet -> return OtpDispatchOutcome.NoInternet
            else -> return OtpDispatchOutcome.MaskedError
        }

        return suspendCancellableCoroutine { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) = Unit

                override fun onVerificationFailed(e: FirebaseException) {
                    if (!cont.isActive) return
                    queueScope.launch(Dispatchers.IO) {
                        val reachability = apiClient.verifyReachability()
                        if (cont.isActive) {
                            cont.resume(
                                if (reachability == ReachabilityStatus.NO_INTERNET) OtpDispatchOutcome.NoInternet
                                else OtpDispatchOutcome.MaskedError
                            )
                        }
                    }
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    if (cont.isActive) {
                        cont.resume(OtpDispatchOutcome.CodeSent(verificationId, normalized, token))
                    }
                }
            }

            val optionsBuilder = PhoneAuthOptions.newBuilder(Firebase.auth)
                .setPhoneNumber(normalized)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(callbacks)
            if (resendToken != null) {
                optionsBuilder.setForceResendingToken(resendToken)
            }
            PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
        }
    }

    suspend fun verifyOtpCode(
        verificationId: String,
        code: String,
        countryIso: String?
    ): TelefamOutcome<VaultSessionState> {
        val integrity = integrityChecker.evaluate()
        if (integrity.suspectedTamper) return TelefamOutcome.MaskedError

        return try {
            val credential = PhoneAuthProvider.getCredential(verificationId, code)
            Firebase.auth.signInWithCredential(credential).await()
            val firebaseToken = Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
                ?: return TelefamOutcome.MaskedError

            when (val reply = apiClient.verifyOtpSession(firebaseToken, countryIso, integrity)) {
                is TelefamOutcome.Success -> {
                    apiClient.persistSessionReply(reply.data)
                    TelefamOutcome.Success(vault.readSession()!!)
                }
                is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(reply.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TelefamErrorMapper.classifyNetworkExceptionVerified(appContext, e)
        }
    }

    suspend fun linkVerifiedPhoneOtp(
        verificationId: String,
        code: String,
        countryIso: String?
    ): TelefamOutcome<VaultSessionState> {
        val integrity = integrityChecker.evaluate()
        if (integrity.suspectedTamper) return TelefamOutcome.MaskedError
        val existing = vault.readSession() ?: return TelefamOutcome.MaskedError

        return try {
            val credential = PhoneAuthProvider.getCredential(verificationId, code)
            val currentUser = Firebase.auth.currentUser
            if (currentUser != null) {
                runCatching { currentUser.linkWithCredential(credential).await() }
                    .onFailure { Firebase.auth.signInWithCredential(credential).await() }
            } else {
                Firebase.auth.signInWithCredential(credential).await()
            }
            val firebaseToken = Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
                ?: return TelefamOutcome.MaskedError

            when (val reply = apiClient.linkVerifiedPhone(firebaseToken, countryIso, integrity)) {
                is TelefamOutcome.Success -> {
                    val updated = mergeProfileReply(existing, reply.data).copy(
                        phoneVerified = true,
                        requiresPhoneStepUp = false,
                        countryIso = countryIso ?: reply.data.countryIso ?: existing.countryIso
                    )
                    vault.saveSession(updated)
                    flushPendingUploads {}
                    TelefamOutcome.Success(vault.readSession() ?: updated)
                }
                is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(reply.retryAfterSeconds)
                else -> TelefamOutcome.MaskedError
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TelefamErrorMapper.classifyNetworkExceptionVerified(appContext, e)
        }
    }

    suspend fun shouldAutoRefreshContacts(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        val count = contactsDao.countContacts()
        if (count == 0) return true
        val meta = contactsDao.getMeta() ?: return true
        return (nowEpochMs - meta.lastSyncedEpochMs) >= CONTACTS_REFRESH_TTL_MS
    }

    suspend fun getCachedContactsSnapshot(): List<CachedContactEntity> =
        contactsDao.getAllContactsSnapshot()

    suspend fun refreshContacts(
        force: Boolean,
        tab: String = "ALL",
        query: String = "",
        countryIso: String? = null,
        sort: String = "DEFAULT",
        offset: Int = 0,
        limit: Int = 20
    ): TelefamOutcome<ContactsSyncResult> {
        val isDefaultUnfiltered = tab == "ALL" && query.isBlank() && countryIso == null && sort == "DEFAULT"
        if (!force && isDefaultUnfiltered && offset == 0 && !shouldAutoRefreshContacts()) {
            val cached = contactsDao.getAllContactsSnapshot()
            return TelefamOutcome.Success(
                ContactsSyncResult(
                    items = cached,
                    nextOffset = cached.size,
                    hasMore = cached.size >= limit,
                    fromCache = true
                )
            )
        }

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }

        flushPendingFollowActions()

        return when (val outcome = apiClient.fetchContactsWithAutoRefresh(tab, query, countryIso, sort, limit, offset)) {
            is TelefamOutcome.Success -> {
                val pendingByTarget = contactsDao.getRetryableFollowActions().associateBy { it.targetUserId }
                val nowMs = System.currentTimeMillis()
                val entities = outcome.data.items.mapIndexed { idx, dto ->
                    val pending = pendingByTarget[dto.id]
                    val iFollow = pending?.desiredFollow ?: dto.iFollow
                    CachedContactEntity(
                        id = dto.id,
                        displayName = dto.displayName,
                        customNickname = dto.customNickname,
                        username = dto.username,
                        countryIso = dto.countryIso,
                        avatarUrl = dto.avatarUrl,
                        iFollow = iFollow,
                        followsMe = dto.followsMe,
                        isFriend = iFollow && dto.followsMe,
                        mutualCount = dto.mutualCount,
                        suggestionScore = dto.suggestionScore,
                        cachedOrderIndex = offset + idx,
                        updatedAtEpochMs = nowMs
                    )
                }
                if (isDefaultUnfiltered) {
                    if (offset == 0) {
                        contactsDao.replaceDefaultDirectory(
                            entities,
                            ContactsSyncMetaEntity("DEFAULT", nowMs, outcome.data.serverEpochMs)
                        )
                    } else if (entities.isNotEmpty()) {
                        contactsDao.upsertContacts(entities)
                    }
                }
                TelefamOutcome.Success(
                    ContactsSyncResult(
                        items = entities,
                        nextOffset = outcome.data.nextOffset,
                        hasMore = outcome.data.hasMore,
                        fromCache = false
                    )
                )
            }
            is TelefamOutcome.NoInternet -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(outcome.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun toggleFollow(
        targetUserId: String,
        desiredFollow: Boolean,
        knownFollowsMe: Boolean,
        knownPreviousIFollow: Boolean
    ): TelefamOutcome<FollowMutationReply> {
        val existingRow = contactsDao.getContactById(targetUserId)
        val prevIFollow = existingRow?.iFollow ?: knownPreviousIFollow
        val followsMe = existingRow?.followsMe ?: knownFollowsMe
        val prevIsFriend = existingRow?.isFriend ?: (prevIFollow && followsMe)

        // Optimistic Room updates across Contacts, Public Profile cache, Connections, and Owner following count
        contactsDao.updateFollowState(
            userId = targetUserId,
            iFollow = desiredFollow,
            followsMe = followsMe,
            isFriend = desiredFollow && followsMe
        )
        publicProfileDao.getPublicProfileSnapshot(targetUserId)?.let { cachedProfile ->
            val delta = if (desiredFollow == prevIFollow) 0L else if (desiredFollow) 1L else -1L
            publicProfileDao.updateProfileFollowState(
                userId = targetUserId,
                iFollow = desiredFollow,
                followsMe = cachedProfile.followsMe,
                isFriend = desiredFollow && cachedProfile.followsMe,
                followersCount = (cachedProfile.followersCount + delta).coerceAtLeast(0L)
            )
        }
        publicProfileDao.updateConnectionFollowState(
            peerUserId = targetUserId,
            iFollow = desiredFollow,
            followsMe = followsMe,
            isFriend = desiredFollow && followsMe
        )
        vault.readSession()?.let { owner ->
            if (desiredFollow != prevIFollow) {
                val delta = if (desiredFollow) 1L else -1L
                vault.saveSession(owner.copy(followingCount = (owner.followingCount + delta).coerceAtLeast(0L)))
            }
        }

        val actionId = UUID.randomUUID().toString()
        val idempotencyKey = "flw_${UUID.randomUUID().toString().replace("-", "")}"
        contactsDao.deletePendingFollowByTarget(targetUserId)
        contactsDao.upsertPendingFollow(
            PendingFollowEntity(
                id = actionId,
                targetUserId = targetUserId,
                desiredFollow = desiredFollow,
                previousIFollow = prevIFollow,
                previousIsFriend = prevIsFriend,
                idempotencyKey = idempotencyKey,
                status = FollowSyncStatus.QUEUED
            )
        )

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }

        return when (val flushOutcome = flushSingleFollowAction(actionId)) {
            is TelefamOutcome.Success -> TelefamOutcome.Success(flushOutcome.data)
            is TelefamOutcome.NoInternet -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(flushOutcome.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    private suspend fun flushSingleFollowAction(targetActionId: String): TelefamOutcome<FollowMutationReply> =
        followMutex.withLock {
            val queue = contactsDao.getRetryableFollowActions()
            var targetReply: TelefamOutcome<FollowMutationReply>? = null
            for (action in queue) {
                val res = processQueuedFollowAction(action)
                if (action.id == targetActionId) {
                    targetReply = res
                }
                if (res is TelefamOutcome.NoInternet) {
                    ProfileSyncWorker.scheduleWhenConnected(appContext)
                    break
                }
            }
            targetReply ?: TelefamOutcome.MaskedError
        }

    suspend fun flushPendingFollowActions(): TelefamOutcome<Unit> = followMutex.withLock {
        val queue = contactsDao.getRetryableFollowActions()
        if (queue.isEmpty()) return@withLock TelefamOutcome.Success(Unit)
        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return@withLock TelefamOutcome.NoInternet
        }
        var lastOutcome: TelefamOutcome<Unit> = TelefamOutcome.Success(Unit)
        for (action in queue) {
            when (val res = processQueuedFollowAction(action)) {
                is TelefamOutcome.Success -> Unit
                is TelefamOutcome.NoInternet -> {
                    ProfileSyncWorker.scheduleWhenConnected(appContext)
                    return@withLock TelefamOutcome.NoInternet
                }
                is TelefamOutcome.RateLimited -> {
                    lastOutcome = TelefamOutcome.RateLimited(res.retryAfterSeconds)
                }
                is TelefamOutcome.StepUpPhoneRequired -> {
                    lastOutcome = TelefamOutcome.StepUpPhoneRequired
                }
                is TelefamOutcome.MaskedError -> {
                    lastOutcome = TelefamOutcome.MaskedError
                }
            }
        }
        lastOutcome
    }

    private suspend fun processQueuedFollowAction(action: PendingFollowEntity): TelefamOutcome<FollowMutationReply> {
        contactsDao.updatePendingFollowStatus(action.id, FollowSyncStatus.SYNCING, null)
        val outcome = apiClient.mutateFollowWithAutoRefresh(
            FollowMutationPayload(
                targetUserId = action.targetUserId,
                follow = action.desiredFollow,
                idempotencyKey = action.idempotencyKey
            )
        )
        when (outcome) {
            is TelefamOutcome.Success -> {
                contactsDao.updateFollowState(
                    userId = outcome.data.targetUserId,
                    iFollow = outcome.data.iFollow,
                    followsMe = outcome.data.followsMe,
                    isFriend = outcome.data.isFriend
                )
                publicProfileDao.updateProfileRelationshipOnly(
                    userId = outcome.data.targetUserId,
                    iFollow = outcome.data.iFollow,
                    followsMe = outcome.data.followsMe,
                    isFriend = outcome.data.isFriend
                )
                publicProfileDao.updateConnectionFollowState(
                    peerUserId = outcome.data.targetUserId,
                    iFollow = outcome.data.iFollow,
                    followsMe = outcome.data.followsMe,
                    isFriend = outcome.data.isFriend
                )
                contactsDao.deletePendingFollowById(action.id)
            }
            is TelefamOutcome.NoInternet -> {
                contactsDao.updatePendingFollowStatus(
                    action.id,
                    FollowSyncStatus.QUEUED,
                    appContext.getString(R.string.error_no_internet)
                )
            }
            is TelefamOutcome.RateLimited, is TelefamOutcome.StepUpPhoneRequired, is TelefamOutcome.MaskedError -> {
                val existing = contactsDao.getContactById(action.targetUserId)
                val followsMe = existing?.followsMe ?: false
                contactsDao.updateFollowState(
                    userId = action.targetUserId,
                    iFollow = action.previousIFollow,
                    followsMe = followsMe,
                    isFriend = action.previousIsFriend
                )
                publicProfileDao.updateProfileRelationshipOnly(
                    userId = action.targetUserId,
                    iFollow = action.previousIFollow,
                    followsMe = followsMe,
                    isFriend = action.previousIsFriend
                )
                publicProfileDao.updateConnectionFollowState(
                    peerUserId = action.targetUserId,
                    iFollow = action.previousIFollow,
                    followsMe = followsMe,
                    isFriend = action.previousIsFriend
                )
                contactsDao.deletePendingFollowById(action.id)
            }
        }
        return outcome
    }

    suspend fun getCachedPublicProfileSnapshot(targetUserId: String): CachedPublicProfileEntity? =
        publicProfileDao.getPublicProfileSnapshot(targetUserId)

    fun decodeBackgroundPhotosJson(json: String): List<String> =
        runCatching { stringListAdapter.fromJson(json) }.getOrNull().orEmpty()

    suspend fun refreshPublicProfile(
        targetUserId: String,
        force: Boolean = true
    ): TelefamOutcome<CachedPublicProfileEntity> {
        val cached = publicProfileDao.getPublicProfileSnapshot(targetUserId)
        if (!force && cached != null && (System.currentTimeMillis() - cached.updatedAtEpochMs) < 30_000L) {
            return TelefamOutcome.Success(cached)
        }

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }

        flushPendingProfileActions()
        flushPendingFollowActions()

        return when (val res = apiClient.fetchPublicProfileWithAutoRefresh(targetUserId)) {
            is TelefamOutcome.Success -> {
                val p = res.data
                val entity = CachedPublicProfileEntity(
                    userId = p.id,
                    displayName = p.displayName,
                    customNickname = p.customNickname,
                    username = p.username,
                    bio = p.bio,
                    countryIso = p.countryIso,
                    avatarUrl = p.avatarUrl,
                    backgroundPhotosJson = stringListAdapter.toJson(p.backgroundPhotos),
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
                    profileLink = p.profileLink,
                    syncVersion = p.syncVersion,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                publicProfileDao.upsertPublicProfile(entity)
                if (p.isBlockedByViewer || p.hasBlockedViewer) {
                    contactsDao.deleteContactById(targetUserId)
                    publicProfileDao.purgeConnectionsForUser(targetUserId)
                }
                TelefamOutcome.Success(entity)
            }
            is TelefamOutcome.NoInternet -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun getCachedConnectionsSnapshot(targetUserId: String, kind: String): List<CachedConnectionEntity> =
        publicProfileDao.getConnectionsSnapshot(targetUserId, kind)

    suspend fun refreshConnections(
        targetUserId: String,
        kind: String,
        query: String = "",
        offset: Int = 0,
        limit: Int = 20,
        force: Boolean = false
    ): TelefamOutcome<ConnectionsSyncResult> {
        if (!force && query.isBlank() && offset == 0) {
            val cached = publicProfileDao.getConnectionsSnapshot(targetUserId, kind)
            val freshest = cached.maxOfOrNull { it.updatedAtEpochMs } ?: 0L
            if (cached.isNotEmpty() && (System.currentTimeMillis() - freshest) < 30_000L) {
                return TelefamOutcome.Success(
                    ConnectionsSyncResult(
                        kind = kind,
                        targetUserId = targetUserId,
                        items = cached,
                        totalCount = cached.size.toLong(),
                        nextOffset = cached.size,
                        hasMore = cached.size >= limit,
                        fromCache = true
                    )
                )
            }
        }

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }

        flushPendingProfileActions()
        flushPendingFollowActions()

        return when (val res = apiClient.fetchConnectionsWithAutoRefresh(targetUserId, kind, query, limit, offset)) {
            is TelefamOutcome.Success -> {
                val nowMs = System.currentTimeMillis()
                val entities = res.data.items.mapIndexed { index, item ->
                    CachedConnectionEntity(
                        targetUserId = targetUserId,
                        kind = res.data.kind,
                        peerUserId = item.id,
                        displayName = item.displayName,
                        customNickname = item.customNickname,
                        username = item.username,
                        countryIso = item.countryIso,
                        avatarUrl = item.avatarUrl,
                        iFollow = item.iFollow,
                        followsMe = item.followsMe,
                        isFriend = item.isFriend,
                        orderIndex = offset + index,
                        updatedAtEpochMs = nowMs
                    )
                }
                if (query.isBlank()) {
                    if (offset == 0) {
                        publicProfileDao.replaceConnections(targetUserId, res.data.kind, entities)
                    } else if (entities.isNotEmpty()) {
                        publicProfileDao.upsertConnections(entities)
                    }
                }
                TelefamOutcome.Success(
                    ConnectionsSyncResult(
                        kind = res.data.kind,
                        targetUserId = targetUserId,
                        items = entities,
                        totalCount = res.data.totalCount,
                        nextOffset = res.data.nextOffset,
                        hasMore = res.data.hasMore,
                        fromCache = false
                    )
                )
            }
            is TelefamOutcome.NoInternet -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun setTargetNickname(targetUserId: String, rawNickname: String): TelefamOutcome<String?> {
        val clean = NativeCoreEngine.sanitizeProfileText(rawNickname, 40, allowEmpty = true)?.replace('\n', ' ')?.trim().orEmpty()
        val finalNick = clean.ifBlank { null }

        // Optimistic viewer-only local Room update across Profile, Contacts, and Connections
        publicProfileDao.updateProfileNickname(targetUserId, finalNick)
        publicProfileDao.updateConnectionNickname(targetUserId, finalNick)
        contactsDao.updateContactNickname(targetUserId, finalNick)

        val actionId = UUID.randomUUID().toString()
        val encrypted = if (finalNick != null) vault.encryptPayloadString(finalNick) else ""
        publicProfileDao.deletePendingByTargetAndTypes(
            targetUserId,
            listOf(ProfileActionType.SET_NICKNAME, ProfileActionType.CLEAR_NICKNAME)
        )
        publicProfileDao.upsertPendingAction(
            PendingProfileActionEntity(
                id = actionId,
                targetUserId = targetUserId,
                actionType = if (finalNick != null) ProfileActionType.SET_NICKNAME else ProfileActionType.CLEAR_NICKNAME,
                encryptedPayload = encrypted,
                idempotencyKey = "nick_${UUID.randomUUID().toString().replace("-", "")}"
            )
        )

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }

        return when (val res = flushPendingProfileActionsForTarget(actionId)) {
            is TelefamOutcome.Success -> TelefamOutcome.Success(finalNick)
            is TelefamOutcome.NoInternet -> {
                ProfileSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun setTargetBlocked(targetUserId: String, block: Boolean): TelefamOutcome<BlockMutationReply> {
        // Optimistic local state + scrub Contacts & Connections immediately on block
        val cached = publicProfileDao.getPublicProfileSnapshot(targetUserId)
        publicProfileDao.updateProfileBlockState(
            userId = targetUserId,
            blockedByViewer = block,
            hasBlockedViewer = cached?.hasBlockedViewer ?: false,
            isAvailable = !block && !(cached?.hasBlockedViewer ?: false)
        )
        if (block) {
            contactsDao.deleteContactById(targetUserId)
            publicProfileDao.purgeConnectionsForUser(targetUserId)
        }

        val actionId = UUID.randomUUID().toString()
        publicProfileDao.deletePendingByTargetAndTypes(
            targetUserId,
            listOf(ProfileActionType.BLOCK_USER, ProfileActionType.UNBLOCK_USER)
        )
        publicProfileDao.upsertPendingAction(
            PendingProfileActionEntity(
                id = actionId,
                targetUserId = targetUserId,
                actionType = if (block) ProfileActionType.BLOCK_USER else ProfileActionType.UNBLOCK_USER,
                idempotencyKey = "blk_${UUID.randomUUID().toString().replace("-", "")}"
            )
        )

        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }

        flushPendingProfileActions()
        val remaining = publicProfileDao.getRetryableActions().firstOrNull { it.id == actionId }
        return if (remaining == null) {
            val latest = publicProfileDao.getPublicProfileSnapshot(targetUserId)
            TelefamOutcome.Success(
                BlockMutationReply(
                    targetUserId = targetUserId,
                    isBlockedByViewer = latest?.isBlockedByViewer ?: block,
                    hasBlockedViewer = latest?.hasBlockedViewer ?: false,
                    iFollow = false,
                    followsMe = false,
                    isFriend = false,
                    serverEpochMs = System.currentTimeMillis()
                )
            )
        } else {
            TelefamOutcome.NoInternet
        }
    }

    suspend fun submitUserReport(
        targetUserId: String,
        reason: String,
        details: String,
        alsoBlock: Boolean,
        idempotencyKey: String
    ): TelefamOutcome<ReportUserReply> {
        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            return TelefamOutcome.NoInternet
        }
        val cleanDetails = NativeCoreEngine.sanitizeProfileText(details, 500, allowEmpty = true).orEmpty()
        val outcome = apiClient.submitReportWithAutoRefresh(
            targetUserId = targetUserId,
            payload = ReportUserPayload(
                reason = reason,
                details = cleanDetails,
                alsoBlock = alsoBlock,
                idempotencyKey = idempotencyKey
            )
        )
        if (outcome is TelefamOutcome.Success && outcome.data.blockedUser) {
            publicProfileDao.updateProfileBlockState(
                userId = targetUserId,
                blockedByViewer = true,
                hasBlockedViewer = false,
                isAvailable = false
            )
            contactsDao.deleteContactById(targetUserId)
            publicProfileDao.purgeConnectionsForUser(targetUserId)
        }
        return outcome
    }

    private suspend fun flushPendingProfileActionsForTarget(actionId: String): TelefamOutcome<Unit> =
        profileActionMutex.withLock {
            flushPendingProfileActionsLocked(targetActionId = actionId)
        }

    suspend fun flushPendingProfileActions(): TelefamOutcome<Unit> = profileActionMutex.withLock {
        flushPendingProfileActionsLocked(targetActionId = null)
    }

    private suspend fun flushPendingProfileActionsLocked(targetActionId: String?): TelefamOutcome<Unit> {
        val queue = publicProfileDao.getRetryableActions()
        if (queue.isEmpty()) return TelefamOutcome.Success(Unit)
        val reachability = apiClient.verifyReachability()
        if (reachability == ReachabilityStatus.NO_INTERNET) {
            ProfileSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }
        var targetOutcome: TelefamOutcome<Unit> = TelefamOutcome.Success(Unit)
        for (action in queue) {
            publicProfileDao.updatePendingActionStatus(action.id, FollowSyncStatus.SYNCING, null)
            val outcome: TelefamOutcome<*> = when (action.actionType) {
                ProfileActionType.SET_NICKNAME -> {
                    val nick = vault.decryptPayloadString(action.encryptedPayload).orEmpty()
                    apiClient.setNicknameWithAutoRefresh(action.targetUserId, nick)
                }
                ProfileActionType.CLEAR_NICKNAME -> {
                    apiClient.setNicknameWithAutoRefresh(action.targetUserId, "")
                }
                ProfileActionType.BLOCK_USER -> {
                    apiClient.setBlockWithAutoRefresh(action.targetUserId, block = true)
                }
                ProfileActionType.UNBLOCK_USER -> {
                    apiClient.setBlockWithAutoRefresh(action.targetUserId, block = false)
                }
                else -> TelefamOutcome.MaskedError
            }
            when (outcome) {
                is TelefamOutcome.Success -> {
                    when (val data = outcome.data) {
                        is NicknameMutationReply -> {
                            publicProfileDao.updateProfileNickname(data.targetUserId, data.customNickname)
                            publicProfileDao.updateConnectionNickname(data.targetUserId, data.customNickname)
                            contactsDao.updateContactNickname(data.targetUserId, data.customNickname)
                        }
                        is BlockMutationReply -> {
                            publicProfileDao.updateProfileBlockState(
                                userId = data.targetUserId,
                                blockedByViewer = data.isBlockedByViewer,
                                hasBlockedViewer = data.hasBlockedViewer,
                                isAvailable = !data.isBlockedByViewer && !data.hasBlockedViewer
                            )
                            if (data.isBlockedByViewer || data.hasBlockedViewer) {
                                contactsDao.deleteContactById(data.targetUserId)
                                publicProfileDao.purgeConnectionsForUser(data.targetUserId)
                            }
                        }
                    }
                    publicProfileDao.deletePendingActionById(action.id)
                    if (action.id == targetActionId) targetOutcome = TelefamOutcome.Success(Unit)
                }
                is TelefamOutcome.NoInternet -> {
                    publicProfileDao.updatePendingActionStatus(
                        action.id,
                        FollowSyncStatus.QUEUED,
                        appContext.getString(R.string.error_no_internet)
                    )
                    ProfileSyncWorker.scheduleWhenConnected(appContext)
                    return TelefamOutcome.NoInternet
                }
                is TelefamOutcome.RateLimited -> {
                    publicProfileDao.deletePendingActionById(action.id)
                    if (action.id == targetActionId) targetOutcome = TelefamOutcome.RateLimited(outcome.retryAfterSeconds)
                }
                is TelefamOutcome.StepUpPhoneRequired -> {
                    publicProfileDao.deletePendingActionById(action.id)
                    if (action.id == targetActionId) targetOutcome = TelefamOutcome.StepUpPhoneRequired
                }
                is TelefamOutcome.MaskedError -> {
                    publicProfileDao.deletePendingActionById(action.id)
                    if (action.id == targetActionId) targetOutcome = TelefamOutcome.MaskedError
                }
            }
        }
        return targetOutcome
    }

    private suspend fun applyRealtimeEvent(event: RealtimeEventReply): VaultSessionState? {
        val owner = vault.readSession() ?: return null
        val ownerId = owner.userId
        when (event.type) {
            "FOLLOW_UPDATED" -> {
                val targetId = event.targetUserId
                if (targetId == ownerId) {
                    val updatedOwner = owner.copy(
                        followersCount = event.followersCount ?: owner.followersCount,
                        followingCount = event.followingCount ?: owner.followingCount,
                        subscribersCount = event.subscribersCount ?: owner.subscribersCount
                    )
                    vault.saveSession(updatedOwner)
                    return updatedOwner
                } else if (!targetId.isNullOrBlank()) {
                    val iFollow = event.iFollow ?: false
                    val followsMe = event.followsMe ?: false
                    val isFriend = event.isFriend ?: (iFollow && followsMe)
                    contactsDao.updateFollowState(targetId, iFollow, followsMe, isFriend)
                    publicProfileDao.updateConnectionFollowState(targetId, iFollow, followsMe, isFriend)
                    val existing = publicProfileDao.getPublicProfileSnapshot(targetId)
                    if (existing != null) {
                        publicProfileDao.updateProfileFollowState(
                            userId = targetId,
                            iFollow = iFollow,
                            followsMe = followsMe,
                            isFriend = isFriend,
                            followersCount = event.followersCount ?: existing.followersCount
                        )
                    }
                    if (event.actorUserId == ownerId && event.followingCount != null) {
                        val updatedOwner = owner.copy(followingCount = event.followingCount)
                        vault.saveSession(updatedOwner)
                        return updatedOwner
                    }
                }
            }
            "PROFILE_UPDATED" -> {
                val targetId = event.targetUserId ?: return null
                if (targetId == ownerId) {
                    val updatedOwner = owner.copy(
                        displayName = event.displayName ?: owner.displayName,
                        username = event.username ?: owner.username,
                        bio = event.bio ?: owner.bio,
                        avatarUrl = event.avatarUrl ?: owner.avatarUrl,
                        backgroundPhotos = event.backgroundPhotos ?: owner.backgroundPhotos,
                        followersCount = event.followersCount ?: owner.followersCount,
                        followingCount = event.followingCount ?: owner.followingCount,
                        subscribersCount = event.subscribersCount ?: owner.subscribersCount
                    )
                    vault.saveSession(updatedOwner)
                    return updatedOwner
                } else {
                    publicProfileDao.getPublicProfileSnapshot(targetId)?.let { cached ->
                        publicProfileDao.upsertPublicProfile(
                            cached.copy(
                                displayName = event.displayName ?: cached.displayName,
                                username = event.username ?: cached.username,
                                bio = event.bio ?: cached.bio,
                                avatarUrl = event.avatarUrl ?: cached.avatarUrl,
                                backgroundPhotosJson = event.backgroundPhotos?.let { stringListAdapter.toJson(it) }
                                    ?: cached.backgroundPhotosJson,
                                followersCount = event.followersCount ?: cached.followersCount,
                                followingCount = event.followingCount ?: cached.followingCount,
                                subscribersCount = event.subscribersCount ?: cached.subscribersCount,
                                updatedAtEpochMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
            "BLOCK_UPDATED" -> {
                val targetId = event.targetUserId ?: return null
                val blockedByViewer = event.isBlockedByViewer ?: false
                val hasBlockedViewer = event.hasBlockedViewer ?: false
                val isBlockedEither = blockedByViewer || hasBlockedViewer
                if (isBlockedEither) {
                    contactsDao.deleteContactById(targetId)
                    publicProfileDao.purgeConnectionsForUser(targetId)
                }
                publicProfileDao.updateProfileBlockState(
                    userId = targetId,
                    blockedByViewer = blockedByViewer,
                    hasBlockedViewer = hasBlockedViewer,
                    isAvailable = !isBlockedEither
                )
                if (event.followersCount != null || event.followingCount != null) {
                    val updatedOwner = owner.copy(
                        followersCount = event.followersCount ?: owner.followersCount,
                        followingCount = event.followingCount ?: owner.followingCount
                    )
                    vault.saveSession(updatedOwner)
                    return updatedOwner
                }
            }
            "NICKNAME_UPDATED" -> {
                val targetId = event.targetUserId ?: return null
                publicProfileDao.updateProfileNickname(targetId, event.customNickname)
                publicProfileDao.updateConnectionNickname(targetId, event.customNickname)
                contactsDao.updateContactNickname(targetId, event.customNickname)
            }
        }
        return null
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            stopRealtimeStream()
            val accessToken = vault.readSession()?.accessToken
            if (!accessToken.isNullOrBlank()) {
                apiClient.logoutRemote(accessToken)
            }
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
            runCatching { Firebase.auth.signOut() }
            runCatching { uploadDao.clearAll() }
            runCatching { contactsDao.clearAllContactsData() }
            runCatching { publicProfileDao.clearAllPublicProfileCache() }
            runCatching { SignalE2eeManager(appContext, vault).resetActiveInMemory() }
            vault.clearSessionPreserveDeviceId()
        }
    }

    companion object {
        const val CONTACTS_REFRESH_TTL_MS = 3_600_000L
    }
}
