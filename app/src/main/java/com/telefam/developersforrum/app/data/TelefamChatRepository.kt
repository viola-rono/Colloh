package com.telefam.developersforrum.app.data

import android.content.Context
import android.util.Base64
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.local.CachedChatMessageEntity
import com.telefam.developersforrum.app.data.local.CachedConversationEntity
import com.telefam.developersforrum.app.data.local.CachedPinnedMessageEntity
import com.telefam.developersforrum.app.data.local.CachedStickerEntity
import com.telefam.developersforrum.app.data.local.ChatActionType
import com.telefam.developersforrum.app.data.local.ChatDao
import com.telefam.developersforrum.app.data.local.ChatMessageSyncState
import com.telefam.developersforrum.app.data.local.PendingChatActionEntity
import com.telefam.developersforrum.app.data.local.PendingChatOutboxEntity
import com.telefam.developersforrum.app.security.SignalE2eeManager
import com.telefam.developersforrum.app.security.TinkEncryptedVault
import com.telefam.developersforrum.app.security.VoiceKeyEnvelopePayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.WebSocket
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

data class ChatConversationItem(
    val conversationId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val peerCustomNickname: String?,
    val peerUsername: String,
    val peerAvatarUrl: String?,
    val peerIsOnline: Boolean,
    val peerLastSeenEpochMs: Long,
    val peerIdentityKeyB64: String?,
    val lastSnippet: String,
    val lastMessageType: String?,
    val lastMessageSenderId: String?,
    val lastMessageAtEpochMs: Long,
    val lastMessageSeq: Long,
    val lastMessageRead: Boolean,
    val lastMessageQueued: Boolean,
    val lastMessageViewOnce: Boolean,
    val unreadCount: Int,
    val isMuted: Boolean,
    val disappearingTtlSec: Long,
    val isBlockedByViewer: Boolean,
    val hasBlockedViewer: Boolean
) {
    val visibleName: String get() = peerCustomNickname?.takeIf { it.isNotBlank() } ?: peerDisplayName
}

data class MessageReactionItem(
    val emoji: String,
    val userId: String,
    val updatedAtEpochMs: Long
)

data class PinnedMessageItem(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val seq: Long,
    val envelopeType: String,
    val snippet: String,
    val pinnedBy: String,
    val pinnedAtEpochMs: Long
)

data class ChatMessageItem(
    val id: String,
    val conversationId: String,
    val clientMessageId: String,
    val senderId: String,
    val recipientUserId: String,
    val seq: Long,
    val envelopeType: String,
    val plaintext: String,
    val mediaUrl: String?,
    val localMediaPath: String?,
    val mediaMime: String?,
    val stickerId: String?,
    val stickerTitle: String?,
    val durationMs: Int,
    val waveform: List<Int>,
    val viewOnce: Boolean,
    val viewOnceConsumed: Boolean,
    val syncState: String,
    val replyToMessageId: String? = null,
    val forwardedFromName: String? = null,
    val editedAtEpochMs: Long? = null,
    val reactions: List<MessageReactionItem> = emptyList(),
    val isPinned: Boolean = false,
    val expiresAtEpochMs: Long?,
    val createdAtEpochMs: Long
)

data class StickerCatalogUiItem(
    val id: String,
    val tab: String,
    val title: String,
    val remoteUrl: String,
    val previewUrl: String?,
    val localFilePath: String?,
    val mimeType: String,
    val isGreetingCandidate: Boolean
)

class TelefamChatRepository(
    private val appContext: Context,
    private val apiClient: TelefamApiClient,
    private val vault: TinkEncryptedVault,
    private val chatDao: ChatDao,
    private val signalE2eeManager: SignalE2eeManager
) {
    private val moshi = Moshi.Builder().build()
    private val voiceMetaAdapter = moshi.adapter(VoiceKeyEnvelopePayload::class.java)
    private val reactionListType = Types.newParameterizedType(List::class.java, MessageReactionReply::class.java)
    private val reactionListAdapter = moshi.adapter<List<MessageReactionReply>>(reactionListType)
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var wsJob: Job? = null
    private var activeWebSocket: WebSocket? = null
    private var lastTypingSentMs: Long = 0L

    private val _typingByConversation = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val typingByConversation: StateFlow<Map<String, Boolean>> = _typingByConversation.asStateFlow()

    private val _wsConnected = MutableStateFlow(false)
    val wsConnected: StateFlow<Boolean> = _wsConnected.asStateFlow()

    private val _vaporizingMessageIds = MutableStateFlow<Set<String>>(emptySet())
    val vaporizingMessageIds: StateFlow<Set<String>> = _vaporizingMessageIds.asStateFlow()

    private fun currentScopeOrNull(): Triple<String, String, String>? {
        val session = vault.readSession() ?: return null
        if (session.userId.isBlank()) return null
        val deviceId = vault.getOrCreateDeviceId()
        val scope = signalE2eeManager.accountScopeHash(session.userId, deviceId)
        return Triple(session.userId, deviceId, scope)
    }

    fun currentScopeHash(): String? = currentScopeOrNull()?.third

    fun observeConversations(query: String): Flow<List<ChatConversationItem>> {
        val scope = currentScopeHash() ?: return flowOf(emptyList())
        return chatDao.observeConversations(scope, query.trim()).map { list ->
            list.map { entity -> entity.toUiModel() }
        }.distinctUntilChanged()
    }

    fun observeTotalUnread(): Flow<Int> {
        val scope = currentScopeHash() ?: return flowOf(0)
        return chatDao.observeTotalUnread(scope).distinctUntilChanged()
    }

    fun observeMessages(conversationId: String): Flow<List<ChatMessageItem>> {
        val scope = currentScopeHash() ?: return flowOf(emptyList())
        return chatDao.observeMessages(scope, conversationId).map { list ->
            val now = System.currentTimeMillis()
            list.filter { it.expiresAtEpochMs == null || it.expiresAtEpochMs > now }
                .map { it.toUiModel() }
        }.distinctUntilChanged()
    }

    fun observePinnedMessages(conversationId: String): Flow<List<PinnedMessageItem>> {
        val scope = currentScopeHash() ?: return flowOf(emptyList())
        return chatDao.observePinnedMessages(scope, conversationId).map { list ->
            list.map { pin ->
                PinnedMessageItem(
                    messageId = pin.messageId,
                    conversationId = pin.conversationId,
                    senderId = pin.senderId,
                    seq = pin.seq,
                    envelopeType = pin.envelopeType,
                    snippet = vault.decryptPayloadString(pin.encryptedSnippet).orEmpty().ifBlank { pin.envelopeType },
                    pinnedBy = pin.pinnedBy,
                    pinnedAtEpochMs = pin.pinnedAtEpochMs
                )
            }
        }.distinctUntilChanged()
    }

    suspend fun ensureE2eeReadyAndPublishBundle() = withContext(Dispatchers.IO) {
        val (userId, deviceId, _) = currentScopeOrNull() ?: return@withContext
        signalE2eeManager.ensureInitialized(userId, deviceId)
        if (apiClient.verifyReachability() == ReachabilityStatus.SERVER_REACHABLE) {
            val payload = signalE2eeManager.buildPublishBundlePayload(userId, deviceId)
            apiClient.publishPreKeyBundle(payload)
        }
    }

    suspend fun hasLocalPinBackup(): Boolean = withContext(Dispatchers.IO) {
        val (userId, deviceId, _) = currentScopeOrNull() ?: return@withContext false
        signalE2eeManager.ensureInitialized(userId, deviceId).hasConfiguredPinBackup
    }

    suspend fun setupPinKeyBackup(pin: String): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        if (pin.trim().length < 6) return@withContext TelefamOutcome.MaskedError
        val (userId, deviceId, _) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val (blob, salt) = signalE2eeManager.createPinBackupEnvelope(userId, deviceId, pin.trim())
        when (val res = apiClient.upsertKeyBackup(UpsertKeyBackupPayload(blob, salt, 200_000, 1))) {
            is TelefamOutcome.Success -> TelefamOutcome.Success(true)
            is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun checkServerBackupExists(): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        when (val res = apiClient.attemptRecoverKeyBackup(null)) {
            is TelefamOutcome.Success -> TelefamOutcome.Success(res.data.exists)
            is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun recoverPinKeyBackup(pin: String): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (userId, deviceId, _) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val envelope = when (val res = apiClient.attemptRecoverKeyBackup(null)) {
            is TelefamOutcome.Success -> res.data
            is TelefamOutcome.NoInternet -> return@withContext TelefamOutcome.NoInternet
            is TelefamOutcome.RateLimited -> return@withContext TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> return@withContext TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> return@withContext TelefamOutcome.MaskedError
        }
        val blob = envelope.encryptedBlobB64
        val salt = envelope.saltB64
        if (!envelope.exists || blob.isNullOrBlank() || salt.isNullOrBlank()) {
            return@withContext TelefamOutcome.MaskedError
        }
        val ok = signalE2eeManager.restoreFromPinBackup(userId, deviceId, pin.trim(), blob, salt, envelope.kdfIterations)
        apiClient.attemptRecoverKeyBackup(success = ok)
        if (ok) {
            val bundle = signalE2eeManager.buildPublishBundlePayload(userId, deviceId)
            apiClient.publishPreKeyBundle(bundle)
            TelefamOutcome.Success(true)
        } else {
            TelefamOutcome.MaskedError
        }
    }

    fun exportLinkedDeviceCode(pairingSecret: String): String? {
        val (userId, deviceId, _) = currentScopeOrNull() ?: return null
        if (pairingSecret.trim().length < 6) return null
        return signalE2eeManager.exportLinkedDeviceTransferCode(userId, deviceId, pairingSecret.trim())
    }

    suspend fun importLinkedDeviceCode(code: String, pairingSecret: String): Boolean = withContext(Dispatchers.IO) {
        val (userId, deviceId, _) = currentScopeOrNull() ?: return@withContext false
        val ok = signalE2eeManager.importLinkedDeviceTransferCode(userId, deviceId, code, pairingSecret.trim())
        if (ok && apiClient.verifyReachability() == ReachabilityStatus.SERVER_REACHABLE) {
            apiClient.publishPreKeyBundle(signalE2eeManager.buildPublishBundlePayload(userId, deviceId))
        }
        ok
    }

    fun computeSafetyNumberForPeer(peerUserId: String, remoteIdentityB64: String?): String? {
        if (remoteIdentityB64.isNullOrBlank()) return null
        val (userId, deviceId, _) = currentScopeOrNull() ?: return null
        return signalE2eeManager.computeSafetyNumber(userId, deviceId, peerUserId, remoteIdentityB64)
    }

    suspend fun refreshChats(
        query: String = "",
        beforeEpochMs: Long = 0L,
        limit: Int = 25
    ): TelefamOutcome<ChatsPageReply> = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        chatDao.purgeExpiredMessages(System.currentTimeMillis())
        when (val res = apiClient.fetchChats(query, beforeEpochMs, limit)) {
            is TelefamOutcome.Success -> {
                val entities = res.data.items.map { item ->
                    val existingConv = chatDao.getConversation(item.conversationId, scopeHash)
                    val snippet = resolveAndCacheSummarySnippet(
                        myUserId = myUserId,
                        deviceId = deviceId,
                        scopeHash = scopeHash,
                        item = item,
                        existingConv = existingConv
                    )
                    CachedConversationEntity(
                        conversationId = item.conversationId,
                        ownerScopeHash = scopeHash,
                        kind = item.kind,
                        peerUserId = item.peerUserId,
                        peerDisplayName = item.peerDisplayName,
                        peerCustomNickname = item.peerCustomNickname,
                        peerUsername = item.peerUsername,
                        peerAvatarUrl = item.peerAvatarUrl,
                        peerIsOnline = item.peerIsOnline,
                        peerLastSeenEpochMs = item.peerLastSeenEpochMs,
                        peerIdentityKeyB64 = item.peerIdentityKeyB64 ?: existingConv?.peerIdentityKeyB64,
                        encryptedLastSnippet = vault.encryptPayloadString(snippet),
                        lastMessageType = item.lastMessageType ?: existingConv?.lastMessageType,
                        lastMessageSenderId = item.lastMessageSenderId ?: existingConv?.lastMessageSenderId,
                        lastMessageAtEpochMs = maxOf(item.lastMessageAtEpochMs, existingConv?.lastMessageAtEpochMs ?: 0L),
                        lastMessageSeq = maxOf(item.lastMessageSeq, existingConv?.lastMessageSeq ?: 0L),
                        lastMessageRead = item.lastMessageRead,
                        lastMessageQueued = existingConv?.lastMessageQueued == true && item.lastMessageSeq < (existingConv.lastMessageSeq),
                        lastMessageViewOnce = item.lastMessageViewOnce,
                        unreadCount = item.unreadCount,
                        isMuted = item.isMuted,
                        disappearingTtlSec = item.disappearingTtlSec,
                        isBlockedByViewer = item.isBlockedByViewer,
                        hasBlockedViewer = item.hasBlockedViewer
                    )
                }
                if (entities.isNotEmpty()) {
                    chatDao.upsertConversations(entities)
                }
                res
            }
            else -> res
        }
    }

    suspend fun openDirectChat(targetUserId: String): TelefamOutcome<ChatConversationItem> =
        withContext(Dispatchers.IO) {
            val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
            when (val res = apiClient.openDirectChat(targetUserId)) {
                is TelefamOutcome.Success -> {
                    val reply = res.data
                    val existing = chatDao.getConversation(reply.conversationId, scopeHash)
                    val entity = CachedConversationEntity(
                        conversationId = reply.conversationId,
                        ownerScopeHash = scopeHash,
                        kind = "DIRECT",
                        peerUserId = reply.peerUserId,
                        peerDisplayName = reply.peerDisplayName,
                        peerCustomNickname = reply.peerCustomNickname,
                        peerUsername = reply.peerUsername,
                        peerAvatarUrl = reply.peerAvatarUrl,
                        peerIsOnline = reply.peerIsOnline,
                        peerLastSeenEpochMs = reply.peerLastSeenEpochMs,
                        peerIdentityKeyB64 = reply.peerIdentityKeyB64 ?: existing?.peerIdentityKeyB64,
                        encryptedLastSnippet = existing?.encryptedLastSnippet ?: vault.encryptPayloadString(""),
                        lastMessageType = existing?.lastMessageType,
                        lastMessageSenderId = existing?.lastMessageSenderId,
                        lastMessageAtEpochMs = existing?.lastMessageAtEpochMs ?: 0L,
                        lastMessageSeq = existing?.lastMessageSeq ?: 0L,
                        lastMessageRead = existing?.lastMessageRead ?: false,
                        lastMessageQueued = existing?.lastMessageQueued ?: false,
                        lastMessageViewOnce = existing?.lastMessageViewOnce ?: false,
                        unreadCount = reply.unreadCount,
                        isMuted = reply.isMuted,
                        disappearingTtlSec = reply.disappearingTtlSec,
                        isBlockedByViewer = reply.isBlockedByViewer,
                        hasBlockedViewer = reply.hasBlockedViewer
                    )
                    chatDao.upsertConversation(entity)
                    syncPinnedMessages(myUserId, deviceId, scopeHash, reply.conversationId, reply.pinnedMessages)
                    TelefamOutcome.Success(entity.toUiModel())
                }
                is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
            }
        }

    suspend fun getCachedConversation(conversationId: String): ChatConversationItem? =
        withContext(Dispatchers.IO) {
            val scopeHash = currentScopeHash() ?: return@withContext null
            chatDao.getConversation(conversationId, scopeHash)?.toUiModel()
        }

    suspend fun loadMessages(
        conversationId: String,
        beforeSeq: Long = 0L,
        limit: Int = 30
    ): TelefamOutcome<ChatMessagesPageReply> = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        chatDao.purgeExpiredMessages(System.currentTimeMillis())
        when (val res = apiClient.fetchChatMessages(conversationId, beforeSeq, limit)) {
            is TelefamOutcome.Success -> {
                val entities = res.data.items.map { msg ->
                    mapAndDecryptReply(myUserId, deviceId, scopeHash, msg)
                }
                if (entities.isNotEmpty()) {
                    chatDao.upsertMessages(entities)
                }
                if (beforeSeq == 0L) {
                    syncPinnedMessages(myUserId, deviceId, scopeHash, conversationId, res.data.pinnedMessages)
                }
                val maxSeq = res.data.items.maxOfOrNull { it.seq } ?: 0L
                if (maxSeq > 0L && beforeSeq == 0L) {
                    markConversationRead(conversationId, maxSeq)
                }
                res
            }
            else -> res
        }
    }

    suspend fun markConversationRead(conversationId: String, upToSeq: Long) = withContext(Dispatchers.IO) {
        val scopeHash = currentScopeHash() ?: return@withContext
        chatDao.clearConversationUnread(conversationId, scopeHash)
        if (upToSeq > 0L) {
            chatDao.markMessagesReadUpTo(scopeHash, conversationId, upToSeq)
            apiClient.sendChatWsAction(
                activeWebSocket,
                ChatWsClientPayload(action = "READ", conversationId = conversationId, upToSeq = upToSeq)
            )
            apiClient.markChatRead(conversationId, upToSeq)
        }
    }

    suspend fun sendTextOrStickerMessage(
        conversationId: String,
        peerUserId: String,
        envelopeType: String,
        rawText: String,
        stickerItem: StickerCatalogUiItem? = null,
        replyToMessageId: String? = null,
        forwardedFromName: String? = null
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val sanitized = if (envelopeType == "TEXT") {
            NativeCoreEngine.sanitizeChatMessage(rawText).orEmpty()
        } else {
            stickerItem?.title ?: rawText.trim()
        }
        if (envelopeType == "TEXT" && sanitized.isBlank()) return@withContext TelefamOutcome.MaskedError

        val conv = chatDao.getConversation(conversationId, scopeHash)
        if (conv?.isBlockedByViewer == true || conv?.hasBlockedViewer == true) {
            return@withContext TelefamOutcome.MaskedError
        }

        val safeReplyId = replyToMessageId?.takeIf { it.isNotBlank() }
        val safeForward = NativeCoreEngine.sanitizeForwardLabel(forwardedFromName)
        val clientMsgId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val encPlain = vault.encryptPayloadString(sanitized)
        val ttlMs = (conv?.disappearingTtlSec ?: 0L).let { if (it > 0L) now + it * 1000L else null }

        val tempEntity = CachedChatMessageEntity(
            id = clientMsgId,
            ownerScopeHash = scopeHash,
            conversationId = conversationId,
            clientMessageId = clientMsgId,
            senderId = myUserId,
            senderDeviceId = deviceId,
            recipientUserId = peerUserId,
            seq = 0L,
            envelopeType = envelopeType,
            encryptedPlaintext = encPlain,
            mediaUrl = stickerItem?.remoteUrl,
            localMediaPath = stickerItem?.localFilePath,
            mediaMime = stickerItem?.mimeType,
            stickerId = stickerItem?.id,
            stickerTitle = stickerItem?.title,
            syncState = ChatMessageSyncState.QUEUED,
            replyToMessageId = safeReplyId,
            forwardedFromName = safeForward,
            expiresAtEpochMs = ttlMs,
            createdAtEpochMs = now
        )
        chatDao.upsertMessage(tempEntity)
        updateConversationTail(scopeHash, conversationId, sanitized, envelopeType, myUserId, now, queued = true, viewOnce = false)

        val outbox = PendingChatOutboxEntity(
            clientMessageId = clientMsgId,
            ownerScopeHash = scopeHash,
            conversationId = conversationId,
            peerUserId = peerUserId,
            envelopeType = envelopeType,
            encryptedPlaintext = encPlain,
            mediaUrl = stickerItem?.remoteUrl,
            mediaMime = stickerItem?.mimeType,
            stickerId = stickerItem?.id,
            stickerTitle = stickerItem?.title,
            replyToMessageId = safeReplyId,
            forwardedFromName = safeForward,
            createdAtEpochMs = now
        )
        chatDao.enqueueOutbox(outbox)
        deliverOutboxImmediatelyOrSchedule(myUserId, deviceId, scopeHash, outbox, sanitized)
    }

    suspend fun sendVoiceMessage(
        conversationId: String,
        peerUserId: String,
        audioFile: File,
        durationMs: Int,
        waveform: List<Int>,
        viewOnce: Boolean,
        replyToMessageId: String? = null,
        forwardedFromName: String? = null
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        if (!audioFile.exists() || audioFile.length() <= 0L) return@withContext TelefamOutcome.MaskedError
        val conv = chatDao.getConversation(conversationId, scopeHash)
        if (conv?.isBlockedByViewer == true || conv?.hasBlockedViewer == true) {
            return@withContext TelefamOutcome.MaskedError
        }

        val safeReplyId = replyToMessageId?.takeIf { it.isNotBlank() }
        val safeForward = NativeCoreEngine.sanitizeForwardLabel(forwardedFromName)

        // Move into persistent scoped voice directory so background worker can retry offline
        val voiceDir = File(appContext.filesDir, "telefam_voice/$scopeHash").apply { mkdirs() }
        val clientMsgId = UUID.randomUUID().toString()
        val storedFile = File(voiceDir, "$clientMsgId.m4a")
        audioFile.copyTo(storedFile, overwrite = true)

        val now = System.currentTimeMillis()
        val encPlain = vault.encryptPayloadString(if (viewOnce) "View-once voice" else "Voice message")
        val waveformCsv = waveform.joinToString(",")
        val ttlMs = (conv?.disappearingTtlSec ?: 0L).let { if (it > 0L) now + it * 1000L else null }

        chatDao.upsertMessage(
            CachedChatMessageEntity(
                id = clientMsgId,
                ownerScopeHash = scopeHash,
                conversationId = conversationId,
                clientMessageId = clientMsgId,
                senderId = myUserId,
                senderDeviceId = deviceId,
                recipientUserId = peerUserId,
                seq = 0L,
                envelopeType = "VOICE",
                encryptedPlaintext = encPlain,
                localMediaPath = storedFile.absolutePath,
                mediaMime = "audio/mp4",
                durationMs = durationMs,
                waveformCsv = waveformCsv,
                viewOnce = viewOnce,
                viewOnceConsumed = false,
                syncState = ChatMessageSyncState.QUEUED,
                replyToMessageId = safeReplyId,
                forwardedFromName = safeForward,
                expiresAtEpochMs = ttlMs,
                createdAtEpochMs = now
            )
        )
        updateConversationTail(scopeHash, conversationId, "Voice message", "VOICE", myUserId, now, queued = true, viewOnce = viewOnce)

        val outbox = PendingChatOutboxEntity(
            clientMessageId = clientMsgId,
            ownerScopeHash = scopeHash,
            conversationId = conversationId,
            peerUserId = peerUserId,
            envelopeType = "VOICE",
            encryptedPlaintext = encPlain,
            localAudioPath = storedFile.absolutePath,
            mediaMime = "audio/mp4",
            durationMs = durationMs,
            waveformCsv = waveformCsv,
            viewOnce = viewOnce,
            replyToMessageId = safeReplyId,
            forwardedFromName = safeForward,
            createdAtEpochMs = now
        )
        chatDao.enqueueOutbox(outbox)
        deliverVoiceOutboxOrSchedule(myUserId, deviceId, scopeHash, outbox, storedFile)
    }

    suspend fun forwardMessageToChat(
        targetConversationId: String,
        targetPeerUserId: String,
        sourceMessage: ChatMessageItem,
        originalAuthorName: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        if (sourceMessage.viewOnce) return@withContext TelefamOutcome.MaskedError
        val label = NativeCoreEngine.sanitizeForwardLabel(sourceMessage.forwardedFromName ?: originalAuthorName)
            ?: "Telefam"
        when (sourceMessage.envelopeType.uppercase()) {
            "TEXT" -> sendTextOrStickerMessage(
                conversationId = targetConversationId,
                peerUserId = targetPeerUserId,
                envelopeType = "TEXT",
                rawText = sourceMessage.plaintext,
                replyToMessageId = null,
                forwardedFromName = label
            )
            "GIF", "STICKER", "CLIP" -> {
                val url = sourceMessage.mediaUrl ?: return@withContext TelefamOutcome.MaskedError
                val sticker = StickerCatalogUiItem(
                    id = sourceMessage.stickerId ?: sourceMessage.id,
                    tab = sourceMessage.envelopeType.uppercase() + "S",
                    title = sourceMessage.stickerTitle ?: sourceMessage.envelopeType,
                    remoteUrl = url,
                    previewUrl = url,
                    localFilePath = sourceMessage.localMediaPath,
                    mimeType = sourceMessage.mediaMime ?: "image/webp",
                    isGreetingCandidate = false
                )
                sendTextOrStickerMessage(
                    conversationId = targetConversationId,
                    peerUserId = targetPeerUserId,
                    envelopeType = sourceMessage.envelopeType.uppercase(),
                    rawText = sticker.title,
                    stickerItem = sticker,
                    replyToMessageId = null,
                    forwardedFromName = label
                )
            }
            "VOICE" -> {
                val localFile = when (val res = prepareVoiceFileForPlayback(sourceMessage)) {
                    is TelefamOutcome.Success -> res.data
                    else -> return@withContext TelefamOutcome.MaskedError
                }
                sendVoiceMessage(
                    conversationId = targetConversationId,
                    peerUserId = targetPeerUserId,
                    audioFile = localFile,
                    durationMs = sourceMessage.durationMs,
                    waveform = sourceMessage.waveform,
                    viewOnce = false,
                    replyToMessageId = null,
                    forwardedFromName = label
                )
            }
            else -> TelefamOutcome.MaskedError
        }
    }

    suspend fun forwardMessageToUser(
        targetUserId: String,
        sourceMessage: ChatMessageItem,
        originalAuthorName: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        when (val opened = openDirectChat(targetUserId)) {
            is TelefamOutcome.Success -> forwardMessageToChat(
                targetConversationId = opened.data.conversationId,
                targetPeerUserId = opened.data.peerUserId,
                sourceMessage = sourceMessage,
                originalAuthorName = originalAuthorName
            )
            is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(opened.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun reactToMessage(
        conversationId: String,
        peerUserId: String,
        messageId: String,
        emoji: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (myUserId, _, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val safeEmoji = NativeCoreEngine.sanitizeEmojiReaction(emoji) ?: return@withContext TelefamOutcome.MaskedError
        val existingMsg = chatDao.getMessageById(messageId, scopeHash) ?: return@withContext TelefamOutcome.MaskedError

        val currentReactions = parseReactions(existingMsg.reactionsJson).toMutableList()
        val mineIdx = currentReactions.indexOfFirst { it.userId == myUserId }
        val now = System.currentTimeMillis()
        if (mineIdx >= 0 && currentReactions[mineIdx].emoji == safeEmoji) {
            currentReactions.removeAt(mineIdx)
        } else {
            if (mineIdx >= 0) currentReactions.removeAt(mineIdx)
            currentReactions += MessageReactionReply(emoji = safeEmoji, userId = myUserId, updatedAtEpochMs = now)
        }
        chatDao.updateMessageReactions(scopeHash, messageId, serializeReactions(currentReactions))

        if (existingMsg.seq <= 0L) {
            return@withContext TelefamOutcome.Success(true)
        }

        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.REACT, safeEmoji)
            return@withContext TelefamOutcome.NoInternet
        }

        when (val res = apiClient.reactToMessage(conversationId, messageId, safeEmoji)) {
            is TelefamOutcome.Success -> {
                chatDao.updateMessageReactions(scopeHash, messageId, serializeReactions(res.data.reactions))
                TelefamOutcome.Success(true)
            }
            is TelefamOutcome.NoInternet -> {
                enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.REACT, safeEmoji)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun editMessage(
        conversationId: String,
        peerUserId: String,
        messageId: String,
        newRawText: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val sanitized = NativeCoreEngine.sanitizeChatMessage(newRawText).orEmpty()
        if (sanitized.isBlank()) return@withContext TelefamOutcome.MaskedError

        val conv = chatDao.getConversation(conversationId, scopeHash)
        if (conv?.isBlockedByViewer == true || conv?.hasBlockedViewer == true) {
            return@withContext TelefamOutcome.MaskedError
        }
        val existingMsg = chatDao.getMessageById(messageId, scopeHash) ?: return@withContext TelefamOutcome.MaskedError
        if (existingMsg.senderId != myUserId || existingMsg.envelopeType != "TEXT") {
            return@withContext TelefamOutcome.MaskedError
        }

        val now = System.currentTimeMillis()
        val encPlain = vault.encryptPayloadString(sanitized)
        chatDao.updateMessageEdited(scopeHash, messageId, encPlain, now)
        if (existingMsg.isPinned) {
            val pins = chatDao.getPinnedMessagesAsc(scopeHash, conversationId).map { pin ->
                if (pin.messageId == messageId) pin.copy(encryptedSnippet = encPlain) else pin
            }
            chatDao.insertPinnedMessages(pins)
        }
        recomputeConversationTail(scopeHash, conversationId)

        if (existingMsg.seq <= 0L) {
            // Still queued in outbox; update outbox plaintext too
            chatDao.enqueueOutbox(
                PendingChatOutboxEntity(
                    clientMessageId = existingMsg.clientMessageId,
                    ownerScopeHash = scopeHash,
                    conversationId = conversationId,
                    peerUserId = peerUserId,
                    envelopeType = existingMsg.envelopeType,
                    encryptedPlaintext = encPlain,
                    replyToMessageId = existingMsg.replyToMessageId,
                    forwardedFromName = existingMsg.forwardedFromName,
                    createdAtEpochMs = existingMsg.createdAtEpochMs
                )
            )
            return@withContext TelefamOutcome.Success(true)
        }

        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.EDIT, encPlain)
            return@withContext TelefamOutcome.NoInternet
        }

        ensurePeerSession(myUserId, deviceId, peerUserId)
        val sealed = signalE2eeManager.encryptForPeer(myUserId, deviceId, peerUserId, sanitized)
        val ciphertext = sealed?.ciphertextB64 ?: Base64.encodeToString(sanitized.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        val sigType = sealed?.signalMessageType ?: 3

        when (val res = apiClient.editMessage(conversationId, messageId, EditMessagePayload(ciphertext, sigType))) {
            is TelefamOutcome.Success -> {
                val updated = mapAndDecryptReply(myUserId, deviceId, scopeHash, res.data).copy(
                    encryptedPlaintext = encPlain
                )
                chatDao.upsertMessage(updated)
                TelefamOutcome.Success(true)
            }
            is TelefamOutcome.NoInternet -> {
                enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.EDIT, encPlain)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun pinMessage(
        conversationId: String,
        peerUserId: String,
        messageId: String,
        replaceOldest: Boolean = false
    ): TelefamApiClient.PinMessageCallResult = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull()
            ?: return@withContext TelefamApiClient.PinMessageCallResult.MaskedError

        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            val currentPins = chatDao.getPinnedMessagesAsc(scopeHash, conversationId)
            if (currentPins.none { it.messageId == messageId } && currentPins.size >= 3 && !replaceOldest) {
                return@withContext TelefamApiClient.PinMessageCallResult.MaxPinsReached
            }
            val targetMsg = chatDao.getMessageById(messageId, scopeHash)
            if (targetMsg != null) {
                val nextPins = currentPins.toMutableList()
                if (nextPins.none { it.messageId == messageId }) {
                    if (nextPins.size >= 3) nextPins.removeAt(0)
                    val plain = vault.decryptPayloadString(targetMsg.encryptedPlaintext).orEmpty()
                    val snippet = snippetForDisplay(targetMsg.envelopeType, plain, targetMsg.stickerTitle, targetMsg.viewOnce, targetMsg.viewOnceConsumed)
                    nextPins += CachedPinnedMessageEntity(
                        messageId = targetMsg.id,
                        ownerScopeHash = scopeHash,
                        conversationId = conversationId,
                        senderId = targetMsg.senderId,
                        seq = targetMsg.seq,
                        envelopeType = targetMsg.envelopeType,
                        encryptedSnippet = vault.encryptPayloadString(snippet),
                        pinnedBy = myUserId,
                        pinnedAtEpochMs = System.currentTimeMillis()
                    )
                    chatDao.replacePinnedForConversation(scopeHash, conversationId, nextPins)
                }
            }
            enqueuePendingAction(
                scopeHash, conversationId, messageId, peerUserId,
                ChatActionType.PIN, if (replaceOldest) "1" else "0"
            )
            return@withContext TelefamApiClient.PinMessageCallResult.NoInternet
        }

        val res = apiClient.pinMessage(conversationId, messageId, replaceOldest)
        if (res is TelefamApiClient.PinMessageCallResult.Success) {
            syncPinnedMessages(myUserId, deviceId, scopeHash, conversationId, res.reply.pinnedMessages)
        } else if (res is TelefamApiClient.PinMessageCallResult.NoInternet) {
            enqueuePendingAction(
                scopeHash, conversationId, messageId, peerUserId,
                ChatActionType.PIN, if (replaceOldest) "1" else "0"
            )
        }
        res
    }

    suspend fun unpinMessage(
        conversationId: String,
        peerUserId: String,
        messageId: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        chatDao.deletePinnedByMessageId(scopeHash, messageId)
        chatDao.updateMessagePinnedFlag(scopeHash, messageId, false)

        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.UNPIN, "")
            return@withContext TelefamOutcome.NoInternet
        }
        when (val res = apiClient.unpinMessage(conversationId, messageId)) {
            is TelefamOutcome.Success -> {
                syncPinnedMessages(myUserId, deviceId, scopeHash, conversationId, res.data.pinnedMessages)
                TelefamOutcome.Success(true)
            }
            is TelefamOutcome.NoInternet -> {
                enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.UNPIN, "")
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun deleteMessageForMe(
        conversationId: String,
        peerUserId: String,
        messageId: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (_, _, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val target = chatDao.getMessageById(messageId, scopeHash)
        chatDao.deletePinnedByMessageId(scopeHash, messageId)
        chatDao.deleteMessageById(scopeHash, messageId)
        chatDao.clearReplyReferencesTo(scopeHash, messageId)
        recomputeConversationTail(scopeHash, conversationId)

        if (target == null || target.seq <= 0L) {
            if (target != null) chatDao.deleteOutboxByClientMsgId(target.clientMessageId)
            return@withContext TelefamOutcome.Success(true)
        }
        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.DELETE_ME, "")
            return@withContext TelefamOutcome.NoInternet
        }
        when (val res = apiClient.deleteMessage(conversationId, messageId, "me")) {
            is TelefamOutcome.Success -> {
                res.data.unreadCount?.let { count ->
                    chatDao.setConversationUnreadCount(conversationId, scopeHash, count)
                }
                TelefamOutcome.Success(true)
            }
            is TelefamOutcome.NoInternet -> {
                enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.DELETE_ME, "")
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun unsendMessageForEveryone(
        conversationId: String,
        peerUserId: String,
        messageId: String
    ): TelefamOutcome<Boolean> = withContext(Dispatchers.IO) {
        val (myUserId, _, scopeHash) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
        val target = chatDao.getMessageById(messageId, scopeHash)
        if (target != null && target.senderId != myUserId) {
            return@withContext TelefamOutcome.MaskedError
        }

        // Start particle vaporize immediately on UI thread observers; finalize zero-trace removal after 720ms
        _vaporizingMessageIds.value = _vaporizingMessageIds.value + messageId
        repoScope.launch {
            delay(720L)
            finalizeRemoveAfterVaporize(conversationId, messageId)
        }

        if (target == null || target.seq <= 0L) {
            if (target != null) chatDao.deleteOutboxByClientMsgId(target.clientMessageId)
            return@withContext TelefamOutcome.Success(true)
        }
        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.UNSEND, "")
            return@withContext TelefamOutcome.NoInternet
        }
        when (val res = apiClient.deleteMessage(conversationId, messageId, "everyone")) {
            is TelefamOutcome.Success -> {
                res.data.unreadCount?.let { count ->
                    chatDao.setConversationUnreadCount(conversationId, scopeHash, count)
                }
                TelefamOutcome.Success(true)
            }
            is TelefamOutcome.NoInternet -> {
                enqueuePendingAction(scopeHash, conversationId, messageId, peerUserId, ChatActionType.UNSEND, "")
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(res.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
        }
    }

    suspend fun finalizeRemoveAfterVaporize(conversationId: String, messageId: String) =
        withContext(Dispatchers.IO) {
            val scopeHash = currentScopeHash() ?: return@withContext
            val target = chatDao.getMessageById(messageId, scopeHash)
            target?.localMediaPath?.let { path ->
                if (path.contains("telefam_voice")) {
                    runCatching { File(path).delete() }
                }
            }
            chatDao.deletePinnedByMessageId(scopeHash, messageId)
            chatDao.clearReplyReferencesTo(scopeHash, messageId)
            chatDao.deleteMessageById(scopeHash, messageId)
            recomputeConversationTail(scopeHash, conversationId)
            _vaporizingMessageIds.value = _vaporizingMessageIds.value - messageId
        }

    private suspend fun enqueuePendingAction(
        scopeHash: String,
        conversationId: String,
        messageId: String,
        peerUserId: String,
        actionType: String,
        payloadText: String
    ) {
        chatDao.enqueueChatAction(
            PendingChatActionEntity(
                actionId = UUID.randomUUID().toString(),
                ownerScopeHash = scopeHash,
                conversationId = conversationId,
                messageId = messageId,
                peerUserId = peerUserId,
                actionType = actionType,
                payloadText = payloadText,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        ChatOutboxSyncWorker.scheduleWhenConnected(appContext)
    }

    private suspend fun deliverOutboxImmediatelyOrSchedule(
        myUserId: String,
        deviceId: String,
        scopeHash: String,
        outbox: PendingChatOutboxEntity,
        plaintext: String
    ): TelefamOutcome<Boolean> {
        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            ChatOutboxSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }
        ensurePeerSession(myUserId, deviceId, outbox.peerUserId)
        val sealed = signalE2eeManager.encryptForPeer(myUserId, deviceId, outbox.peerUserId, plaintext)
        val ciphertext = sealed?.ciphertextB64 ?: Base64.encodeToString(plaintext.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        val sigType = sealed?.signalMessageType ?: 3

        val res = apiClient.sendEncryptedMessage(
            conversationId = outbox.conversationId,
            payload = SendEncryptedMessagePayload(
                clientMessageId = outbox.clientMessageId,
                senderDeviceId = deviceId,
                envelopeType = outbox.envelopeType,
                ciphertextB64 = ciphertext,
                signalMessageType = sigType,
                mediaUrl = outbox.mediaUrl,
                mediaMime = outbox.mediaMime,
                stickerId = outbox.stickerId,
                stickerTitle = outbox.stickerTitle,
                replyToMessageId = outbox.replyToMessageId,
                forwardedFromName = outbox.forwardedFromName
            )
        )
        return handleSendResult(scopeHash, outbox, res)
    }

    private suspend fun deliverVoiceOutboxOrSchedule(
        myUserId: String,
        deviceId: String,
        scopeHash: String,
        outbox: PendingChatOutboxEntity,
        audioFile: File
    ): TelefamOutcome<Boolean> {
        if (apiClient.verifyReachability() != ReachabilityStatus.SERVER_REACHABLE) {
            ChatOutboxSyncWorker.scheduleWhenConnected(appContext)
            return TelefamOutcome.NoInternet
        }
        ensurePeerSession(myUserId, deviceId, outbox.peerUserId)
        val (encAudio, voiceMeta) = signalE2eeManager.encryptVoiceBytes(audioFile.readBytes())
        val tmp = File.createTempFile("tf_vup_", ".enc", appContext.cacheDir)
        tmp.writeBytes(encAudio)
        val uploadRes = apiClient.uploadEncryptedVoiceBlob(outbox.conversationId, tmp, "audio/mp4", outbox.viewOnce)
        tmp.delete()

        val uploaded = when (uploadRes) {
            is TelefamOutcome.Success -> uploadRes.data
            is TelefamOutcome.NoInternet -> {
                ChatOutboxSyncWorker.scheduleWhenConnected(appContext)
                return TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> return TelefamOutcome.RateLimited(uploadRes.retryAfterSeconds)
            is TelefamOutcome.StepUpPhoneRequired -> return TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> return TelefamOutcome.MaskedError
        }

        chatDao.updateOutboxMediaUrl(outbox.clientMessageId, uploaded.url)
        val metaJson = signalE2eeManager.encodeVoiceEnvelopeJson(voiceMeta)
        val encLocalMeta = vault.encryptPayloadString(metaJson)
        val sealed = signalE2eeManager.encryptForPeer(myUserId, deviceId, outbox.peerUserId, metaJson)
        val ciphertext = sealed?.ciphertextB64 ?: Base64.encodeToString(metaJson.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

        val res = apiClient.sendEncryptedMessage(
            conversationId = outbox.conversationId,
            payload = SendEncryptedMessagePayload(
                clientMessageId = outbox.clientMessageId,
                senderDeviceId = deviceId,
                envelopeType = "VOICE",
                ciphertextB64 = ciphertext,
                signalMessageType = sealed?.signalMessageType ?: 3,
                mediaUrl = uploaded.url,
                mediaMime = "audio/mp4",
                durationMs = outbox.durationMs,
                waveformCsv = outbox.waveformCsv,
                viewOnce = outbox.viewOnce,
                replyToMessageId = outbox.replyToMessageId,
                forwardedFromName = outbox.forwardedFromName
            )
        )
        return handleSendResult(scopeHash, outbox.copy(encryptedPlaintext = encLocalMeta), res)
    }

    private suspend fun handleSendResult(
        scopeHash: String,
        outbox: PendingChatOutboxEntity,
        res: TelefamOutcome<ChatMessageReply>
    ): TelefamOutcome<Boolean> {
        return when (res) {
            is TelefamOutcome.Success -> {
                val msg = res.data
                chatDao.deleteTempByClientMsgId(scopeHash, outbox.conversationId, outbox.clientMessageId)
                chatDao.upsertMessage(
                    CachedChatMessageEntity(
                        id = msg.id,
                        ownerScopeHash = scopeHash,
                        conversationId = msg.conversationId,
                        clientMessageId = msg.clientMessageId,
                        senderId = msg.senderId,
                        senderDeviceId = msg.senderDeviceId,
                        recipientUserId = msg.recipientUserId,
                        seq = msg.seq,
                        envelopeType = msg.envelopeType,
                        encryptedPlaintext = outbox.encryptedPlaintext,
                        mediaUrl = msg.mediaUrl,
                        localMediaPath = outbox.localAudioPath,
                        mediaMime = msg.mediaMime,
                        stickerId = msg.stickerId,
                        stickerTitle = msg.stickerTitle,
                        durationMs = msg.durationMs,
                        waveformCsv = msg.waveformCsv,
                        viewOnce = msg.viewOnce,
                        viewOnceConsumed = msg.viewOnceConsumed,
                        syncState = if (msg.isRead) ChatMessageSyncState.READ else ChatMessageSyncState.DELIVERED,
                        replyToMessageId = msg.replyToMessageId ?: outbox.replyToMessageId,
                        forwardedFromName = msg.forwardedFromName ?: outbox.forwardedFromName,
                        editedAtEpochMs = msg.editedAtEpochMs,
                        reactionsJson = serializeReactions(msg.reactions),
                        isPinned = msg.isPinned,
                        expiresAtEpochMs = msg.expiresAtEpochMs,
                        createdAtEpochMs = msg.createdAtEpochMs
                    )
                )
                chatDao.deleteOutboxByClientMsgId(outbox.clientMessageId)
                val conv = chatDao.getConversation(outbox.conversationId, scopeHash)
                if (conv != null) {
                    chatDao.upsertConversation(
                        conv.copy(
                            lastMessageSeq = maxOf(conv.lastMessageSeq, msg.seq),
                            lastMessageAtEpochMs = maxOf(conv.lastMessageAtEpochMs, msg.createdAtEpochMs),
                            lastMessageQueued = false,
                            lastMessageRead = msg.isRead
                        )
                    )
                }
                TelefamOutcome.Success(true)
            }
            is TelefamOutcome.NoInternet -> {
                ChatOutboxSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.NoInternet
            }
            is TelefamOutcome.RateLimited -> {
                ChatOutboxSyncWorker.scheduleWhenConnected(appContext)
                TelefamOutcome.RateLimited(res.retryAfterSeconds)
            }
            is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
            is TelefamOutcome.MaskedError -> {
                chatDao.markOutboxRetry(outbox.clientMessageId, ChatMessageSyncState.FAILED)
                TelefamOutcome.MaskedError
            }
        }
    }

    suspend fun prepareVoiceFileForPlayback(message: ChatMessageItem): TelefamOutcome<File> =
        withContext(Dispatchers.IO) {
            val (myUserId, _, _) = currentScopeOrNull() ?: return@withContext TelefamOutcome.MaskedError
            if (message.viewOnce && message.senderId == myUserId) {
                return@withContext TelefamOutcome.MaskedError
            }
            if (message.viewOnce && message.viewOnceConsumed) {
                return@withContext TelefamOutcome.MaskedError
            }
            val existingLocal = message.localMediaPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            if (existingLocal != null && !message.viewOnce) {
                return@withContext TelefamOutcome.Success(existingLocal)
            }
            val mediaUrl = message.mediaUrl ?: return@withContext TelefamOutcome.MaskedError
            when (val dl = apiClient.downloadVoiceBlobBytes(mediaUrl)) {
                is TelefamOutcome.Success -> {
                    val decrypted = signalE2eeManager.decryptVoiceBytes(dl.data, message.plaintext) ?: dl.data
                    val outFile = File.createTempFile("tf_play_${message.id}_", ".m4a", appContext.cacheDir)
                    outFile.writeBytes(decrypted)
                    TelefamOutcome.Success(outFile)
                }
                is TelefamOutcome.NoInternet -> TelefamOutcome.NoInternet
                is TelefamOutcome.RateLimited -> TelefamOutcome.RateLimited(dl.retryAfterSeconds)
                is TelefamOutcome.StepUpPhoneRequired -> TelefamOutcome.StepUpPhoneRequired
                is TelefamOutcome.MaskedError -> TelefamOutcome.MaskedError
            }
        }

    suspend fun consumeViewOnceAfterPlayback(conversationId: String, messageId: String, tempFile: File?) =
        withContext(Dispatchers.IO) {
            runCatching { tempFile?.delete() }
            val scopeHash = currentScopeHash() ?: return@withContext
            chatDao.markViewOnceConsumedLocal(messageId, scopeHash)
            apiClient.consumeViewOnceMessage(conversationId, messageId)
        }

    suspend fun updateChatSettings(
        conversationId: String,
        isMuted: Boolean? = null,
        disappearingTtlSec: Long? = null
    ): TelefamOutcome<ChatSettingsReply> = withContext(Dispatchers.IO) {
        val scopeHash = currentScopeHash() ?: return@withContext TelefamOutcome.MaskedError
        when (val res = apiClient.patchChatSettings(conversationId, isMuted, disappearingTtlSec)) {
            is TelefamOutcome.Success -> {
                chatDao.updateConversationSettings(
                    conversationId = conversationId,
                    scopeHash = scopeHash,
                    muted = res.data.isMuted,
                    ttlSec = res.data.disappearingTtlSec
                )
                res
            }
            else -> res
        }
    }

    suspend fun fetchSharedMedia(conversationId: String): List<ChatMessageItem> =
        withContext(Dispatchers.IO) {
            val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return@withContext emptyList()
            when (val res = apiClient.fetchSharedChatMedia(conversationId)) {
                is TelefamOutcome.Success -> res.data.items.map { msg ->
                    mapAndDecryptReply(myUserId, deviceId, scopeHash, msg).toUiModel()
                }
                else -> chatDao.listSharedMediaMessages(scopeHash, conversationId).map { it.toUiModel() }
            }
        }

    suspend fun setBlockFromChat(peerUserId: String, block: Boolean): TelefamOutcome<BlockMutationReply> =
        withContext(Dispatchers.IO) {
            val scopeHash = currentScopeHash() ?: return@withContext TelefamOutcome.MaskedError
            when (val res = apiClient.setBlockWithAutoRefresh(peerUserId, block)) {
                is TelefamOutcome.Success -> {
                    chatDao.updateBlockStateForPeer(
                        peerUserId = peerUserId,
                        scopeHash = scopeHash,
                        blockedByViewer = res.data.isBlockedByViewer,
                        hasBlockedViewer = res.data.hasBlockedViewer
                    )
                    res
                }
                else -> res
            }
        }

    suspend fun loadStickerTab(tab: String, query: String): Pair<List<StickerCatalogUiItem>, Boolean> =
        withContext(Dispatchers.IO) {
            val normalizedTab = tab.uppercase()
            val cachedBefore = chatDao.getCachedStickers(normalizedTab)
                .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
                .map { it.toUiModel() }

            when (val res = apiClient.fetchStickerCatalog(normalizedTab, query)) {
                is TelefamOutcome.Success -> {
                    val now = System.currentTimeMillis()
                    val toCache = mutableListOf<CachedStickerEntity>()
                    val greetingId = res.data.greetingItem?.id
                    res.data.items.forEach { item ->
                        val localPath = downloadAndCacheStickerAsset(item.id, item.url, item.mimeType)
                        toCache += CachedStickerEntity(
                            id = item.id,
                            tab = normalizedTab,
                            title = item.title,
                            remoteUrl = item.url,
                            previewUrl = item.previewUrl,
                            localFilePath = localPath,
                            mimeType = item.mimeType,
                            isGreetingCandidate = item.id == greetingId || item.title.contains("hi", ignoreCase = true) || item.title.contains("wave", ignoreCase = true),
                            cachedAtEpochMs = now
                        )
                    }
                    res.data.greetingItem?.let { g ->
                        if (toCache.none { it.id == g.id }) {
                            val localPath = downloadAndCacheStickerAsset(g.id, g.url, g.mimeType)
                            toCache += CachedStickerEntity(
                                id = g.id,
                                tab = g.kind.uppercase(),
                                title = g.title,
                                remoteUrl = g.url,
                                previewUrl = g.previewUrl,
                                localFilePath = localPath,
                                mimeType = g.mimeType,
                                isGreetingCandidate = true,
                                cachedAtEpochMs = now
                            )
                        }
                    }
                    if (toCache.isNotEmpty()) chatDao.upsertStickers(toCache)
                    val refreshed = chatDao.getCachedStickers(normalizedTab)
                        .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
                        .map { it.toUiModel() }
                    (if (refreshed.isNotEmpty()) refreshed else cachedBefore) to res.data.upstreamAvailable
                }
                else -> cachedBefore to false
            }
        }

    suspend fun getOrFetchGreetingSticker(): StickerCatalogUiItem? = withContext(Dispatchers.IO) {
        val cached = chatDao.getCachedGreetingSticker()
        if (cached != null && !cached.localFilePath.isNullOrBlank() && File(cached.localFilePath).exists()) {
            return@withContext cached.toUiModel()
        }
        val (items, _) = loadStickerTab("STICKERS", "")
        chatDao.getCachedGreetingSticker()?.toUiModel() ?: items.firstOrNull()
    }

    private suspend fun downloadAndCacheStickerAsset(id: String, url: String, mime: String): String? {
        val dir = File(appContext.filesDir, "telefam_stickers").apply { mkdirs() }
        val ext = when {
            mime.contains("gif") -> "gif"
            mime.contains("webp") -> "webp"
            else -> "png"
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        val target = File(dir, "$hash.$ext")
        if (target.exists() && target.length() > 0L) return target.absolutePath
        val bytes = apiClient.downloadStickerAssetBytes(url) ?: return null
        if (bytes.isEmpty()) return null
        target.writeBytes(bytes)
        return target.absolutePath
    }

    fun sendTypingIndicator(conversationId: String, isTyping: Boolean) {
        val now = System.currentTimeMillis()
        if (isTyping && now - lastTypingSentMs < 1_800L) return
        lastTypingSentMs = now
        apiClient.sendChatWsAction(
            activeWebSocket,
            ChatWsClientPayload(action = "TYPING", conversationId = conversationId, isTyping = isTyping)
        )
    }

    fun startChatRealtime() {
        if (wsJob?.isActive == true) return
        wsJob = repoScope.launch {
            while (isActive) {
                if (vault.readSession() == null) {
                    delay(2000L)
                    continue
                }
                var closed = false
                val ws = apiClient.openChatWebSocket(
                    onEvent = { ev ->
                        repoScope.launch { handleWsEvent(ev) }
                    },
                    onClosed = {
                        closed = true
                        _wsConnected.value = false
                    }
                )
                activeWebSocket = ws
                if (ws != null) {
                    _wsConnected.value = true
                    while (isActive && !closed && vault.readSession() != null) {
                        delay(10_000L)
                        chatDao.purgeExpiredMessages(System.currentTimeMillis())
                    }
                    runCatching { ws.close(1000, "reconnect") }
                }
                activeWebSocket = null
                _wsConnected.value = false
                delay(4_000L)
            }
        }
    }

    fun stopChatRealtime() {
        wsJob?.cancel()
        wsJob = null
        runCatching { activeWebSocket?.close(1000, "logout") }
        activeWebSocket = null
        _wsConnected.value = false
        _typingByConversation.value = emptyMap()
    }

    private suspend fun handleWsEvent(ev: ChatWsServerEvent) {
        val (myUserId, deviceId, scopeHash) = currentScopeOrNull() ?: return
        when (ev.type) {
            "MESSAGE_NEW", "MESSAGE_SYNC" -> {
                val msg = ev.message ?: return
                val entity = mapAndDecryptReply(myUserId, deviceId, scopeHash, msg)
                if (msg.clientMessageId.isNotBlank()) {
                    chatDao.deleteTempByClientMsgId(scopeHash, msg.conversationId, msg.clientMessageId)
                    chatDao.deleteOutboxByClientMsgId(msg.clientMessageId)
                }
                chatDao.upsertMessage(entity)
                val conv = chatDao.getConversation(msg.conversationId, scopeHash)
                if (conv != null) {
                    val plain = vault.decryptPayloadString(entity.encryptedPlaintext).orEmpty()
                    val snippet = snippetForDisplay(msg.envelopeType, plain, msg.stickerTitle, msg.viewOnce, msg.viewOnceConsumed)
                    chatDao.upsertConversation(
                        conv.copy(
                            encryptedLastSnippet = vault.encryptPayloadString(snippet),
                            lastMessageType = msg.envelopeType,
                            lastMessageSenderId = msg.senderId,
                            lastMessageAtEpochMs = maxOf(conv.lastMessageAtEpochMs, msg.createdAtEpochMs),
                            lastMessageSeq = maxOf(conv.lastMessageSeq, msg.seq),
                            lastMessageRead = msg.isRead,
                            lastMessageQueued = false,
                            lastMessageViewOnce = msg.viewOnce,
                            unreadCount = if (msg.senderId != myUserId) conv.unreadCount + 1 else conv.unreadCount
                        )
                    )
                } else {
                    refreshChats()
                }
            }
            "MESSAGES_READ" -> {
                val convId = ev.conversationId ?: return
                val upToSeq = ev.upToSeq ?: return
                chatDao.markMessagesReadUpTo(scopeHash, convId, upToSeq)
                chatDao.getConversation(convId, scopeHash)?.let { conv ->
                    if (ev.actorUserId == myUserId) {
                        chatDao.clearConversationUnread(convId, scopeHash)
                    } else if (conv.lastMessageSeq <= upToSeq) {
                        chatDao.upsertConversation(conv.copy(lastMessageRead = true))
                    }
                }
            }
            "VIEW_ONCE_CONSUMED" -> {
                val msgId = ev.consumedMessageId ?: return
                chatDao.markViewOnceConsumedLocal(msgId, scopeHash)
            }
            "TYPING_UPDATED" -> {
                val convId = ev.conversationId ?: return
                if (ev.actorUserId == myUserId) return
                val current = _typingByConversation.value.toMutableMap()
                current[convId] = ev.isTyping == true
                _typingByConversation.value = current
            }
            "PRESENCE_UPDATED" -> {
                val actorId = ev.actorUserId ?: return
                // Refresh conversation summaries quietly when peers go online/offline if we already hold a thread
                refreshChats()
            }
            "CHAT_SETTINGS_UPDATED" -> {
                val convId = ev.conversationId ?: return
                val ttl = ev.disappearingTtlSec ?: return
                chatDao.getConversation(convId, scopeHash)?.let { conv ->
                    chatDao.updateConversationSettings(convId, scopeHash, conv.isMuted, ttl)
                }
            }
            "BLOCK_UPDATED" -> {
                val targetId = ev.actorUserId ?: return
                val blocked = ev.isBlockedByViewer ?: false
                val blockedViewer = ev.hasBlockedViewer ?: false
                chatDao.updateBlockStateForPeer(targetId, scopeHash, blocked, blockedViewer)
            }
            "MESSAGE_REACTION_UPDATED" -> {
                val msgId = ev.messageId ?: return
                val json = serializeReactions(ev.reactions.orEmpty())
                chatDao.updateMessageReactions(scopeHash, msgId, json)
            }
            "MESSAGE_EDITED" -> {
                val msg = ev.message ?: return
                val entity = mapAndDecryptReply(myUserId, deviceId, scopeHash, msg)
                chatDao.upsertMessage(entity)
                if (msg.isPinned) {
                    val plain = vault.decryptPayloadString(entity.encryptedPlaintext).orEmpty()
                    val snippet = snippetForDisplay(msg.envelopeType, plain, msg.stickerTitle, msg.viewOnce, msg.viewOnceConsumed)
                    val pins = chatDao.getPinnedMessagesAsc(scopeHash, msg.conversationId).map { pin ->
                        if (pin.messageId == msg.id) pin.copy(encryptedSnippet = vault.encryptPayloadString(snippet)) else pin
                    }
                    chatDao.insertPinnedMessages(pins)
                }
                recomputeConversationTail(scopeHash, msg.conversationId)
            }
            "MESSAGE_PINNED", "MESSAGE_UNPINNED" -> {
                val convId = ev.conversationId ?: return
                syncPinnedMessages(myUserId, deviceId, scopeHash, convId, ev.pinnedMessages.orEmpty())
            }
            "MESSAGE_DELETED_FOR_ME" -> {
                val convId = ev.conversationId ?: return
                val msgId = ev.messageId ?: return
                chatDao.deletePinnedByMessageId(scopeHash, msgId)
                chatDao.clearReplyReferencesTo(scopeHash, msgId)
                chatDao.deleteMessageById(scopeHash, msgId)
                recomputeConversationTail(scopeHash, convId)
                ev.unreadCount?.let { count ->
                    chatDao.setConversationUnreadCount(convId, scopeHash, count)
                }
            }
            "MESSAGE_UNSENT" -> {
                val convId = ev.conversationId ?: return
                val msgId = ev.messageId ?: return
                ev.unreadCount?.let { count ->
                    chatDao.setConversationUnreadCount(convId, scopeHash, count)
                }
                ev.pinnedMessages?.let { pins ->
                    syncPinnedMessages(myUserId, deviceId, scopeHash, convId, pins)
                }
                _vaporizingMessageIds.value = _vaporizingMessageIds.value + msgId
                repoScope.launch {
                    delay(720L)
                    finalizeRemoveAfterVaporize(convId, msgId)
                }
            }
        }
    }

    private suspend fun ensurePeerSession(myUserId: String, deviceId: String, peerUserId: String) {
        if (signalE2eeManager.hasSessionForPeer(myUserId, deviceId, peerUserId)) return
        val res = apiClient.fetchPeerBundles(peerUserId)
        if (res is TelefamOutcome.Success && res.data.bundles.isNotEmpty()) {
            signalE2eeManager.establishSessionFromPeerBundles(myUserId, deviceId, peerUserId, res.data.bundles)
        }
    }

    private suspend fun mapAndDecryptReply(
        myUserId: String,
        deviceId: String,
        scopeHash: String,
        msg: ChatMessageReply
    ): CachedChatMessageEntity {
        val existing = chatDao.getMessageById(msg.id, scopeHash)
        val sameEditVersion = existing != null &&
            existing.encryptedPlaintext.isNotBlank() &&
            (msg.editedAtEpochMs == null || msg.editedAtEpochMs == existing.editedAtEpochMs)
        val encryptedPlain = when {
            msg.viewOnce && msg.viewOnceConsumed -> ""
            sameEditVersion -> existing!!.encryptedPlaintext
            msg.senderId == myUserId -> {
                // Keep own fallback text if synced from another device
                val fallback = when (msg.envelopeType) {
                    "VOICE" -> if (msg.viewOnce) "View-once voice" else "Voice message"
                    "GIF", "STICKER", "CLIP" -> msg.stickerTitle ?: msg.envelopeType
                    else -> decodePlainFallback(msg.ciphertextB64)
                }
                vault.encryptPayloadString(fallback)
            }
            else -> {
                val decrypted = signalE2eeManager.decryptFromPeer(
                    userId = myUserId,
                    deviceId = deviceId,
                    peerUserId = msg.senderId,
                    ciphertextB64 = msg.ciphertextB64,
                    signalMessageType = msg.signalMessageType
                ) ?: decodePlainFallback(msg.ciphertextB64)
                vault.encryptPayloadString(decrypted)
            }
        }

        return CachedChatMessageEntity(
            id = msg.id,
            ownerScopeHash = scopeHash,
            conversationId = msg.conversationId,
            clientMessageId = msg.clientMessageId,
            senderId = msg.senderId,
            senderDeviceId = msg.senderDeviceId,
            recipientUserId = msg.recipientUserId,
            seq = msg.seq,
            envelopeType = msg.envelopeType,
            encryptedPlaintext = encryptedPlain,
            mediaUrl = msg.mediaUrl,
            localMediaPath = existing?.localMediaPath,
            mediaMime = msg.mediaMime,
            stickerId = msg.stickerId,
            stickerTitle = msg.stickerTitle,
            durationMs = msg.durationMs,
            waveformCsv = msg.waveformCsv,
            viewOnce = msg.viewOnce,
            viewOnceConsumed = msg.viewOnceConsumed,
            syncState = if (msg.isRead) ChatMessageSyncState.READ else ChatMessageSyncState.DELIVERED,
            replyToMessageId = msg.replyToMessageId,
            forwardedFromName = msg.forwardedFromName,
            editedAtEpochMs = msg.editedAtEpochMs,
            reactionsJson = serializeReactions(msg.reactions),
            isPinned = msg.isPinned,
            expiresAtEpochMs = msg.expiresAtEpochMs,
            createdAtEpochMs = msg.createdAtEpochMs
        )
    }

    private suspend fun syncPinnedMessages(
        myUserId: String,
        deviceId: String,
        scopeHash: String,
        conversationId: String,
        pins: List<PinnedMessageSummaryReply>
    ) {
        val entities = pins.take(3).map { pin ->
            val cachedMsg = chatDao.getMessageById(pin.messageId, scopeHash)
            val plain = if (cachedMsg != null) {
                vault.decryptPayloadString(cachedMsg.encryptedPlaintext).orEmpty()
            } else if (pin.senderId != myUserId && pin.ciphertextB64.isNotBlank()) {
                signalE2eeManager.decryptFromPeer(
                    userId = myUserId,
                    deviceId = deviceId,
                    peerUserId = pin.senderId,
                    ciphertextB64 = pin.ciphertextB64,
                    signalMessageType = pin.signalMessageType
                ) ?: decodePlainFallback(pin.ciphertextB64)
            } else {
                decodePlainFallback(pin.ciphertextB64)
            }
            val snippet = snippetForDisplay(
                type = pin.envelopeType,
                plain = plain,
                stickerTitle = pin.stickerTitle,
                viewOnce = false,
                consumed = false
            )
            CachedPinnedMessageEntity(
                messageId = pin.messageId,
                ownerScopeHash = scopeHash,
                conversationId = conversationId,
                senderId = pin.senderId,
                seq = pin.seq,
                envelopeType = pin.envelopeType,
                encryptedSnippet = vault.encryptPayloadString(snippet),
                pinnedBy = pin.pinnedBy,
                pinnedAtEpochMs = pin.pinnedAtEpochMs
            )
        }
        chatDao.replacePinnedForConversation(scopeHash, conversationId, entities)
    }

    private suspend fun recomputeConversationTail(scopeHash: String, conversationId: String) {
        val conv = chatDao.getConversation(conversationId, scopeHash) ?: return
        val latest = chatDao.getLatestMessageForConversation(scopeHash, conversationId)
        if (latest == null) {
            chatDao.upsertConversation(
                conv.copy(
                    encryptedLastSnippet = vault.encryptPayloadString(""),
                    lastMessageType = null,
                    lastMessageSenderId = null,
                    lastMessageSeq = 0L,
                    lastMessageQueued = false,
                    lastMessageRead = false,
                    lastMessageViewOnce = false
                )
            )
        } else {
            val plain = if (latest.viewOnceConsumed) "" else vault.decryptPayloadString(latest.encryptedPlaintext).orEmpty()
            val snippet = snippetForDisplay(latest.envelopeType, plain, latest.stickerTitle, latest.viewOnce, latest.viewOnceConsumed)
            chatDao.upsertConversation(
                conv.copy(
                    encryptedLastSnippet = vault.encryptPayloadString(snippet),
                    lastMessageType = latest.envelopeType,
                    lastMessageSenderId = latest.senderId,
                    lastMessageAtEpochMs = latest.createdAtEpochMs,
                    lastMessageSeq = latest.seq,
                    lastMessageRead = latest.syncState == ChatMessageSyncState.READ,
                    lastMessageQueued = latest.syncState == ChatMessageSyncState.QUEUED,
                    lastMessageViewOnce = latest.viewOnce
                )
            )
        }
    }

    private suspend fun resolveAndCacheSummarySnippet(
        myUserId: String,
        deviceId: String,
        scopeHash: String,
        item: ChatConversationSummaryReply,
        existingConv: CachedConversationEntity?
    ): String {
        val lastMsgId = item.lastMessageId
        if (!lastMsgId.isNullOrBlank()) {
            val cachedMsg = chatDao.getMessageById(lastMsgId, scopeHash)
            if (cachedMsg != null) {
                val plain = vault.decryptPayloadString(cachedMsg.encryptedPlaintext).orEmpty()
                return snippetForDisplay(
                    type = cachedMsg.envelopeType,
                    plain = plain,
                    stickerTitle = cachedMsg.stickerTitle,
                    viewOnce = cachedMsg.viewOnce,
                    consumed = cachedMsg.viewOnceConsumed
                )
            }
            val ct = item.lastMessageCiphertextB64
            if (!ct.isNullOrBlank() && item.lastMessageSenderId != myUserId) {
                val peerId = item.lastMessageSenderId ?: item.peerUserId
                val plain = signalE2eeManager.decryptFromPeer(
                    userId = myUserId,
                    deviceId = deviceId,
                    peerUserId = peerId,
                    ciphertextB64 = ct,
                    signalMessageType = item.lastMessageSignalType
                )
                if (plain != null) {
                    // Cache as message row immediately so opening thread never re-decrypts the same ratchet message
                    chatDao.upsertMessage(
                        CachedChatMessageEntity(
                            id = lastMsgId,
                            ownerScopeHash = scopeHash,
                            conversationId = item.conversationId,
                            clientMessageId = lastMsgId,
                            senderId = peerId,
                            senderDeviceId = "",
                            recipientUserId = myUserId,
                            seq = item.lastMessageSeq,
                            envelopeType = item.lastMessageType ?: "TEXT",
                            encryptedPlaintext = vault.encryptPayloadString(plain),
                            stickerTitle = item.lastMessageStickerTitle,
                            viewOnce = item.lastMessageViewOnce,
                            viewOnceConsumed = false,
                            syncState = if (item.lastMessageRead) ChatMessageSyncState.READ else ChatMessageSyncState.DELIVERED,
                            createdAtEpochMs = item.lastMessageAtEpochMs
                        )
                    )
                    return snippetForDisplay(
                        type = item.lastMessageType ?: "TEXT",
                        plain = plain,
                        stickerTitle = item.lastMessageStickerTitle,
                        viewOnce = item.lastMessageViewOnce,
                        consumed = false
                    )
                }
            }
        }
        val existingSnippet = existingConv?.encryptedLastSnippet?.let { vault.decryptPayloadString(it) }
        if (!existingSnippet.isNullOrBlank() && existingConv.lastMessageSeq >= item.lastMessageSeq) {
            return existingSnippet
        }
        return snippetForDisplay(
            type = item.lastMessageType ?: "TEXT",
            plain = "",
            stickerTitle = item.lastMessageStickerTitle,
            viewOnce = item.lastMessageViewOnce,
            consumed = false
        )
    }

    private suspend fun updateConversationTail(
        scopeHash: String,
        conversationId: String,
        plain: String,
        envelopeType: String,
        senderId: String,
        atEpochMs: Long,
        queued: Boolean,
        viewOnce: Boolean
    ) {
        val conv = chatDao.getConversation(conversationId, scopeHash) ?: return
        val snippet = snippetForDisplay(envelopeType, plain, plain, viewOnce, false)
        chatDao.upsertConversation(
            conv.copy(
                encryptedLastSnippet = vault.encryptPayloadString(snippet),
                lastMessageType = envelopeType,
                lastMessageSenderId = senderId,
                lastMessageAtEpochMs = maxOf(conv.lastMessageAtEpochMs, atEpochMs),
                lastMessageQueued = queued,
                lastMessageViewOnce = viewOnce
            )
        )
    }

    private fun snippetForDisplay(
        type: String,
        plain: String,
        stickerTitle: String?,
        viewOnce: Boolean,
        consumed: Boolean
    ): String {
        return when (type.uppercase()) {
            "VOICE" -> when {
                consumed -> "Voice opened"
                viewOnce -> "View-once voice"
                else -> "Voice message"
            }
            "GIF" -> stickerTitle?.takeIf { it.isNotBlank() }?.let { "GIF · $it" } ?: "GIF"
            "STICKER" -> stickerTitle?.takeIf { it.isNotBlank() }?.let { "Sticker · $it" } ?: "Sticker"
            "CLIP" -> stickerTitle?.takeIf { it.isNotBlank() }?.let { "Clip · $it" } ?: "Clip"
            else -> plain.ifBlank { "Encrypted message" }
        }
    }

    private fun decodePlainFallback(ciphertextB64: String): String {
        if (ciphertextB64.isBlank()) return ""
        val decoded = runCatching { String(Base64.decode(ciphertextB64, Base64.NO_WRAP), StandardCharsets.UTF_8) }.getOrNull()
        return if (decoded != null && decoded.all { !it.isISOControl() || it == '\n' || it == '\t' }) {
            decoded
        } else {
            "Encrypted message"
        }
    }

    private fun CachedConversationEntity.toUiModel(): ChatConversationItem = ChatConversationItem(
        conversationId = conversationId,
        peerUserId = peerUserId,
        peerDisplayName = peerDisplayName,
        peerCustomNickname = peerCustomNickname,
        peerUsername = peerUsername,
        peerAvatarUrl = peerAvatarUrl,
        peerIsOnline = peerIsOnline,
        peerLastSeenEpochMs = peerLastSeenEpochMs,
        peerIdentityKeyB64 = peerIdentityKeyB64,
        lastSnippet = vault.decryptPayloadString(encryptedLastSnippet).orEmpty(),
        lastMessageType = lastMessageType,
        lastMessageSenderId = lastMessageSenderId,
        lastMessageAtEpochMs = lastMessageAtEpochMs,
        lastMessageSeq = lastMessageSeq,
        lastMessageRead = lastMessageRead,
        lastMessageQueued = lastMessageQueued,
        lastMessageViewOnce = lastMessageViewOnce,
        unreadCount = unreadCount,
        isMuted = isMuted,
        disappearingTtlSec = disappearingTtlSec,
        isBlockedByViewer = isBlockedByViewer,
        hasBlockedViewer = hasBlockedViewer
    )

    private fun serializeReactions(reactions: List<MessageReactionReply>): String {
        if (reactions.isEmpty()) return "[]"
        return runCatching { reactionListAdapter.toJson(reactions) }.getOrElse { "[]" }
    }

    private fun parseReactions(json: String?): List<MessageReactionReply> {
        if (json.isNullOrBlank() || json == "[]") return emptyList()
        return runCatching { reactionListAdapter.fromJson(json).orEmpty() }.getOrElse { emptyList() }
    }

    private fun CachedChatMessageEntity.toUiModel(): ChatMessageItem {
        val plain = if (viewOnceConsumed) "" else vault.decryptPayloadString(encryptedPlaintext).orEmpty()
        val parsedWaveform = waveformCsv
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            .orEmpty()
        val parsedReactions = parseReactions(reactionsJson).map {
            MessageReactionItem(
                emoji = it.emoji,
                userId = it.userId,
                updatedAtEpochMs = it.updatedAtEpochMs
            )
        }
        return ChatMessageItem(
            id = id,
            conversationId = conversationId,
            clientMessageId = clientMessageId,
            senderId = senderId,
            recipientUserId = recipientUserId,
            seq = seq,
            envelopeType = envelopeType,
            plaintext = plain,
            mediaUrl = mediaUrl,
            localMediaPath = localMediaPath,
            mediaMime = mediaMime,
            stickerId = stickerId,
            stickerTitle = stickerTitle,
            durationMs = durationMs,
            waveform = parsedWaveform,
            viewOnce = viewOnce,
            viewOnceConsumed = viewOnceConsumed,
            syncState = syncState,
            replyToMessageId = replyToMessageId,
            forwardedFromName = forwardedFromName,
            editedAtEpochMs = editedAtEpochMs,
            reactions = parsedReactions,
            isPinned = isPinned,
            expiresAtEpochMs = expiresAtEpochMs,
            createdAtEpochMs = createdAtEpochMs
        )
    }

    private fun CachedStickerEntity.toUiModel(): StickerCatalogUiItem = StickerCatalogUiItem(
        id = id,
        tab = tab,
        title = title,
        remoteUrl = remoteUrl,
        previewUrl = previewUrl,
        localFilePath = localFilePath,
        mimeType = mimeType,
        isGreetingCandidate = isGreetingCandidate
    )
}
