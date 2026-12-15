package com.telefam.developersforrum.app.data

import android.content.Context
import com.squareup.moshi.Moshi
import com.telefam.developersforrum.app.BuildConfig
import com.telefam.developersforrum.app.security.DeviceIntegrityReport
import com.telefam.developersforrum.app.security.DeviceKeystoreManager
import com.telefam.developersforrum.app.security.TinkEncryptedVault
import com.telefam.developersforrum.app.security.VaultSessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.source
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

private class ProgressFileRequestBody(
    private val file: File,
    private val contentType: MediaType,
    private val onProgress: (Int) -> Unit
) : RequestBody() {
    override fun contentType(): MediaType = contentType
    override fun contentLength(): Long = file.length()

    override fun writeTo(sink: BufferedSink) {
        val total = contentLength().coerceAtLeast(1L)
        var uploaded = 0L
        var lastPct = -1
        file.source().use { source ->
            val buf = okio.Buffer()
            var readCount: Long
            while (source.read(buf, 8192L).also { readCount = it } != -1L) {
                sink.write(buf, readCount)
                uploaded += readCount
                val pct = ((uploaded * 100L) / total).toInt().coerceIn(5, 98)
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
        }
    }
}

class TelefamApiClient(
    private val context: Context,
    private val keystoreManager: DeviceKeystoreManager,
    private val vault: TinkEncryptedVault
) {
    private val moshi = Moshi.Builder().build()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val jpegMedia = "image/jpeg".toMediaType()
    private val refreshMutex = Mutex()

    val baseUrl: String = BuildConfig.TELEFAM_API_BASE_URL.trimEnd('/')

    private val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)

        val host = baseUrl.toHttpUrlOrNull()?.host
        if (!host.isNullOrBlank() && host != "localhost" && host != "127.0.0.1" && host != "10.0.2.2" &&
            BuildConfig.TELEFAM_PIN_PRIMARY.startsWith("sha256/") && BuildConfig.TELEFAM_PIN_BACKUP.startsWith("sha256/")) {
            val pinner = CertificatePinner.Builder()
                .add(host, BuildConfig.TELEFAM_PIN_PRIMARY)
                .add(host, BuildConfig.TELEFAM_PIN_BACKUP)
                .build()
            builder.certificatePinner(pinner)
        }
        builder.build()
    }

    private val sseClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        val host = baseUrl.toHttpUrlOrNull()?.host
        if (!host.isNullOrBlank() && host != "localhost" && host != "127.0.0.1" && host != "10.0.2.2" &&
            BuildConfig.TELEFAM_PIN_PRIMARY.startsWith("sha256/") && BuildConfig.TELEFAM_PIN_BACKUP.startsWith("sha256/")) {
            val pinner = CertificatePinner.Builder()
                .add(host, BuildConfig.TELEFAM_PIN_PRIMARY)
                .add(host, BuildConfig.TELEFAM_PIN_BACKUP)
                .build()
            builder.certificatePinner(pinner)
        }
        builder.build()
    }

    private val wsClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        val host = baseUrl.toHttpUrlOrNull()?.host
        if (!host.isNullOrBlank() && host != "localhost" && host != "127.0.0.1" && host != "10.0.2.2" &&
            BuildConfig.TELEFAM_PIN_PRIMARY.startsWith("sha256/") && BuildConfig.TELEFAM_PIN_BACKUP.startsWith("sha256/")) {
            val pinner = CertificatePinner.Builder()
                .add(host, BuildConfig.TELEFAM_PIN_PRIMARY)
                .add(host, BuildConfig.TELEFAM_PIN_BACKUP)
                .build()
            builder.certificatePinner(pinner)
        }
        builder.build()
    }

    fun resolveMediaAbsoluteUrl(pathOrUrl: String?): String? {
        if (pathOrUrl.isNullOrBlank()) return null
        return if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            pathOrUrl
        } else {
            "$baseUrl${if (pathOrUrl.startsWith("/")) pathOrUrl else "/$pathOrUrl"}"
        }
    }

    suspend fun verifyReachability(): ReachabilityStatus =
        TelefamErrorMapper.verifyServerReachability(context, client, baseUrl)

    suspend fun requestOtpChallenge(
        rawPhone: String,
        suggestedIso: String?,
        integrity: DeviceIntegrityReport
    ): TelefamOutcome<OtpChallengeReply> = withContext(Dispatchers.IO) {
        val payload = OtpChallengePayload(
            phoneNumber = rawPhone,
            suggestedCountryIso = suggestedIso,
            deviceId = vault.getOrCreateDeviceId(),
            platform = "ANDROID",
            attestationToken = integrity.integrityToken,
            devicePublicKeyB64 = keystoreManager.getPublicKeyBase64(),
            clientRiskSignals = ClientRiskSignalsPayload(
                integrityVerdict = integrity.riskLevel,
                suspectedTamper = integrity.suspectedTamper
            )
        )
        postSigned("/v1/auth/otp/challenge", moshi.adapter(OtpChallengePayload::class.java).toJson(payload)) { body ->
            moshi.adapter(OtpChallengeReply::class.java).fromJson(body)!!
        }
    }

    suspend fun verifyOtpSession(
        firebaseIdToken: String,
        suggestedIso: String?,
        integrity: DeviceIntegrityReport
    ): TelefamOutcome<AuthSessionReply> = withContext(Dispatchers.IO) {
        val payload = OtpVerifyPayload(
            firebaseIdToken = firebaseIdToken,
            suggestedCountryIso = suggestedIso,
            deviceId = vault.getOrCreateDeviceId(),
            platform = "ANDROID",
            attestationToken = integrity.integrityToken,
            devicePublicKeyB64 = keystoreManager.getPublicKeyBase64()
        )
        postSigned("/v1/auth/otp/verify", moshi.adapter(OtpVerifyPayload::class.java).toJson(payload)) { body ->
            moshi.adapter(AuthSessionReply::class.java).fromJson(body)!!
        }
    }

    suspend fun signInWithGoogleToken(
        idToken: String,
        suggestedIso: String?,
        integrity: DeviceIntegrityReport
    ): TelefamOutcome<AuthSessionReply> = withContext(Dispatchers.IO) {
        val payload = SocialAuthPayload(
            idToken = idToken,
            suggestedCountryIso = suggestedIso,
            deviceId = vault.getOrCreateDeviceId(),
            platform = "ANDROID",
            attestationToken = integrity.integrityToken,
            devicePublicKeyB64 = keystoreManager.getPublicKeyBase64(),
            clientRiskSignals = ClientRiskSignalsPayload(
                integrityVerdict = integrity.riskLevel,
                suspectedTamper = integrity.suspectedTamper
            )
        )
        postSigned("/v1/auth/google", moshi.adapter(SocialAuthPayload::class.java).toJson(payload)) { body ->
            moshi.adapter(AuthSessionReply::class.java).fromJson(body)!!
        }
    }

    suspend fun linkVerifiedPhone(
        firebaseIdToken: String,
        suggestedIso: String?,
        integrity: DeviceIntegrityReport
    ): TelefamOutcome<UserProfileReply> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext TelefamOutcome.MaskedError
        val payload = LinkPhonePayload(
            firebaseIdToken = firebaseIdToken,
            suggestedCountryIso = suggestedIso,
            deviceId = vault.getOrCreateDeviceId(),
            platform = "ANDROID",
            attestationToken = integrity.integrityToken,
            devicePublicKeyB64 = keystoreManager.getPublicKeyBase64()
        )
        val json = moshi.adapter(LinkPhonePayload::class.java).toJson(payload)
        val bodyBytes = json.toByteArray(StandardCharsets.UTF_8)
        val pop = keystoreManager.signRequest("POST", "/v1/auth/phone/link", bodyBytes)
        val req = Request.Builder()
            .url("$baseUrl/v1/auth/phone/link")
            .header("Authorization", "Bearer $token")
            .header("X-Telefam-Timestamp", pop.timestampSec)
            .header("X-Telefam-Nonce", pop.nonce)
            .header("X-Telefam-Signature", pop.signatureB64)
            .post(bodyBytes.toRequestBody(jsonMedia))
            .build()
        executeWithVerifiedErrorHandling(req) { body ->
            moshi.adapter(UserProfileReply::class.java).fromJson(body)!!
        }
    }

    suspend fun updateProfile(
        payload: UpdateProfilePayload,
        integrity: DeviceIntegrityReport
    ): TelefamOutcome<UserProfileReply> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext TelefamOutcome.MaskedError
        val json = moshi.adapter(UpdateProfilePayload::class.java).toJson(payload)
        val bodyBytes = json.toByteArray(StandardCharsets.UTF_8)
        val reqBuilder = Request.Builder()
            .url("$baseUrl/v1/profile/me")
            .header("Authorization", "Bearer $token")
        if (integrity.suspectedTamper || integrity.riskLevel != "TRUSTED") {
            reqBuilder.header("X-Telefam-Risk-Signal", "ELEVATED")
        }
        val req = reqBuilder.put(bodyBytes.toRequestBody(jsonMedia)).build()
        executeWithVerifiedErrorHandling(req) { body ->
            moshi.adapter(UserProfileReply::class.java).fromJson(body)!!
        }
    }

    suspend fun uploadSanitizedMedia(
        kind: String,
        slotIndex: Int,
        sanitizedFile: File,
        integrity: DeviceIntegrityReport,
        onProgress: (Int) -> Unit
    ): TelefamOutcome<MediaUploadReply> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext TelefamOutcome.MaskedError
        val fileBody = ProgressFileRequestBody(sanitizedFile, jpegMedia, onProgress)
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("kind", kind)
            .addFormDataPart("slotIndex", slotIndex.toString())
            .addFormDataPart("image", sanitizedFile.name, fileBody)
            .build()

        val reqBuilder = Request.Builder()
            .url("$baseUrl/v1/profile/media")
            .header("Authorization", "Bearer $token")
        if (integrity.suspectedTamper || integrity.riskLevel != "TRUSTED") {
            reqBuilder.header("X-Telefam-Risk-Signal", "ELEVATED")
        }
        val req = reqBuilder.post(multipart).build()
        executeWithVerifiedErrorHandling(req) { body ->
            moshi.adapter(MediaUploadReply::class.java).fromJson(body)!!
        }
    }

    suspend fun deleteBackgroundSlot(slotIndex: Int): TelefamOutcome<UserProfileReply> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext TelefamOutcome.MaskedError
        val req = Request.Builder()
            .url("$baseUrl/v1/profile/media/background/$slotIndex")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        executeWithVerifiedErrorHandling(req) { body ->
            moshi.adapter(UserProfileReply::class.java).fromJson(body)!!
        }
    }

    suspend fun fetchContactsWithAutoRefresh(
        tab: String,
        query: String,
        countryIso: String?,
        sort: String,
        limit: Int,
        offset: Int
    ): TelefamOutcome<ContactsPageReply> = withContext(Dispatchers.IO) {
        val parsedBase = "$baseUrl/v1/contacts".toHttpUrlOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val urlBuilder = parsedBase.newBuilder()
            .addQueryParameter("tab", tab)
            .addQueryParameter("sort", sort)
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .addQueryParameter("offset", offset.coerceAtLeast(0).toString())
        if (query.isNotBlank()) {
            urlBuilder.addQueryParameter("q", query.trim())
        }
        if (!countryIso.isNullOrBlank()) {
            urlBuilder.addQueryParameter("country", countryIso.trim().uppercase())
        }
        val finalUrl = urlBuilder.build()

        val outcome = executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url(finalUrl)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            },
            parser = { body ->
                val raw = moshi.adapter(ContactsPageReply::class.java).fromJson(body)!!
                raw.copy(
                    items = raw.items.map { item ->
                        item.copy(avatarUrl = resolveMediaAbsoluteUrl(item.avatarUrl))
                    }
                )
            }
        )
        outcome
    }

    suspend fun mutateFollowWithAutoRefresh(
        payload: FollowMutationPayload
    ): TelefamOutcome<FollowMutationReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(FollowMutationPayload::class.java).toJson(payload)
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/contacts/follow")
                    .header("Authorization", "Bearer $token")
                    .post(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body ->
                moshi.adapter(FollowMutationReply::class.java).fromJson(body)!!
            }
        )
    }

    suspend fun fetchPublicProfileWithAutoRefresh(
        targetUserId: String
    ): TelefamOutcome<PublicUserProfileReply> = withContext(Dispatchers.IO) {
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/users/$targetUserId/profile")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            },
            parser = { body ->
                val raw = moshi.adapter(PublicUserProfileReply::class.java).fromJson(body)!!
                raw.copy(
                    avatarUrl = resolveMediaAbsoluteUrl(raw.avatarUrl),
                    backgroundPhotos = raw.backgroundPhotos.mapNotNull { resolveMediaAbsoluteUrl(it) }
                )
            }
        )
    }

    suspend fun fetchConnectionsWithAutoRefresh(
        targetUserId: String,
        kind: String,
        query: String,
        limit: Int,
        offset: Int
    ): TelefamOutcome<ConnectionsPageReply> = withContext(Dispatchers.IO) {
        val parsedBase = "$baseUrl/v1/users/$targetUserId/connections".toHttpUrlOrNull()
            ?: return@withContext TelefamOutcome.MaskedError
        val urlBuilder = parsedBase.newBuilder()
            .addQueryParameter("kind", kind)
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .addQueryParameter("offset", offset.coerceAtLeast(0).toString())
        if (query.isNotBlank()) {
            urlBuilder.addQueryParameter("q", query.trim())
        }
        val finalUrl = urlBuilder.build()
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url(finalUrl)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            },
            parser = { body ->
                val raw = moshi.adapter(ConnectionsPageReply::class.java).fromJson(body)!!
                raw.copy(
                    items = raw.items.map { item ->
                        item.copy(avatarUrl = resolveMediaAbsoluteUrl(item.avatarUrl))
                    }
                )
            }
        )
    }

    suspend fun setNicknameWithAutoRefresh(
        targetUserId: String,
        nickname: String
    ): TelefamOutcome<NicknameMutationReply> = withContext(Dispatchers.IO) {
        val trimmed = nickname.trim()
        if (trimmed.isEmpty()) {
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/users/$targetUserId/nickname")
                        .header("Authorization", "Bearer $token")
                        .delete()
                        .build()
                },
                parser = { body ->
                    moshi.adapter(NicknameMutationReply::class.java).fromJson(body)!!
                }
            )
        } else {
            val bodyBytes = moshi.adapter(NicknameMutationPayload::class.java)
                .toJson(NicknameMutationPayload(trimmed))
                .toByteArray(StandardCharsets.UTF_8)
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/users/$targetUserId/nickname")
                        .header("Authorization", "Bearer $token")
                        .put(bodyBytes.toRequestBody(jsonMedia))
                        .build()
                },
                parser = { body ->
                    moshi.adapter(NicknameMutationReply::class.java).fromJson(body)!!
                }
            )
        }
    }

    suspend fun setBlockWithAutoRefresh(
        targetUserId: String,
        block: Boolean
    ): TelefamOutcome<BlockMutationReply> = withContext(Dispatchers.IO) {
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                val builder = Request.Builder()
                    .url("$baseUrl/v1/users/$targetUserId/block")
                    .header("Authorization", "Bearer $token")
                if (block) {
                    builder.post(ByteArray(0).toRequestBody(null))
                } else {
                    builder.delete()
                }
                builder.build()
            },
            parser = { body ->
                moshi.adapter(BlockMutationReply::class.java).fromJson(body)!!
            }
        )
    }

    suspend fun submitReportWithAutoRefresh(
        targetUserId: String,
        payload: ReportUserPayload
    ): TelefamOutcome<ReportUserReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(ReportUserPayload::class.java).toJson(payload)
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/users/$targetUserId/report")
                    .header("Authorization", "Bearer $token")
                    .post(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body ->
                moshi.adapter(ReportUserReply::class.java).fromJson(body)!!
            }
        )
    }

    suspend fun streamRealtimeEvents(
        onEvent: suspend (RealtimeEventReply) -> Unit
    ): Unit = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext
        val req = Request.Builder()
            .url("$baseUrl/v1/realtime/events")
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .get()
            .build()
        val adapter = moshi.adapter(RealtimeEventReply::class.java)
        sseClient.newCall(req).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 401) {
                    vault.readSession()?.let { refreshSessionSingleFlight(it.refreshToken) }
                }
                return@use
            }
            val source = response.body?.source() ?: return@use
            val dataBuilder = StringBuilder()
            while (currentCoroutineContext().isActive) {
                val line = source.readUtf8Line() ?: break
                when {
                    line.startsWith("data:") -> {
                        if (dataBuilder.isNotEmpty()) dataBuilder.append('\n')
                        dataBuilder.append(line.removePrefix("data:").trim())
                    }
                    line.isEmpty() -> {
                        val json = dataBuilder.toString()
                        dataBuilder.setLength(0)
                        if (json.isNotBlank()) {
                            val event = runCatching { adapter.fromJson(json) }.getOrNull()
                            if (event != null) {
                                val normalized = event.copy(
                                    avatarUrl = resolveMediaAbsoluteUrl(event.avatarUrl),
                                    backgroundPhotos = event.backgroundPhotos?.mapNotNull { resolveMediaAbsoluteUrl(it) }
                                )
                                onEvent(normalized)
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun publishPreKeyBundle(payload: PublishPreKeyBundlePayload): TelefamOutcome<Boolean> =
        withContext(Dispatchers.IO) {
            val bodyBytes = moshi.adapter(PublishPreKeyBundlePayload::class.java).toJson(payload)
                .toByteArray(StandardCharsets.UTF_8)
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/e2ee/bundles")
                        .header("Authorization", "Bearer $token")
                        .post(bodyBytes.toRequestBody(jsonMedia))
                        .build()
                },
                parser = { true }
            )
        }

    suspend fun fetchPeerBundles(targetUserId: String): TelefamOutcome<PeerBundlesReply> =
        withContext(Dispatchers.IO) {
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/e2ee/bundles/$targetUserId")
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                },
                parser = { body -> moshi.adapter(PeerBundlesReply::class.java).fromJson(body)!! }
            )
        }

    suspend fun upsertKeyBackup(payload: UpsertKeyBackupPayload): TelefamOutcome<KeyBackupEnvelopeReply> =
        withContext(Dispatchers.IO) {
            val bodyBytes = moshi.adapter(UpsertKeyBackupPayload::class.java).toJson(payload)
                .toByteArray(StandardCharsets.UTF_8)
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/e2ee/backup")
                        .header("Authorization", "Bearer $token")
                        .put(bodyBytes.toRequestBody(jsonMedia))
                        .build()
                },
                parser = { body -> moshi.adapter(KeyBackupEnvelopeReply::class.java).fromJson(body)!! }
            )
        }

    suspend fun attemptRecoverKeyBackup(success: Boolean? = null): TelefamOutcome<KeyBackupEnvelopeReply> =
        withContext(Dispatchers.IO) {
            val bodyBytes = if (success == null) {
                ByteArray(0)
            } else {
                moshi.adapter(RecoverKeyBackupAttemptPayload::class.java)
                    .toJson(RecoverKeyBackupAttemptPayload(success))
                    .toByteArray(StandardCharsets.UTF_8)
            }
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/e2ee/backup/recover")
                        .header("Authorization", "Bearer $token")
                        .post(bodyBytes.toRequestBody(jsonMedia))
                        .build()
                },
                parser = { body -> moshi.adapter(KeyBackupEnvelopeReply::class.java).fromJson(body)!! }
            )
        }

    suspend fun openDirectChat(targetUserId: String): TelefamOutcome<OpenDirectChatReply> =
        withContext(Dispatchers.IO) {
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/chats/direct/$targetUserId")
                        .header("Authorization", "Bearer $token")
                        .post(ByteArray(0).toRequestBody(null))
                        .build()
                },
                parser = { body ->
                    val raw = moshi.adapter(OpenDirectChatReply::class.java).fromJson(body)!!
                    raw.copy(peerAvatarUrl = resolveMediaAbsoluteUrl(raw.peerAvatarUrl))
                }
            )
        }

    suspend fun fetchChats(
        query: String = "",
        beforeEpochMs: Long = 0L,
        limit: Int = 25
    ): TelefamOutcome<ChatsPageReply> = withContext(Dispatchers.IO) {
        val parsedBase = "$baseUrl/v1/chats".toHttpUrlOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val builder = parsedBase.newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
        if (beforeEpochMs > 0L) builder.addQueryParameter("beforeEpochMs", beforeEpochMs.toString())
        if (query.isNotBlank()) builder.addQueryParameter("q", query.trim())
        val finalUrl = builder.build()

        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url(finalUrl)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            },
            parser = { body ->
                val raw = moshi.adapter(ChatsPageReply::class.java).fromJson(body)!!
                raw.copy(
                    items = raw.items.map { item ->
                        item.copy(peerAvatarUrl = resolveMediaAbsoluteUrl(item.peerAvatarUrl))
                    }
                )
            }
        )
    }

    suspend fun fetchChatMessages(
        conversationId: String,
        beforeSeq: Long = 0L,
        limit: Int = 30
    ): TelefamOutcome<ChatMessagesPageReply> = withContext(Dispatchers.IO) {
        val parsedBase = "$baseUrl/v1/chats/$conversationId/messages".toHttpUrlOrNull()
            ?: return@withContext TelefamOutcome.MaskedError
        val builder = parsedBase.newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
        if (beforeSeq > 0L) builder.addQueryParameter("beforeSeq", beforeSeq.toString())
        val finalUrl = builder.build()

        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url(finalUrl)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            },
            parser = { body -> moshi.adapter(ChatMessagesPageReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun sendEncryptedMessage(
        conversationId: String,
        payload: SendEncryptedMessagePayload
    ): TelefamOutcome<ChatMessageReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(SendEncryptedMessagePayload::class.java).toJson(payload)
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/messages")
                    .header("Authorization", "Bearer $token")
                    .post(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body -> moshi.adapter(ChatMessageReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun uploadEncryptedVoiceBlob(
        conversationId: String,
        encryptedFile: File,
        mimeType: String,
        viewOnce: Boolean
    ): TelefamOutcome<VoiceBlobUploadReply> = withContext(Dispatchers.IO) {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("viewOnce", viewOnce.toString())
            .addFormDataPart("mimeType", mimeType)
            .addFormDataPart(
                "voice",
                encryptedFile.name,
                encryptedFile.asRequestBody("application/octet-stream".toMediaType())
            )
            .build()
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/voice")
                    .header("Authorization", "Bearer $token")
                    .post(multipart)
                    .build()
            },
            parser = { body -> moshi.adapter(VoiceBlobUploadReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun downloadVoiceBlobBytes(mediaUrl: String): TelefamOutcome<ByteArray> =
        withContext(Dispatchers.IO) {
            val resolved = resolveMediaAbsoluteUrl(mediaUrl) ?: return@withContext TelefamOutcome.MaskedError
            val token = getValidAccessToken() ?: return@withContext TelefamOutcome.MaskedError
            val req = Request.Builder()
                .url(resolved)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            try {
                client.newCall(req).execute().use { response ->
                    if (response.isSuccessful) {
                        val bytes = response.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            TelefamOutcome.Success(bytes)
                        } else {
                            TelefamOutcome.MaskedError
                        }
                    } else if (response.code == 429) {
                        TelefamOutcome.RateLimited(60L)
                    } else {
                        TelefamOutcome.MaskedError
                    }
                }
            } catch (t: Throwable) {
                TelefamErrorMapper.classifyNetworkExceptionVerified(context, t, client)
            }
        }

    suspend fun consumeViewOnceMessage(
        conversationId: String,
        messageId: String
    ): TelefamOutcome<ConsumeViewOnceReply> = withContext(Dispatchers.IO) {
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/messages/$messageId/consume")
                    .header("Authorization", "Bearer $token")
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
            },
            parser = { body -> moshi.adapter(ConsumeViewOnceReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun markChatRead(
        conversationId: String,
        upToSeq: Long
    ): TelefamOutcome<ChatReadAckReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(ChatReadAckPayload::class.java)
            .toJson(ChatReadAckPayload(upToSeq))
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/read")
                    .header("Authorization", "Bearer $token")
                    .post(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body -> moshi.adapter(ChatReadAckReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun patchChatSettings(
        conversationId: String,
        isMuted: Boolean? = null,
        disappearingTtlSec: Long? = null
    ): TelefamOutcome<ChatSettingsReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(ChatSettingsPatchPayload::class.java)
            .toJson(ChatSettingsPatchPayload(isMuted = isMuted, disappearingTtlSec = disappearingTtlSec))
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/settings")
                    .header("Authorization", "Bearer $token")
                    .patch(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body -> moshi.adapter(ChatSettingsReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun fetchSharedChatMedia(conversationId: String): TelefamOutcome<SharedChatMediaReply> =
        withContext(Dispatchers.IO) {
            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url("$baseUrl/v1/chats/$conversationId/shared-media")
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                },
                parser = { body -> moshi.adapter(SharedChatMediaReply::class.java).fromJson(body)!! }
            )
        }

    sealed class PinMessageCallResult {
        data class Success(val reply: PinMessagesReply) : PinMessageCallResult()
        data object MaxPinsReached : PinMessageCallResult()
        data object NoInternet : PinMessageCallResult()
        data class RateLimited(val retryAfterSeconds: Long) : PinMessageCallResult()
        data object MaskedError : PinMessageCallResult()
    }

    suspend fun reactToMessage(
        conversationId: String,
        messageId: String,
        emoji: String
    ): TelefamOutcome<ReactMessageReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(ReactMessagePayload::class.java)
            .toJson(ReactMessagePayload(emoji = emoji))
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/messages/$messageId/reaction")
                    .header("Authorization", "Bearer $token")
                    .put(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body -> moshi.adapter(ReactMessageReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun editMessage(
        conversationId: String,
        messageId: String,
        payload: EditMessagePayload
    ): TelefamOutcome<ChatMessageReply> = withContext(Dispatchers.IO) {
        val bodyBytes = moshi.adapter(EditMessagePayload::class.java)
            .toJson(payload)
            .toByteArray(StandardCharsets.UTF_8)
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/messages/$messageId")
                    .header("Authorization", "Bearer $token")
                    .patch(bodyBytes.toRequestBody(jsonMedia))
                    .build()
            },
            parser = { body -> moshi.adapter(ChatMessageReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun pinMessage(
        conversationId: String,
        messageId: String,
        replaceOldest: Boolean
    ): PinMessageCallResult = withContext(Dispatchers.IO) {
        val session = vault.readSession() ?: return@withContext PinMessageCallResult.MaskedError
        val nowSec = System.currentTimeMillis() / 1000L
        val activeToken = if (session.expiresAtEpochSec - nowSec <= 45L) {
            when (val refreshed = refreshSessionSingleFlight(session.refreshToken)) {
                is TelefamOutcome.Success -> refreshed.data.accessToken
                is TelefamOutcome.NoInternet -> return@withContext PinMessageCallResult.NoInternet
                is TelefamOutcome.RateLimited -> return@withContext PinMessageCallResult.RateLimited(refreshed.retryAfterSeconds)
                else -> return@withContext PinMessageCallResult.MaskedError
            }
        } else {
            session.accessToken
        }

        val bodyBytes = moshi.adapter(PinMessagePayload::class.java)
            .toJson(PinMessagePayload(replaceOldest = replaceOldest))
            .toByteArray(StandardCharsets.UTF_8)

        fun buildReq(tok: String): Request = Request.Builder()
            .url("$baseUrl/v1/chats/$conversationId/messages/$messageId/pin")
            .header("Authorization", "Bearer $tok")
            .post(bodyBytes.toRequestBody(jsonMedia))
            .build()

        suspend fun runPinCall(tok: String): Pair<Int?, PinMessageCallResult> {
            return try {
                client.newCall(buildReq(tok)).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val parsed = runCatching { moshi.adapter(PinMessagesReply::class.java).fromJson(rawBody) }.getOrNull()
                        if (parsed != null) {
                            response.code to PinMessageCallResult.Success(parsed)
                        } else {
                            response.code to PinMessageCallResult.MaskedError
                        }
                    } else {
                        val err = runCatching { moshi.adapter(MaskedErrorReply::class.java).fromJson(rawBody) }.getOrNull()
                        val res = when {
                            response.code == 409 && err?.actionCode == "PIN_LIMIT_REACHED" -> PinMessageCallResult.MaxPinsReached
                            response.code == 429 -> PinMessageCallResult.RateLimited((err?.retryAfterSeconds ?: 60L).coerceAtLeast(1L))
                            else -> PinMessageCallResult.MaskedError
                        }
                        response.code to res
                    }
                }
            } catch (t: Throwable) {
                val mapped = when (val classified = TelefamErrorMapper.classifyNetworkExceptionVerified(context, t, client)) {
                    is TelefamOutcome.NoInternet -> PinMessageCallResult.NoInternet
                    is TelefamOutcome.RateLimited -> PinMessageCallResult.RateLimited(classified.retryAfterSeconds)
                    else -> PinMessageCallResult.MaskedError
                }
                null to mapped
            }
        }

        val (status, result) = runPinCall(activeToken)
        if (status == 401) {
            val latest = vault.readSession() ?: return@withContext PinMessageCallResult.MaskedError
            return@withContext when (val refreshed = refreshSessionSingleFlight(latest.refreshToken)) {
                is TelefamOutcome.Success -> runPinCall(refreshed.data.accessToken).second
                is TelefamOutcome.NoInternet -> PinMessageCallResult.NoInternet
                is TelefamOutcome.RateLimited -> PinMessageCallResult.RateLimited(refreshed.retryAfterSeconds)
                else -> PinMessageCallResult.MaskedError
            }
        }
        result
    }

    suspend fun unpinMessage(
        conversationId: String,
        messageId: String
    ): TelefamOutcome<PinMessagesReply> = withContext(Dispatchers.IO) {
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/messages/$messageId/pin")
                    .header("Authorization", "Bearer $token")
                    .delete()
                    .build()
            },
            parser = { body -> moshi.adapter(PinMessagesReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun deleteMessage(
        conversationId: String,
        messageId: String,
        scope: String
    ): TelefamOutcome<DeleteMessageReply> = withContext(Dispatchers.IO) {
        val normalizedScope = if (scope.equals("everyone", ignoreCase = true)) "everyone" else "me"
        executeAuthenticatedWithAutoRefresh(
            requestBuilder = { token ->
                Request.Builder()
                    .url("$baseUrl/v1/chats/$conversationId/messages/$messageId?scope=$normalizedScope")
                    .header("Authorization", "Bearer $token")
                    .delete()
                    .build()
            },
            parser = { body -> moshi.adapter(DeleteMessageReply::class.java).fromJson(body)!! }
        )
    }

    suspend fun fetchStickerCatalog(tab: String, query: String = ""): TelefamOutcome<StickerCatalogReply> =
        withContext(Dispatchers.IO) {
            val parsedBase = "$baseUrl/v1/stickers/catalog".toHttpUrlOrNull()
                ?: return@withContext TelefamOutcome.MaskedError
            val builder = parsedBase.newBuilder().addQueryParameter("tab", tab)
            if (query.isNotBlank()) builder.addQueryParameter("q", query.trim())
            val finalUrl = builder.build()

            executeAuthenticatedWithAutoRefresh(
                requestBuilder = { token ->
                    Request.Builder()
                        .url(finalUrl)
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                },
                parser = { body -> moshi.adapter(StickerCatalogReply::class.java).fromJson(body)!! }
            )
        }

    suspend fun downloadStickerAssetBytes(remoteStickerUrl: String): ByteArray? = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext null
        val encoded = URLEncoder.encode(remoteStickerUrl, "UTF-8")
        val req = Request.Builder()
            .url("$baseUrl/v1/stickers/asset?url=$encoded")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.bytes() else null
            }
        }.getOrNull()
    }

    suspend fun openChatWebSocket(
        onEvent: (ChatWsServerEvent) -> Unit,
        onClosed: () -> Unit
    ): WebSocket? = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext null
        val wsUrl = when {
            baseUrl.startsWith("https://") -> "wss://${baseUrl.removePrefix("https://")}/v1/ws/chat"
            baseUrl.startsWith("http://") -> "ws://${baseUrl.removePrefix("http://")}/v1/ws/chat"
            else -> return@withContext null
        }
        val adapter = moshi.adapter(ChatWsServerEvent::class.java)
        val req = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $token")
            .build()
        wsClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = runCatching { adapter.fromJson(text) }.getOrNull()
                    if (event != null) onEvent(event)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onClosed()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onClosed()
                }
            }
        )
    }

    fun sendChatWsAction(ws: WebSocket?, payload: ChatWsClientPayload) {
        ws ?: return
        val json = moshi.adapter(ChatWsClientPayload::class.java).toJson(payload)
        ws.send(json)
    }

    private suspend fun <T> executeAuthenticatedWithAutoRefresh(
        requestBuilder: (String) -> Request,
        parser: (String) -> T
    ): TelefamOutcome<T> {
        val session = vault.readSession() ?: return TelefamOutcome.MaskedError
        val nowSec = System.currentTimeMillis() / 1000L

        val activeToken = if (session.expiresAtEpochSec - nowSec <= 45L) {
            when (val refreshed = refreshSessionSingleFlight(session.refreshToken)) {
                is TelefamOutcome.Success -> refreshed.data.accessToken
                is TelefamOutcome.NoInternet -> return TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> return TelefamOutcome.RateLimited(refreshed.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> return TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> return TelefamOutcome.MaskedError
            }
        } else {
            session.accessToken
        }

        val firstAttempt = executeWithStatusCapture(requestBuilder(activeToken), parser)
        if (firstAttempt.httpStatus == 401) {
            val latest = vault.readSession() ?: return TelefamOutcome.MaskedError
            return when (val refreshed = refreshSessionSingleFlight(latest.refreshToken)) {
                is TelefamOutcome.Success -> executeWithStatusCapture(requestBuilder(refreshed.data.accessToken), parser).outcome
                is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(refreshed.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
            }
        }
        return firstAttempt.outcome
    }

    suspend fun fetchProfileWithAutoRefresh(): TelefamOutcome<UserProfileReply> = withContext(Dispatchers.IO) {
        val session = vault.readSession() ?: return@withContext TelefamOutcome.MaskedError
        val nowSec = System.currentTimeMillis() / 1000L

        val activeToken = if (session.expiresAtEpochSec - nowSec <= 45L) {
            when (val refreshed = refreshSessionSingleFlight(session.refreshToken)) {
                is TelefamOutcome.Success -> refreshed.data.accessToken
                is TelefamOutcome.NoInternet -> return@withContext TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> return@withContext TelefamOutcome.RateLimited(refreshed.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> return@withContext TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> return@withContext TelefamOutcome.MaskedError
            }
        } else {
            session.accessToken
        }

        val firstAttempt = getAuthenticated("/v1/profile/me", activeToken) { body ->
            moshi.adapter(UserProfileReply::class.java).fromJson(body)!!
        }

        if (firstAttempt is TelefamOutcome.MaskedError) {
            val latestSession = vault.readSession() ?: return@withContext TelefamOutcome.MaskedError
            return@withContext when (val refreshed = refreshSessionSingleFlight(latestSession.refreshToken)) {
                is TelefamOutcome.Success -> getAuthenticated("/v1/profile/me", refreshed.data.accessToken) { body ->
                    moshi.adapter(UserProfileReply::class.java).fromJson(body)!!
                }
                is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(refreshed.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
            }
        }
        firstAttempt
    }

    private suspend fun getValidAccessToken(): String? {
        val session = vault.readSession() ?: return null
        val nowSec = System.currentTimeMillis() / 1000L
        return if (session.expiresAtEpochSec - nowSec <= 45L) {
            when (val refreshed = refreshSessionSingleFlight(session.refreshToken)) {
                is TelefamOutcome.Success -> refreshed.data.accessToken
                else -> null
            }
        } else {
            session.accessToken
        }
    }

    suspend fun refreshSessionSingleFlight(currentRefreshToken: String): TelefamOutcome<AuthSessionReply> =
        refreshMutex.withLock {
            withContext(Dispatchers.IO) {
                val latest = vault.readSession()
                if (latest != null && latest.refreshToken != currentRefreshToken && latest.expiresAtEpochSec > (System.currentTimeMillis() / 1000L + 60L)) {
                    return@withContext TelefamOutcome.Success(
                        AuthSessionReply(
                            accessToken = latest.accessToken,
                            refreshToken = latest.refreshToken,
                            expiresInSeconds = (latest.expiresAtEpochSec - System.currentTimeMillis() / 1000L).coerceAtLeast(60L),
                            user = UserProfileReply(
                                id = latest.userId,
                                displayName = latest.displayName,
                                username = latest.username,
                                bio = latest.bio,
                                dateOfBirth = latest.dateOfBirth,
                                gender = latest.gender,
                                countryIso = latest.countryIso,
                                phoneMasked = latest.phoneMasked,
                                authProvider = latest.authProvider,
                                phoneVerified = latest.phoneVerified,
                                avatarUrl = latest.avatarUrl,
                                backgroundPhotos = latest.backgroundPhotos,
                                requiresPhoneStepUp = latest.requiresPhoneStepUp,
                                isVerified = latest.isVerified,
                                riskStatus = latest.riskStatus,
                                syncVersion = latest.syncVersion,
                                updatedAtEpochMs = latest.lastSyncedEpochMs,
                                followersCount = latest.followersCount,
                                followingCount = latest.followingCount,
                                subscribersCount = latest.subscribersCount
                            ),
                            riskStatus = latest.riskStatus
                        )
                    )
                }

                val payload = RefreshTokenPayload(
                    refreshToken = currentRefreshToken,
                    deviceId = vault.getOrCreateDeviceId()
                )
                val bodyJson = moshi.adapter(RefreshTokenPayload::class.java).toJson(payload)
                val outcome = postUnsigned("/v1/auth/refresh", bodyJson) { body ->
                    moshi.adapter(AuthSessionReply::class.java).fromJson(body)!!
                }
                if (outcome is TelefamOutcome.Success) {
                    persistSessionReply(outcome.data)
                }
                outcome
            }
        }

    suspend fun logoutRemote(accessToken: String) = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/v1/auth/logout")
                .header("Authorization", "Bearer $accessToken")
                .post(ByteArray(0).toRequestBody(null))
                .build()
            client.newCall(req).execute().close()
        }
    }

    fun persistSessionReply(reply: AuthSessionReply) {
        val nowSec = System.currentTimeMillis() / 1000L
        val existing = vault.readSession()
        vault.saveSession(
            VaultSessionState(
                accessToken = reply.accessToken,
                refreshToken = reply.refreshToken,
                expiresAtEpochSec = nowSec + reply.expiresInSeconds,
                userId = reply.user.id,
                displayName = reply.user.displayName,
                username = reply.user.username,
                bio = reply.user.bio,
                dateOfBirth = reply.user.dateOfBirth,
                gender = reply.user.gender,
                countryIso = reply.user.countryIso ?: existing?.countryIso,
                phoneMasked = reply.user.phoneMasked,
                authProvider = reply.user.authProvider,
                phoneVerified = reply.user.phoneVerified,
                avatarUrl = resolveMediaAbsoluteUrl(reply.user.avatarUrl),
                localAvatarPath = existing?.localAvatarPath,
                backgroundPhotos = reply.user.backgroundPhotos.mapNotNull { resolveMediaAbsoluteUrl(it) },
                localBackgroundPaths = existing?.localBackgroundPaths ?: emptyList(),
                requiresPhoneStepUp = reply.user.requiresPhoneStepUp,
                isVerified = reply.user.isVerified,
                riskStatus = reply.riskStatus,
                syncVersion = reply.user.syncVersion,
                lastSyncedEpochMs = System.currentTimeMillis(),
                deviceId = vault.getOrCreateDeviceId(),
                followersCount = reply.user.followersCount,
                followingCount = reply.user.followingCount,
                subscribersCount = reply.user.subscribersCount
            )
        )
    }

    private suspend fun <T> postSigned(path: String, jsonBody: String, parser: (String) -> T): TelefamOutcome<T> {
        val bodyBytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
        val pop = keystoreManager.signRequest("POST", path, bodyBytes)
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("X-Telefam-Timestamp", pop.timestampSec)
            .header("X-Telefam-Nonce", pop.nonce)
            .header("X-Telefam-Signature", pop.signatureB64)
            .post(bodyBytes.toRequestBody(jsonMedia))
            .build()
        return executeWithVerifiedErrorHandling(request, parser)
    }

    private suspend fun <T> postUnsigned(path: String, jsonBody: String, parser: (String) -> T): TelefamOutcome<T> {
        val bodyBytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
        val request = Request.Builder()
            .url("$baseUrl$path")
            .post(bodyBytes.toRequestBody(jsonMedia))
            .build()
        return executeWithVerifiedErrorHandling(request, parser)
    }

    private suspend fun <T> getAuthenticated(path: String, bearerToken: String, parser: (String) -> T): TelefamOutcome<T> {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $bearerToken")
            .get()
            .build()
        return executeWithVerifiedErrorHandling(request, parser)
    }

    private data class HttpOutcome<T>(
        val outcome: TelefamOutcome<T>,
        val httpStatus: Int?
    )

    private suspend fun <T> executeWithStatusCapture(request: Request, parser: (String) -> T): HttpOutcome<T> {
        return try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    return try {
                        HttpOutcome(TelefamOutcome.Success(parser(rawBody)), response.code)
                    } catch (_: Exception) {
                        HttpOutcome(TelefamOutcome.MaskedError, response.code)
                    }
                }
                val err = runCatching { moshi.adapter(MaskedErrorReply::class.java).fromJson(rawBody) }.getOrNull()
                val mapped = when {
                    response.code == 403 && err?.actionCode == "STEP_UP_PHONE_REQUIRED" -> TelefamOutcome.StepUpPhoneRequired
                    response.code == 429 -> TelefamOutcome.RateLimited((err?.retryAfterSeconds ?: 60L).coerceAtLeast(1L))
                    else -> TelefamOutcome.MaskedError
                }
                HttpOutcome(mapped, response.code)
            }
        } catch (t: Throwable) {
            HttpOutcome(TelefamErrorMapper.classifyNetworkExceptionVerified(context, t, client), null)
        }
    }

    private suspend fun <T> executeWithVerifiedErrorHandling(request: Request, parser: (String) -> T): TelefamOutcome<T> {
        return try {
            executeRequest(request, parser)
        } catch (t: Throwable) {
            TelefamErrorMapper.classifyNetworkExceptionVerified(context, t, client)
        }
    }

    private fun <T> executeRequest(request: Request, parser: (String) -> T): TelefamOutcome<T> {
        client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (response.isSuccessful) {
                return try {
                    TelefamOutcome.Success(parser(rawBody))
                } catch (_: Exception) {
                    TelefamOutcome.MaskedError
                }
            }
            val err = runCatching { moshi.adapter(MaskedErrorReply::class.java).fromJson(rawBody) }.getOrNull()
            if (response.code == 403 && err?.actionCode == "STEP_UP_PHONE_REQUIRED") {
                return TelefamOutcome.StepUpPhoneRequired
            }
            if (response.code == 429) {
                return TelefamOutcome.RateLimited((err?.retryAfterSeconds ?: 60L).coerceAtLeast(1L))
            }
            return TelefamOutcome.MaskedError
        }
    }
}
