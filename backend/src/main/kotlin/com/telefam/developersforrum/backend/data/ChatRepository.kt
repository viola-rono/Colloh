package com.telefam.developersforrum.backend.data

import com.telefam.developersforrum.backend.model.*
import com.telefam.developersforrum.backend.security.SecurityPrimitives
import com.telefam.developersforrum.backend.security.TelefamRealtimeHub
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.sql.DataSource

sealed class ChatOpenResult {
    data class Opened(val chat: OpenDirectChatResponse, val peerUserId: UUID) : ChatOpenResult()
    data object InvalidTarget : ChatOpenResult()
    data object NotFound : ChatOpenResult()
    data object Blocked : ChatOpenResult()
}

sealed class SendMessageResult {
    data class Sent(
        val message: ChatMessageDto,
        val recipientUserId: UUID,
        val senderTotalUnread: Int,
        val recipientTotalUnread: Int
    ) : SendMessageResult()

    data object NotFound : SendMessageResult()
    data object Forbidden : SendMessageResult()
    data object Blocked : SendMessageResult()
    data object InvalidInput : SendMessageResult()
}

sealed class ViewOnceConsumeResult {
    data class Consumed(
        val messageId: UUID,
        val senderId: UUID,
        val recipientId: UUID,
        val mediaStorageKey: String?
    ) : ViewOnceConsumeResult()

    data object NotFound : ViewOnceConsumeResult()
    data object Forbidden : ViewOnceConsumeResult()
}

data class VoiceBlobRecord(
    val id: UUID,
    val conversationId: UUID,
    val uploaderId: UUID,
    val storageKey: String,
    val mimeType: String,
    val byteSize: Long,
    val viewOnce: Boolean,
    val consumedAt: Instant?
)

interface ChatRepository {
    fun publishPreKeyBundleRls(userId: UUID, req: PublishPreKeyBundleRequest, now: Instant = Instant.now()): Boolean
    fun getPeerBundlesRls(targetUserId: UUID): PeerBundlesResponse?

    fun upsertKeyBackupRls(userId: UUID, req: UpsertKeyBackupRequest, now: Instant = Instant.now()): Long
    fun recoverKeyBackupRls(userId: UUID, now: Instant = Instant.now()): Pair<KeyBackupEnvelopeResponse?, Long?>

    fun openDirectChatRls(viewerId: UUID, targetUserId: UUID, now: Instant = Instant.now()): ChatOpenResult
    fun listChatsRls(viewerId: UUID, query: String, beforeEpochMs: Long, limit: Int, now: Instant = Instant.now()): ChatsPageResponse
    fun listMessagesRls(viewerId: UUID, conversationId: UUID, beforeSeq: Long, limit: Int, now: Instant = Instant.now()): ChatMessagesPageResponse?

    fun sendMessageRls(senderId: UUID, conversationId: UUID, req: SendMessageRequest, now: Instant = Instant.now()): SendMessageResult
    fun markReadRls(viewerId: UUID, conversationId: UUID, upToSeq: Long, now: Instant = Instant.now()): Pair<UUID, Int>?
    fun updateChatSettingsRls(viewerId: UUID, conversationId: UUID, req: UpdateChatSettingsRequest, now: Instant = Instant.now()): Pair<ChatSettingsResponse, UUID>?

    fun registerVoiceBlobRls(
        blobId: UUID,
        conversationId: UUID,
        uploaderId: UUID,
        storageKey: String,
        mimeType: String,
        byteSize: Long,
        viewOnce: Boolean
    ): Boolean

    fun findVoiceBlobForParticipantRls(viewerId: UUID, conversationId: UUID, blobId: UUID): VoiceBlobRecord?
    fun consumeViewOnceRls(viewerId: UUID, conversationId: UUID, messageId: UUID, now: Instant = Instant.now()): ViewOnceConsumeResult
    fun listSharedMediaRls(viewerId: UUID, conversationId: UUID, kind: String, limit: Int, offset: Int): SharedMediaPageResponse?
    fun getConversationPeerRls(viewerId: UUID, conversationId: UUID): UUID?
    fun isParticipantRls(viewerId: UUID, conversationId: UUID): Boolean
}

class InMemoryChatRepository(
    private val telefamRepo: TelefamRepository,
    private val primitives: SecurityPrimitives,
    private val realtimeHub: TelefamRealtimeHub
) : ChatRepository {

    private data class StoredBundle(
        val userId: UUID,
        val deviceId: String,
        val registrationId: Int,
        val identityKeyB64: String,
        val signedPreKeyId: Int,
        val signedPreKeyB64: String,
        val signedPreKeySigB64: String,
        val kyberPreKeyId: Int,
        val kyberPreKeyB64: String?,
        val kyberPreKeySigB64: String?,
        val opks: MutableList<OneTimePreKeyDto>,
        val updatedAtEpochMs: Long
    )

    private data class StoredBackup(
        val encryptedBlobB64: String,
        val saltB64: String,
        val kdfIterations: Int,
        val backupVersion: Int,
        val updatedAtEpochMs: Long,
        var failedAttempts: Int = 0,
        var lockedUntil: Instant? = null
    )

    private data class StoredConversation(
        val id: UUID,
        val directPairKey: String,
        val userA: UUID,
        val userB: UUID,
        var lastMessageSeq: Long = 0L,
        var lastMessageAtEpochMs: Long = 0L,
        var disappearingTtlSec: Long = 0L
    )

    private data class StoredParticipant(
        var isMuted: Boolean = false,
        var lastReadSeq: Long = 0L,
        var unreadCount: Int = 0
    )

    private val bundles = ConcurrentHashMap<Pair<UUID, String>, StoredBundle>()
    private val backups = ConcurrentHashMap<UUID, StoredBackup>()
    private val conversations = ConcurrentHashMap<UUID, StoredConversation>()
    private val pairToConv = ConcurrentHashMap<String, UUID>()
    private val participants = ConcurrentHashMap<Pair<UUID, UUID>, StoredParticipant>()
    private val messages = ConcurrentHashMap<UUID, MutableList<ChatMessageDto>>()
    private val idempotency = ConcurrentHashMap<Pair<UUID, String>, ChatMessageDto>()
    private val voiceBlobs = ConcurrentHashMap<UUID, VoiceBlobRecord>()
    private val recoverAttempts = ConcurrentHashMap<UUID, MutableList<Instant>>()

    private fun directPairKey(a: UUID, b: UUID): String {
        val sa = a.toString()
        val sb = b.toString()
        return if (sa < sb) "$sa:$sb" else "$sb:$sa"
    }

    private fun peerIdentityKey(userId: UUID): String? =
        bundles.values
            .filter { it.userId == userId }
            .maxByOrNull { it.updatedAtEpochMs }
            ?.identityKeyB64

    @Synchronized
    override fun publishPreKeyBundleRls(userId: UUID, req: PublishPreKeyBundleRequest, now: Instant): Boolean {
        if (req.deviceId.isBlank() || req.identityKeyB64.isBlank() || req.signedPreKeyB64.isBlank()) return false
        bundles[userId to req.deviceId.take(64)] = StoredBundle(
            userId = userId,
            deviceId = req.deviceId.take(64),
            registrationId = req.registrationId,
            identityKeyB64 = req.identityKeyB64,
            signedPreKeyId = req.signedPreKeyId,
            signedPreKeyB64 = req.signedPreKeyB64,
            signedPreKeySigB64 = req.signedPreKeySigB64,
            kyberPreKeyId = req.kyberPreKeyId,
            kyberPreKeyB64 = req.kyberPreKeyB64,
            kyberPreKeySigB64 = req.kyberPreKeySigB64,
            opks = req.oneTimePreKeys.take(100).toMutableList(),
            updatedAtEpochMs = now.toEpochMilli()
        )
        return true
    }

    @Synchronized
    override fun getPeerBundlesRls(targetUserId: UUID): PeerBundlesResponse? {
        telefamRepo.findUserByIdRls(targetUserId) ?: return null
        val list = bundles.values.filter { it.userId == targetUserId }.map { b ->
            val opk = if (b.opks.isNotEmpty()) b.opks.removeAt(0) else null
            PeerDeviceBundleDto(
                userId = targetUserId.toString(),
                deviceId = b.deviceId,
                registrationId = b.registrationId,
                identityKeyB64 = b.identityKeyB64,
                signedPreKeyId = b.signedPreKeyId,
                signedPreKeyB64 = b.signedPreKeyB64,
                signedPreKeySigB64 = b.signedPreKeySigB64,
                oneTimePreKey = opk,
                kyberPreKeyId = b.kyberPreKeyId.takeIf { it > 0 },
                kyberPreKeyB64 = b.kyberPreKeyB64,
                kyberPreKeySigB64 = b.kyberPreKeySigB64
            )
        }
        return PeerBundlesResponse(targetUserId.toString(), list)
    }

    @Synchronized
    override fun upsertKeyBackupRls(userId: UUID, req: UpsertKeyBackupRequest, now: Instant): Long {
        val ts = now.toEpochMilli()
        backups[userId] = StoredBackup(
            encryptedBlobB64 = req.encryptedBlobB64,
            saltB64 = req.saltB64,
            kdfIterations = req.kdfIterations.coerceIn(50_000, 500_000),
            backupVersion = req.backupVersion.coerceIn(1, 10),
            updatedAtEpochMs = ts
        )
        return ts
    }

    @Synchronized
    override fun recoverKeyBackupRls(userId: UUID, now: Instant): Pair<KeyBackupEnvelopeResponse?, Long?> {
        val entries = recoverAttempts.getOrPut(userId) { mutableListOf() }
        val windowStart = now.minusSeconds(3600)
        entries.removeIf { !it.isAfter(windowStart) }
        if (entries.size >= 5) {
            val exp = (entries.minOrNull() ?: now).plusSeconds(3600)
            val retry = (exp.epochSecond - now.epochSecond).coerceAtLeast(1L)
            return null to retry
        }
        entries.add(now)
        val stored = backups[userId] ?: return KeyBackupEnvelopeResponse(exists = false) to null
        return KeyBackupEnvelopeResponse(
            exists = true,
            encryptedBlobB64 = stored.encryptedBlobB64,
            saltB64 = stored.saltB64,
            kdfIterations = stored.kdfIterations,
            backupVersion = stored.backupVersion,
            updatedAtEpochMs = stored.updatedAtEpochMs
        ) to null
    }

    @Synchronized
    override fun openDirectChatRls(viewerId: UUID, targetUserId: UUID, now: Instant): ChatOpenResult {
        if (viewerId == targetUserId) return ChatOpenResult.InvalidTarget
        val peer = telefamRepo.findUserByIdRls(targetUserId) ?: return ChatOpenResult.NotFound
        val key = directPairKey(viewerId, targetUserId)
        val existingId = pairToConv[key]
        val blockedByViewer = telefamRepo.isBlockedBetween(viewerId, targetUserId)
        if (existingId == null && blockedByViewer) {
            return ChatOpenResult.Blocked
        }
        val convId = existingId ?: UUID.randomUUID().also { id ->
            conversations[id] = StoredConversation(
                id = id,
                directPairKey = key,
                userA = viewerId,
                userB = targetUserId,
                lastMessageAtEpochMs = now.toEpochMilli()
            )
            pairToConv[key] = id
            participants[id to viewerId] = StoredParticipant()
            participants[id to targetUserId] = StoredParticipant()
        }
        val conv = conversations[convId]!!
        val viewerState = participants[convId to viewerId] ?: StoredParticipant()
        val profileViewerBlocked = telefamRepo.getPublicProfileRls(viewerId, targetUserId, now) as? PublicProfileResult.Found
        return ChatOpenResult.Opened(
            chat = OpenDirectChatResponse(
                conversationId = convId.toString(),
                peerUserId = targetUserId.toString(),
                peerDisplayName = peer.displayName,
                peerCustomNickname = telefamRepo.getCustomNickname(viewerId, targetUserId),
                peerUsername = peer.username,
                peerAvatarUrl = primitives.signMediaUrl(peer.avatarUrl),
                peerIsOnline = realtimeHub.isUserOnline(targetUserId),
                peerLastSeenEpochMs = peer.updatedAt.toEpochMilli(),
                peerIdentityKeyB64 = peerIdentityKey(targetUserId),
                isMuted = viewerState.isMuted,
                disappearingTtlSec = conv.disappearingTtlSec,
                isBlockedByViewer = profileViewerBlocked?.profile?.isBlockedByViewer ?: false,
                hasBlockedViewer = profileViewerBlocked?.profile?.hasBlockedViewer ?: false,
                unreadCount = viewerState.unreadCount
            ),
            peerUserId = targetUserId
        )
    }

    @Synchronized
    override fun listChatsRls(
        viewerId: UUID,
        query: String,
        beforeEpochMs: Long,
        limit: Int,
        now: Instant
    ): ChatsPageResponse {
        pruneExpired(now)
        val cleanQ = primitives.sanitizeSearchQuery(query).lowercase()
        val safeLimit = limit.coerceIn(1, 50)
        val items = mutableListOf<ChatConversationSummaryDto>()
        var totalUnread = 0

        for ((convId, conv) in conversations) {
            if (conv.userA != viewerId && conv.userB != viewerId) continue
            val pState = participants[convId to viewerId] ?: continue
            totalUnread += pState.unreadCount
            val peerId = if (conv.userA == viewerId) conv.userB else conv.userA
            val peer = telefamRepo.findUserByIdRls(peerId) ?: continue
            val nick = telefamRepo.getCustomNickname(viewerId, peerId)
            if (cleanQ.isNotBlank()) {
                val matches = peer.displayName.lowercase().contains(cleanQ) ||
                    peer.username.lowercase().contains(cleanQ) ||
                    (nick?.lowercase()?.contains(cleanQ) == true)
                if (!matches) continue
            }
            val lastMsg = messages[convId]?.lastOrNull()
            val effectiveTs = lastMsg?.createdAtEpochMs ?: conv.lastMessageAtEpochMs
            if (beforeEpochMs > 0L && effectiveTs >= beforeEpochMs) continue
            val profileStatus = telefamRepo.getPublicProfileRls(viewerId, peerId, now) as? PublicProfileResult.Found
            items.add(
                ChatConversationSummaryDto(
                    conversationId = convId.toString(),
                    kind = "DIRECT",
                    peerUserId = peerId.toString(),
                    peerDisplayName = peer.displayName,
                    peerCustomNickname = nick,
                    peerUsername = peer.username,
                    peerAvatarUrl = primitives.signMediaUrl(peer.avatarUrl),
                    peerIsOnline = realtimeHub.isUserOnline(peerId),
                    peerLastSeenEpochMs = peer.updatedAt.toEpochMilli(),
                    peerIdentityKeyB64 = peerIdentityKey(peerId),
                    lastMessageId = lastMsg?.id,
                    lastMessageType = lastMsg?.envelopeType,
                    lastMessageCiphertextB64 = lastMsg?.ciphertextB64,
                    lastMessageSignalType = lastMsg?.signalMessageType ?: 3,
                    lastMessageSenderId = lastMsg?.senderId,
                    lastMessageStickerTitle = lastMsg?.stickerTitle,
                    lastMessageSeq = lastMsg?.seq ?: conv.lastMessageSeq,
                    lastMessageAtEpochMs = effectiveTs,
                    lastMessageRead = lastMsg?.isRead ?: false,
                    lastMessageViewOnce = lastMsg?.viewOnce ?: false,
                    unreadCount = pState.unreadCount,
                    isMuted = pState.isMuted,
                    disappearingTtlSec = conv.disappearingTtlSec,
                    isBlockedByViewer = profileStatus?.profile?.isBlockedByViewer ?: false,
                    hasBlockedViewer = profileStatus?.profile?.hasBlockedViewer ?: false
                )
            )
        }
        val sorted = items.sortedByDescending { it.lastMessageAtEpochMs }
        val page = sorted.take(safeLimit)
        val nextBefore = page.lastOrNull()?.lastMessageAtEpochMs ?: 0L
        return ChatsPageResponse(
            items = page,
            totalUnreadCount = totalUnread,
            nextBeforeEpochMs = nextBefore,
            hasMore = sorted.size > safeLimit,
            serverEpochMs = now.toEpochMilli()
        )
    }

    @Synchronized
    override fun listMessagesRls(
        viewerId: UUID,
        conversationId: UUID,
        beforeSeq: Long,
        limit: Int,
        now: Instant
    ): ChatMessagesPageResponse? {
        pruneExpired(now)
        if (!participants.containsKey(conversationId to viewerId)) return null
        val safeLimit = limit.coerceIn(1, 50)
        val all = messages[conversationId].orEmpty()
            .filter { beforeSeq <= 0L || it.seq < beforeSeq }
            .sortedBy { it.seq }
        val hasMore = all.size > safeLimit
        val slice = if (all.size > safeLimit) all.takeLast(safeLimit) else all
        val nextBeforeSeq = slice.firstOrNull()?.seq ?: 0L
        return ChatMessagesPageResponse(
            conversationId = conversationId.toString(),
            items = slice,
            nextBeforeSeq = nextBeforeSeq,
            hasMore = hasMore,
            serverEpochMs = now.toEpochMilli()
        )
    }

    @Synchronized
    override fun sendMessageRls(
        senderId: UUID,
        conversationId: UUID,
        req: SendMessageRequest,
        now: Instant
    ): SendMessageResult {
        val conv = conversations[conversationId] ?: return SendMessageResult.NotFound
        if (conv.userA != senderId && conv.userB != senderId) return SendMessageResult.Forbidden
        val recipientId = if (conv.userA == senderId) conv.userB else conv.userA
        if (telefamRepo.isBlockedBetween(senderId, recipientId)) return SendMessageResult.Blocked

        val cleanClientId = primitives.sanitizeIdempotencyKey(req.clientMessageId) ?: return SendMessageResult.InvalidInput
        val envType = req.envelopeType.trim().uppercase()
        if (envType !in setOf("TEXT", "STICKER", "GIF", "CLIP", "VOICE")) return SendMessageResult.InvalidInput
        if (req.ciphertextB64.isBlank() || req.ciphertextB64.length > 65_536) return SendMessageResult.InvalidInput

        idempotency[senderId to cleanClientId]?.let { existing ->
            return SendMessageResult.Sent(
                message = existing,
                recipientUserId = recipientId,
                senderTotalUnread = computeTotalUnread(senderId),
                recipientTotalUnread = computeTotalUnread(recipientId)
            )
        }

        val seq = conv.lastMessageSeq + 1L
        conv.lastMessageSeq = seq
        conv.lastMessageAtEpochMs = now.toEpochMilli()
        val expiresAt = if (conv.disappearingTtlSec > 0L) now.plusSeconds(conv.disappearingTtlSec).toEpochMilli() else null

        val dto = ChatMessageDto(
            id = UUID.randomUUID().toString(),
            conversationId = conversationId.toString(),
            senderId = senderId.toString(),
            senderDeviceId = req.senderDeviceId.take(64),
            recipientUserId = recipientId.toString(),
            clientMessageId = cleanClientId,
            seq = seq,
            envelopeType = envType,
            ciphertextB64 = req.ciphertextB64,
            signalMessageType = req.signalMessageType,
            mediaUrl = req.mediaUrl,
            mediaMime = req.mediaMime,
            stickerId = req.stickerId,
            stickerTitle = req.stickerTitle?.take(80),
            durationMs = req.durationMs.coerceIn(0, 600_000),
            waveformCsv = req.waveformCsv?.take(256),
            viewOnce = req.viewOnce,
            viewOnceConsumed = false,
            isDelivered = true,
            isRead = false,
            expiresAtEpochMs = expiresAt,
            createdAtEpochMs = now.toEpochMilli()
        )
        messages.getOrPut(conversationId) { mutableListOf() }.add(dto)
        idempotency[senderId to cleanClientId] = dto
        val recipientPart = participants.getOrPut(conversationId to recipientId) { StoredParticipant() }
        recipientPart.unreadCount += 1

        return SendMessageResult.Sent(
            message = dto,
            recipientUserId = recipientId,
            senderTotalUnread = computeTotalUnread(senderId),
            recipientTotalUnread = computeTotalUnread(recipientId)
        )
    }

    @Synchronized
    override fun markReadRls(viewerId: UUID, conversationId: UUID, upToSeq: Long, now: Instant): Pair<UUID, Int>? {
        val conv = conversations[conversationId] ?: return null
        val part = participants[conversationId to viewerId] ?: return null
        if (upToSeq > part.lastReadSeq) part.lastReadSeq = upToSeq
        part.unreadCount = 0
        val list = messages[conversationId]
        if (list != null) {
            for (i in list.indices) {
                val m = list[i]
                if (m.recipientUserId == viewerId.toString() && m.seq <= upToSeq && !m.isRead) {
                    list[i] = m.copy(isRead = true)
                }
            }
        }
        val peerId = if (conv.userA == viewerId) conv.userB else conv.userA
        return peerId to computeTotalUnread(viewerId)
    }

    @Synchronized
    override fun updateChatSettingsRls(
        viewerId: UUID,
        conversationId: UUID,
        req: UpdateChatSettingsRequest,
        now: Instant
    ): Pair<ChatSettingsResponse, UUID>? {
        val conv = conversations[conversationId] ?: return null
        val part = participants[conversationId to viewerId] ?: return null
        if (req.isMuted != null) part.isMuted = req.isMuted
        if (req.disappearingTtlSec != null && req.disappearingTtlSec in setOf(0L, 86_400L, 604_800L, 2_592_000L)) {
            conv.disappearingTtlSec = req.disappearingTtlSec
        }
        val peerId = if (conv.userA == viewerId) conv.userB else conv.userA
        return ChatSettingsResponse(
            conversationId = conversationId.toString(),
            isMuted = part.isMuted,
            disappearingTtlSec = conv.disappearingTtlSec,
            serverEpochMs = now.toEpochMilli()
        ) to peerId
    }

    @Synchronized
    override fun registerVoiceBlobRls(
        blobId: UUID,
        conversationId: UUID,
        uploaderId: UUID,
        storageKey: String,
        mimeType: String,
        byteSize: Long,
        viewOnce: Boolean
    ): Boolean {
        if (!participants.containsKey(conversationId to uploaderId)) return false
        voiceBlobs[blobId] = VoiceBlobRecord(blobId, conversationId, uploaderId, storageKey, mimeType, byteSize, viewOnce, null)
        return true
    }

    @Synchronized
    override fun findVoiceBlobForParticipantRls(viewerId: UUID, conversationId: UUID, blobId: UUID): VoiceBlobRecord? {
        if (!participants.containsKey(conversationId to viewerId)) return null
        val blob = voiceBlobs[blobId] ?: return null
        if (blob.conversationId != conversationId) return null
        return blob
    }

    @Synchronized
    override fun consumeViewOnceRls(viewerId: UUID, conversationId: UUID, messageId: UUID, now: Instant): ViewOnceConsumeResult {
        if (!participants.containsKey(conversationId to viewerId)) return ViewOnceConsumeResult.Forbidden
        val list = messages[conversationId] ?: return ViewOnceConsumeResult.NotFound
        val idx = list.indexOfFirst { it.id == messageId.toString() }
        if (idx < 0) return ViewOnceConsumeResult.NotFound
        val target = list[idx]
        if (target.recipientUserId != viewerId.toString()) return ViewOnceConsumeResult.Forbidden
        var storageKey: String? = null
        val blobUuid = target.mediaUrl?.substringAfterLast("/")?.substringBefore("?")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (blobUuid != null) {
            voiceBlobs[blobUuid]?.let { b ->
                storageKey = b.storageKey
                voiceBlobs[blobUuid] = b.copy(consumedAt = now)
            }
        }
        list[idx] = target.copy(viewOnceConsumed = true, ciphertextB64 = "", mediaUrl = null)
        return ViewOnceConsumeResult.Consumed(
            messageId = messageId,
            senderId = UUID.fromString(target.senderId),
            recipientId = viewerId,
            mediaStorageKey = storageKey
        )
    }

    @Synchronized
    override fun listSharedMediaRls(
        viewerId: UUID,
        conversationId: UUID,
        kind: String,
        limit: Int,
        offset: Int
    ): SharedMediaPageResponse? {
        if (!participants.containsKey(conversationId to viewerId)) return null
        val cleanKind = kind.trim().uppercase().let { if (it in setOf("MEDIA", "LINKS", "DOCS")) it else "MEDIA" }
        val filtered = messages[conversationId].orEmpty()
            .filter { msg ->
                when (cleanKind) {
                    "MEDIA" -> msg.envelopeType in setOf("GIF", "STICKER", "CLIP", "VOICE")
                    else -> false
                }
            }
            .sortedByDescending { it.createdAtEpochMs }
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val sliced = filtered.drop(safeOffset).take(safeLimit).map { m ->
            SharedMediaItemDto(
                messageId = m.id,
                envelopeType = m.envelopeType,
                kind = cleanKind,
                title = m.stickerTitle ?: if (m.envelopeType == "VOICE") "Voice message" else m.envelopeType,
                mediaUrl = if (m.viewOnceConsumed) null else m.mediaUrl,
                mediaMime = m.mediaMime,
                viewOnce = m.viewOnce,
                viewOnceConsumed = m.viewOnceConsumed,
                createdAtEpochMs = m.createdAtEpochMs
            )
        }
        return SharedMediaPageResponse(conversationId.toString(), cleanKind, sliced, filtered.size)
    }

    @Synchronized
    override fun getConversationPeerRls(viewerId: UUID, conversationId: UUID): UUID? {
        val conv = conversations[conversationId] ?: return null
        if (conv.userA == viewerId) return conv.userB
        if (conv.userB == viewerId) return conv.userA
        return null
    }

    @Synchronized
    override fun isParticipantRls(viewerId: UUID, conversationId: UUID): Boolean =
        participants.containsKey(conversationId to viewerId)

    private fun pruneExpired(now: Instant) {
        val nowMs = now.toEpochMilli()
        messages.values.forEach { list ->
            list.removeIf { it.expiresAtEpochMs != null && it.expiresAtEpochMs <= nowMs }
        }
    }

    private fun computeTotalUnread(userId: UUID): Int =
        participants.entries
            .filter { it.key.second == userId }
            .sumOf { it.value.unreadCount }
}

class PostgresChatRepository(
    private val dataSource: DataSource,
    private val telefamRepo: TelefamRepository,
    private val primitives: SecurityPrimitives,
    private val realtimeHub: TelefamRealtimeHub
) : ChatRepository {

    private fun <T> withServiceRole(block: (Connection) -> T): T {
        dataSource.connection.use { conn ->
            try {
                conn.prepareStatement("SELECT set_config('app.service_role', 'telefam_auth_engine', true)").use { it.execute() }
                val res = block(conn)
                conn.commit()
                return res
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
    }

    private fun <T> withUserRls(userId: UUID, block: (Connection) -> T): T {
        dataSource.connection.use { conn ->
            try {
                conn.prepareStatement("SELECT set_config('app.service_role', '', true)").use { it.execute() }
                conn.prepareStatement("SELECT set_config('app.current_user_id', ?, true)").use { s ->
                    s.setString(1, userId.toString())
                    s.execute()
                }
                val res = block(conn)
                conn.commit()
                return res
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
    }

    private fun directPairKey(a: UUID, b: UUID): String {
        val sa = a.toString()
        val sb = b.toString()
        return if (sa < sb) "$sa:$sb" else "$sb:$sa"
    }

    override fun publishPreKeyBundleRls(userId: UUID, req: PublishPreKeyBundleRequest, now: Instant): Boolean =
        withUserRls(userId) { conn ->
            if (req.deviceId.isBlank() || req.identityKeyB64.isBlank()) return@withUserRls false
            val devId = req.deviceId.take(64)
            conn.prepareStatement(
                """
                INSERT INTO e2ee_device_bundles (
                    user_id, device_id, registration_id, identity_key_b64,
                    signed_prekey_id, signed_prekey_b64, signed_prekey_sig_b64,
                    kyber_prekey_id, kyber_prekey_b64, kyber_prekey_sig_b64, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id, device_id) DO UPDATE SET
                    registration_id = EXCLUDED.registration_id,
                    identity_key_b64 = EXCLUDED.identity_key_b64,
                    signed_prekey_id = EXCLUDED.signed_prekey_id,
                    signed_prekey_b64 = EXCLUDED.signed_prekey_b64,
                    signed_prekey_sig_b64 = EXCLUDED.signed_prekey_sig_b64,
                    kyber_prekey_id = EXCLUDED.kyber_prekey_id,
                    kyber_prekey_b64 = EXCLUDED.kyber_prekey_b64,
                    kyber_prekey_sig_b64 = EXCLUDED.kyber_prekey_sig_b64,
                    updated_at = EXCLUDED.updated_at
                """.trimIndent()
            ).use { s ->
                s.setObject(1, userId)
                s.setString(2, devId)
                s.setInt(3, req.registrationId)
                s.setString(4, req.identityKeyB64)
                s.setInt(5, req.signedPreKeyId)
                s.setString(6, req.signedPreKeyB64)
                s.setString(7, req.signedPreKeySigB64)
                s.setInt(8, req.kyberPreKeyId)
                s.setString(9, req.kyberPreKeyB64)
                s.setString(10, req.kyberPreKeySigB64)
                s.setTimestamp(11, Timestamp.from(now))
                s.executeUpdate()
            }
            for (opk in req.oneTimePreKeys.take(100)) {
                conn.prepareStatement(
                    """
                    INSERT INTO e2ee_one_time_prekeys (user_id, device_id, key_id, public_key_b64, created_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (user_id, device_id, key_id) DO NOTHING
                    """.trimIndent()
                ).use { s ->
                    s.setObject(1, userId)
                    s.setString(2, devId)
                    s.setInt(3, opk.keyId)
                    s.setString(4, opk.publicKeyB64)
                    s.setTimestamp(5, Timestamp.from(now))
                    s.executeUpdate()
                }
            }
            true
        }

    override fun getPeerBundlesRls(targetUserId: UUID): PeerBundlesResponse? = withServiceRole { conn ->
        val exists = conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { it.next() }
        }
        if (!exists) return@withServiceRole null

        val list = mutableListOf<PeerDeviceBundleDto>()
        conn.prepareStatement(
            """
            SELECT device_id, registration_id, identity_key_b64, signed_prekey_id, signed_prekey_b64,
                   signed_prekey_sig_b64, kyber_prekey_id, kyber_prekey_b64, kyber_prekey_sig_b64
            FROM e2ee_device_bundles
            WHERE user_id = ?
            ORDER BY updated_at DESC
            """.trimIndent()
        ).use { s ->
            s.setObject(1, targetUserId)
            s.executeQuery().use { rs ->
                while (rs.next()) {
                    val devId = rs.getString(1)
                    var opkDto: OneTimePreKeyDto? = null
                    conn.prepareStatement(
                        """
                        SELECT id, key_id, public_key_b64 FROM e2ee_one_time_prekeys
                        WHERE user_id = ? AND device_id = ? AND consumed_at IS NULL
                        ORDER BY id ASC LIMIT 1 FOR UPDATE SKIP LOCKED
                        """.trimIndent()
                    ).use { opkStmt ->
                        opkStmt.setObject(1, targetUserId)
                        opkStmt.setString(2, devId)
                        opkStmt.executeQuery().use { ors ->
                            if (ors.next()) {
                                val opkRowId = ors.getLong(1)
                                opkDto = OneTimePreKeyDto(ors.getInt(2), ors.getString(3))
                                conn.prepareStatement("UPDATE e2ee_one_time_prekeys SET consumed_at = now() WHERE id = ?").use { upd ->
                                    upd.setLong(1, opkRowId)
                                    upd.executeUpdate()
                                }
                            }
                        }
                    }
                    val kyberId = rs.getInt(7)
                    list.add(
                        PeerDeviceBundleDto(
                            userId = targetUserId.toString(),
                            deviceId = devId,
                            registrationId = rs.getInt(2),
                            identityKeyB64 = rs.getString(3),
                            signedPreKeyId = rs.getInt(4),
                            signedPreKeyB64 = rs.getString(5),
                            signedPreKeySigB64 = rs.getString(6),
                            oneTimePreKey = opkDto,
                            kyberPreKeyId = kyberId.takeIf { it > 0 },
                            kyberPreKeyB64 = rs.getString(8),
                            kyberPreKeySigB64 = rs.getString(9)
                        )
                    )
                }
            }
        }
        PeerBundlesResponse(targetUserId.toString(), list)
    }

    override fun upsertKeyBackupRls(userId: UUID, req: UpsertKeyBackupRequest, now: Instant): Long =
        withUserRls(userId) { conn ->
            conn.prepareStatement(
                """
                INSERT INTO e2ee_key_backups (user_id, encrypted_blob_b64, salt_b64, kdf_iterations, backup_version, failed_attempts, locked_until, updated_at)
                VALUES (?, ?, ?, ?, ?, 0, NULL, ?)
                ON CONFLICT (user_id) DO UPDATE SET
                    encrypted_blob_b64 = EXCLUDED.encrypted_blob_b64,
                    salt_b64 = EXCLUDED.salt_b64,
                    kdf_iterations = EXCLUDED.kdf_iterations,
                    backup_version = EXCLUDED.backup_version,
                    failed_attempts = 0,
                    locked_until = NULL,
                    updated_at = EXCLUDED.updated_at
                """.trimIndent()
            ).use { s ->
                s.setObject(1, userId)
                s.setString(2, req.encryptedBlobB64)
                s.setString(3, req.saltB64)
                s.setInt(4, req.kdfIterations.coerceIn(50_000, 500_000))
                s.setInt(5, req.backupVersion.coerceIn(1, 10))
                s.setTimestamp(6, Timestamp.from(now))
                s.executeUpdate()
            }
            now.toEpochMilli()
        }

    override fun recoverKeyBackupRls(userId: UUID, now: Instant): Pair<KeyBackupEnvelopeResponse?, Long?> {
        val quota = telefamRepo.checkAndConsumeActionQuota(
            actionName = "E2EE_BACKUP_RECOVER",
            keyHash = primitives.hmacSha256Hex(userId.toString()),
            maxPerWindow = 5,
            windowSeconds = 3600L,
            now = now
        )
        if (!quota.allowed) return null to quota.retryAfterSeconds

        return withUserRls(userId) { conn ->
            conn.prepareStatement(
                "SELECT encrypted_blob_b64, salt_b64, kdf_iterations, backup_version, updated_at FROM e2ee_key_backups WHERE user_id = ?"
            ).use { s ->
                s.setObject(1, userId)
                s.executeQuery().use { rs ->
                    if (!rs.next()) {
                        KeyBackupEnvelopeResponse(exists = false) to null
                    } else {
                        KeyBackupEnvelopeResponse(
                            exists = true,
                            encryptedBlobB64 = rs.getString(1),
                            saltB64 = rs.getString(2),
                            kdfIterations = rs.getInt(3),
                            backupVersion = rs.getInt(4),
                            updatedAtEpochMs = rs.getTimestamp(5).toInstant().toEpochMilli()
                        ) to null
                    }
                }
            }
        }
    }

    override fun openDirectChatRls(viewerId: UUID, targetUserId: UUID, now: Instant): ChatOpenResult {
        if (viewerId == targetUserId) return ChatOpenResult.InvalidTarget
        val peer = telefamRepo.findUserByIdRls(targetUserId) ?: return ChatOpenResult.NotFound
        val key = directPairKey(viewerId, targetUserId)
        val blocked = telefamRepo.isBlockedBetween(viewerId, targetUserId)

        val openedTuple = withServiceRole { conn ->
            var existingId: UUID? = null
            var ttl = 0L
            conn.prepareStatement("SELECT id, disappearing_ttl_sec FROM conversations WHERE direct_pair_key = ?").use { s ->
                s.setString(1, key)
                s.executeQuery().use { rs ->
                    if (rs.next()) {
                        existingId = rs.getObject(1, UUID::class.java)
                        ttl = rs.getLong(2)
                    }
                }
            }
            if (existingId == null && blocked) {
                return@withServiceRole null
            }
            val convId = existingId ?: UUID.randomUUID().also { newId ->
                conn.prepareStatement(
                    "INSERT INTO conversations (id, kind, direct_pair_key, last_message_seq, last_message_at, disappearing_ttl_sec, created_at) VALUES (?, 'DIRECT', ?, 0, ?, 0, ?)"
                ).use { ins ->
                    ins.setObject(1, newId)
                    ins.setString(2, key)
                    ins.setTimestamp(3, Timestamp.from(now))
                    ins.setTimestamp(4, Timestamp.from(now))
                    ins.executeUpdate()
                }
                for (uid in listOf(viewerId, targetUserId)) {
                    conn.prepareStatement(
                        "INSERT INTO conversation_participants (conversation_id, user_id, is_muted, last_read_seq, unread_count, joined_at) VALUES (?, ?, FALSE, 0, 0, ?) ON CONFLICT DO NOTHING"
                    ).use { ps ->
                        ps.setObject(1, newId)
                        ps.setObject(2, uid)
                        ps.setTimestamp(3, Timestamp.from(now))
                        ps.executeUpdate()
                    }
                }
            }
            var isMuted = false
            var unread = 0
            conn.prepareStatement("SELECT is_muted, unread_count FROM conversation_participants WHERE conversation_id = ? AND user_id = ?").use { ps ->
                ps.setObject(1, convId)
                ps.setObject(2, viewerId)
                ps.executeQuery().use { rs ->
                    if (rs.next()) {
                        isMuted = rs.getBoolean(1)
                        unread = rs.getInt(2)
                    }
                }
            }
            val peerIdKey = conn.prepareStatement(
                "SELECT identity_key_b64 FROM e2ee_device_bundles WHERE user_id = ? ORDER BY updated_at DESC LIMIT 1"
            ).use { s ->
                s.setObject(1, targetUserId)
                s.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
            }
            Triple(convId, Triple(isMuted, ttl, unread), peerIdKey)
        } ?: return ChatOpenResult.Blocked

        val profileStatus = telefamRepo.getPublicProfileRls(viewerId, targetUserId, now) as? PublicProfileResult.Found
        return ChatOpenResult.Opened(
            chat = OpenDirectChatResponse(
                conversationId = openedTuple.first.toString(),
                peerUserId = targetUserId.toString(),
                peerDisplayName = peer.displayName,
                peerCustomNickname = telefamRepo.getCustomNickname(viewerId, targetUserId),
                peerUsername = peer.username,
                peerAvatarUrl = primitives.signMediaUrl(peer.avatarUrl),
                peerIsOnline = realtimeHub.isUserOnline(targetUserId),
                peerLastSeenEpochMs = peer.updatedAt.toEpochMilli(),
                peerIdentityKeyB64 = openedTuple.third,
                isMuted = openedTuple.second.first,
                disappearingTtlSec = openedTuple.second.second,
                isBlockedByViewer = profileStatus?.profile?.isBlockedByViewer ?: false,
                hasBlockedViewer = profileStatus?.profile?.hasBlockedViewer ?: false,
                unreadCount = openedTuple.second.third
            ),
            peerUserId = targetUserId
        )
    }

    override fun listChatsRls(
        viewerId: UUID,
        query: String,
        beforeEpochMs: Long,
        limit: Int,
        now: Instant
    ): ChatsPageResponse = withServiceRole { conn ->
        conn.prepareStatement("DELETE FROM encrypted_messages WHERE expires_at IS NOT NULL AND expires_at <= ?").use { s ->
            s.setTimestamp(1, Timestamp.from(now))
            s.executeUpdate()
        }
        val cleanQ = primitives.sanitizeSearchQuery(query).lowercase()
        val safeLimit = limit.coerceIn(1, 50)
        val totalUnread = conn.prepareStatement("SELECT COALESCE(SUM(unread_count), 0) FROM conversation_participants WHERE user_id = ?").use { s ->
            s.setObject(1, viewerId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

        val list = mutableListOf<ChatConversationSummaryDto>()
        conn.prepareStatement(
            """
            SELECT c.id, c.disappearing_ttl_sec, c.last_message_at, cp_me.unread_count, cp_me.is_muted,
                   cp_peer.user_id, u.display_name, COALESCE(u.username, 'tele283838'), u.avatar_url, u.updated_at,
                   (SELECT n.nickname FROM user_nicknames n WHERE n.viewer_id = ? AND n.target_user_id = u.id),
                   (SELECT b.identity_key_b64 FROM e2ee_device_bundles b WHERE b.user_id = u.id ORDER BY b.updated_at DESC LIMIT 1),
                   EXISTS(SELECT 1 FROM user_blocks bl WHERE bl.blocker_id = ? AND bl.blocked_id = u.id),
                   EXISTS(SELECT 1 FROM user_blocks bl2 WHERE bl2.blocker_id = u.id AND bl2.blocked_id = ?)
            FROM conversations c
            JOIN conversation_participants cp_me ON cp_me.conversation_id = c.id AND cp_me.user_id = ?
            JOIN conversation_participants cp_peer ON cp_peer.conversation_id = c.id AND cp_peer.user_id <> ?
            JOIN users u ON u.id = cp_peer.user_id
            ORDER BY c.last_message_at DESC
            LIMIT 100
            """.trimIndent()
        ).use { s ->
            s.setObject(1, viewerId)
            s.setObject(2, viewerId)
            s.setObject(3, viewerId)
            s.setObject(4, viewerId)
            s.setObject(5, viewerId)
            s.executeQuery().use { rs ->
                while (rs.next()) {
                    val convId = rs.getObject(1, UUID::class.java)
                    val ttl = rs.getLong(2)
                    val convLastAt = rs.getTimestamp(3).toInstant().toEpochMilli()
                    val unread = rs.getInt(4)
                    val isMuted = rs.getBoolean(5)
                    val peerId = rs.getObject(6, UUID::class.java)
                    val peerName = rs.getString(7)
                    val peerUsername = rs.getString(8)
                    val peerAvatar = primitives.signMediaUrl(rs.getString(9))
                    val peerLastSeen = rs.getTimestamp(10).toInstant().toEpochMilli()
                    val nick = rs.getString(11)
                    val peerIdKey = rs.getString(12)
                    val blockedByViewer = rs.getBoolean(13)
                    val hasBlockedViewer = rs.getBoolean(14)

                    if (cleanQ.isNotBlank()) {
                        val hit = peerName.lowercase().contains(cleanQ) ||
                            peerUsername.lowercase().contains(cleanQ) ||
                            (nick?.lowercase()?.contains(cleanQ) == true)
                        if (!hit) continue
                    }

                    var lastMsgId: String? = null
                    var lastType: String? = null
                    var lastCt: String? = null
                    var lastSigType = 3
                    var lastSender: String? = null
                    var lastStickerTitle: String? = null
                    var lastSeq = 0L
                    var lastAt = convLastAt
                    var lastRead = false
                    var lastVo = false
                    conn.prepareStatement(
                        """
                        SELECT id, envelope_type, ciphertext_b64, signal_message_type, sender_id,
                               sticker_title, seq, created_at, is_read, view_once
                        FROM encrypted_messages
                        WHERE conversation_id = ?
                        ORDER BY seq DESC LIMIT 1
                        """.trimIndent()
                    ).use { ms ->
                        ms.setObject(1, convId)
                        ms.executeQuery().use { mrs ->
                            if (mrs.next()) {
                                lastMsgId = mrs.getObject(1, UUID::class.java).toString()
                                lastType = mrs.getString(2)
                                lastCt = mrs.getString(3)
                                lastSigType = mrs.getInt(4)
                                lastSender = mrs.getObject(5, UUID::class.java).toString()
                                lastStickerTitle = mrs.getString(6)
                                lastSeq = mrs.getLong(7)
                                lastAt = mrs.getTimestamp(8).toInstant().toEpochMilli()
                                lastRead = mrs.getBoolean(9)
                                lastVo = mrs.getBoolean(10)
                            }
                        }
                    }

                    if (beforeEpochMs > 0L && lastAt >= beforeEpochMs) continue
                    list.add(
                        ChatConversationSummaryDto(
                            conversationId = convId.toString(),
                            kind = "DIRECT",
                            peerUserId = peerId.toString(),
                            peerDisplayName = peerName,
                            peerCustomNickname = nick,
                            peerUsername = peerUsername,
                            peerAvatarUrl = peerAvatar,
                            peerIsOnline = realtimeHub.isUserOnline(peerId),
                            peerLastSeenEpochMs = peerLastSeen,
                            peerIdentityKeyB64 = peerIdKey,
                            lastMessageId = lastMsgId,
                            lastMessageType = lastType,
                            lastMessageCiphertextB64 = lastCt,
                            lastMessageSignalType = lastSigType,
                            lastMessageSenderId = lastSender,
                            lastMessageStickerTitle = lastStickerTitle,
                            lastMessageSeq = lastSeq,
                            lastMessageAtEpochMs = lastAt,
                            lastMessageRead = lastRead,
                            lastMessageViewOnce = lastVo,
                            unreadCount = unread,
                            isMuted = isMuted,
                            disappearingTtlSec = ttl,
                            isBlockedByViewer = blockedByViewer,
                            hasBlockedViewer = hasBlockedViewer
                        )
                    )
                }
            }
        }
        val sorted = list.sortedByDescending { it.lastMessageAtEpochMs }
        val page = sorted.take(safeLimit)
        ChatsPageResponse(
            items = page,
            totalUnreadCount = totalUnread,
            nextBeforeEpochMs = page.lastOrNull()?.lastMessageAtEpochMs ?: 0L,
            hasMore = sorted.size > safeLimit,
            serverEpochMs = now.toEpochMilli()
        )
    }

    override fun listMessagesRls(
        viewerId: UUID,
        conversationId: UUID,
        beforeSeq: Long,
        limit: Int,
        now: Instant
    ): ChatMessagesPageResponse? = withUserRls(viewerId) { conn ->
        if (!checkParticipantConn(conn, viewerId, conversationId)) return@withUserRls null
        val safeLimit = limit.coerceIn(1, 50)
        val rows = mutableListOf<ChatMessageDto>()
        val sql = if (beforeSeq > 0L) {
            """
            SELECT id, conversation_id, sender_id, sender_device_id, recipient_user_id, client_msg_id, seq,
                   envelope_type, ciphertext_b64, signal_message_type, media_url, media_mime, sticker_id,
                   sticker_title, duration_ms, waveform_csv, view_once, view_once_consumed_at,
                   is_delivered, is_read, expires_at, created_at
            FROM encrypted_messages
            WHERE conversation_id = ? AND seq < ? AND (expires_at IS NULL OR expires_at > ?)
            ORDER BY seq DESC LIMIT ?
            """.trimIndent()
        } else {
            """
            SELECT id, conversation_id, sender_id, sender_device_id, recipient_user_id, client_msg_id, seq,
                   envelope_type, ciphertext_b64, signal_message_type, media_url, media_mime, sticker_id,
                   sticker_title, duration_ms, waveform_csv, view_once, view_once_consumed_at,
                   is_delivered, is_read, expires_at, created_at
            FROM encrypted_messages
            WHERE conversation_id = ? AND (expires_at IS NULL OR expires_at > ?)
            ORDER BY seq DESC LIMIT ?
            """.trimIndent()
        }
        conn.prepareStatement(sql).use { s ->
            var idx = 1
            s.setObject(idx++, conversationId)
            if (beforeSeq > 0L) s.setLong(idx++, beforeSeq)
            s.setTimestamp(idx++, Timestamp.from(now))
            s.setInt(idx, safeLimit + 1)
            s.executeQuery().use { rs ->
                while (rs.next()) {
                    rows.add(mapMessage(rs))
                }
            }
        }
        val hasMore = rows.size > safeLimit
        val ordered = rows.take(safeLimit).reversed()
        ChatMessagesPageResponse(
            conversationId = conversationId.toString(),
            items = ordered,
            nextBeforeSeq = ordered.firstOrNull()?.seq ?: 0L,
            hasMore = hasMore,
            serverEpochMs = now.toEpochMilli()
        )
    }

    override fun sendMessageRls(
        senderId: UUID,
        conversationId: UUID,
        req: SendMessageRequest,
        now: Instant
    ): SendMessageResult {
        val cleanClientId = primitives.sanitizeIdempotencyKey(req.clientMessageId) ?: return SendMessageResult.InvalidInput
        val envType = req.envelopeType.trim().uppercase()
        if (envType !in setOf("TEXT", "STICKER", "GIF", "CLIP", "VOICE")) return SendMessageResult.InvalidInput
        if (req.ciphertextB64.isBlank() || req.ciphertextB64.length > 65_536) return SendMessageResult.InvalidInput

        return withServiceRole { conn ->
            val participants = mutableListOf<UUID>()
            conn.prepareStatement("SELECT user_id FROM conversation_participants WHERE conversation_id = ?").use { s ->
                s.setObject(1, conversationId)
                s.executeQuery().use { rs ->
                    while (rs.next()) participants.add(rs.getObject(1, UUID::class.java))
                }
            }
            if (participants.isEmpty()) return@withServiceRole SendMessageResult.NotFound
            if (senderId !in participants) return@withServiceRole SendMessageResult.Forbidden
            val recipientId = participants.first { it != senderId }
            if (telefamRepo.isBlockedBetween(senderId, recipientId)) return@withServiceRole SendMessageResult.Blocked

            conn.prepareStatement(
                """
                SELECT id, conversation_id, sender_id, sender_device_id, recipient_user_id, client_msg_id, seq,
                       envelope_type, ciphertext_b64, signal_message_type, media_url, media_mime, sticker_id,
                       sticker_title, duration_ms, waveform_csv, view_once, view_once_consumed_at,
                       is_delivered, is_read, expires_at, created_at
                FROM encrypted_messages WHERE sender_id = ? AND client_msg_id = ?
                """.trimIndent()
            ).use { s ->
                s.setObject(1, senderId)
                s.setString(2, cleanClientId)
                s.executeQuery().use { rs ->
                    if (rs.next()) {
                        val existing = mapMessage(rs)
                        return@withServiceRole SendMessageResult.Sent(
                            existing,
                            recipientId,
                            totalUnreadConn(conn, senderId),
                            totalUnreadConn(conn, recipientId)
                        )
                    }
                }
            }

            var seq = 1L
            var ttl = 0L
            conn.prepareStatement(
                "UPDATE conversations SET last_message_seq = last_message_seq + 1, last_message_at = ? WHERE id = ? RETURNING last_message_seq, disappearing_ttl_sec"
            ).use { s ->
                s.setTimestamp(1, Timestamp.from(now))
                s.setObject(2, conversationId)
                s.executeQuery().use { rs ->
                    if (rs.next()) {
                        seq = rs.getLong(1)
                        ttl = rs.getLong(2)
                    }
                }
            }

            val msgId = UUID.randomUUID()
            val expiresTs = if (ttl > 0L) Timestamp.from(now.plusSeconds(ttl)) else null
            conn.prepareStatement(
                """
                INSERT INTO encrypted_messages (
                    id, conversation_id, sender_id, sender_device_id, recipient_user_id, client_msg_id, seq,
                    envelope_type, ciphertext_b64, signal_message_type, media_url, media_mime, sticker_id,
                    sticker_title, duration_ms, waveform_csv, view_once, is_delivered, is_read, expires_at, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, FALSE, ?, ?)
                """.trimIndent()
            ).use { s ->
                s.setObject(1, msgId)
                s.setObject(2, conversationId)
                s.setObject(3, senderId)
                s.setString(4, req.senderDeviceId.take(64))
                s.setObject(5, recipientId)
                s.setString(6, cleanClientId)
                s.setLong(7, seq)
                s.setString(8, envType)
                s.setString(9, req.ciphertextB64)
                s.setInt(10, req.signalMessageType)
                s.setString(11, req.mediaUrl)
                s.setString(12, req.mediaMime)
                s.setString(13, req.stickerId)
                s.setString(14, req.stickerTitle?.take(80))
                s.setInt(15, req.durationMs.coerceIn(0, 600_000))
                s.setString(16, req.waveformCsv?.take(256))
                s.setBoolean(17, req.viewOnce)
                if (expiresTs != null) s.setTimestamp(18, expiresTs) else s.setNull(18, java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                s.setTimestamp(19, Timestamp.from(now))
                s.executeUpdate()
            }

            conn.prepareStatement(
                "UPDATE conversation_participants SET unread_count = unread_count + 1 WHERE conversation_id = ? AND user_id = ?"
            ).use { s ->
                s.setObject(1, conversationId)
                s.setObject(2, recipientId)
                s.executeUpdate()
            }

            val dto = ChatMessageDto(
                id = msgId.toString(),
                conversationId = conversationId.toString(),
                senderId = senderId.toString(),
                senderDeviceId = req.senderDeviceId.take(64),
                recipientUserId = recipientId.toString(),
                clientMessageId = cleanClientId,
                seq = seq,
                envelopeType = envType,
                ciphertextB64 = req.ciphertextB64,
                signalMessageType = req.signalMessageType,
                mediaUrl = req.mediaUrl,
                mediaMime = req.mediaMime,
                stickerId = req.stickerId,
                stickerTitle = req.stickerTitle?.take(80),
                durationMs = req.durationMs.coerceIn(0, 600_000),
                waveformCsv = req.waveformCsv?.take(256),
                viewOnce = req.viewOnce,
                viewOnceConsumed = false,
                isDelivered = true,
                isRead = false,
                expiresAtEpochMs = expiresTs?.toInstant()?.toEpochMilli(),
                createdAtEpochMs = now.toEpochMilli()
            )
            SendMessageResult.Sent(dto, recipientId, totalUnreadConn(conn, senderId), totalUnreadConn(conn, recipientId))
        }
    }

    override fun markReadRls(viewerId: UUID, conversationId: UUID, upToSeq: Long, now: Instant): Pair<UUID, Int>? =
        withServiceRole { conn ->
            if (!checkParticipantConn(conn, viewerId, conversationId)) return@withServiceRole null
            conn.prepareStatement(
                "UPDATE conversation_participants SET last_read_seq = GREATEST(last_read_seq, ?), unread_count = 0 WHERE conversation_id = ? AND user_id = ?"
            ).use { s ->
                s.setLong(1, upToSeq)
                s.setObject(2, conversationId)
                s.setObject(3, viewerId)
                s.executeUpdate()
            }
            conn.prepareStatement(
                "UPDATE encrypted_messages SET is_read = TRUE WHERE conversation_id = ? AND recipient_user_id = ? AND seq <= ?"
            ).use { s ->
                s.setObject(1, conversationId)
                s.setObject(2, viewerId)
                s.setLong(3, upToSeq)
                s.executeUpdate()
            }
            val peerId = peerIdConn(conn, viewerId, conversationId) ?: return@withServiceRole null
            peerId to totalUnreadConn(conn, viewerId)
        }

    override fun updateChatSettingsRls(
        viewerId: UUID,
        conversationId: UUID,
        req: UpdateChatSettingsRequest,
        now: Instant
    ): Pair<ChatSettingsResponse, UUID>? = withServiceRole { conn ->
        if (!checkParticipantConn(conn, viewerId, conversationId)) return@withServiceRole null
        if (req.isMuted != null) {
            conn.prepareStatement(
                "UPDATE conversation_participants SET is_muted = ? WHERE conversation_id = ? AND user_id = ?"
            ).use { s ->
                s.setBoolean(1, req.isMuted)
                s.setObject(2, conversationId)
                s.setObject(3, viewerId)
                s.executeUpdate()
            }
        }
        if (req.disappearingTtlSec != null && req.disappearingTtlSec in setOf(0L, 86_400L, 604_800L, 2_592_000L)) {
            conn.prepareStatement("UPDATE conversations SET disappearing_ttl_sec = ? WHERE id = ?").use { s ->
                s.setLong(1, req.disappearingTtlSec)
                s.setObject(2, conversationId)
                s.executeUpdate()
            }
        }
        var isMuted = false
        conn.prepareStatement("SELECT is_muted FROM conversation_participants WHERE conversation_id = ? AND user_id = ?").use { s ->
            s.setObject(1, conversationId)
            s.setObject(2, viewerId)
            s.executeQuery().use { rs -> if (rs.next()) isMuted = rs.getBoolean(1) }
        }
        var ttl = 0L
        conn.prepareStatement("SELECT disappearing_ttl_sec FROM conversations WHERE id = ?").use { s ->
            s.setObject(1, conversationId)
            s.executeQuery().use { rs -> if (rs.next()) ttl = rs.getLong(1) }
        }
        val peerId = peerIdConn(conn, viewerId, conversationId) ?: return@withServiceRole null
        ChatSettingsResponse(conversationId.toString(), isMuted, ttl, now.toEpochMilli()) to peerId
    }

    override fun registerVoiceBlobRls(
        blobId: UUID,
        conversationId: UUID,
        uploaderId: UUID,
        storageKey: String,
        mimeType: String,
        byteSize: Long,
        viewOnce: Boolean
    ): Boolean = withUserRls(uploaderId) { conn ->
        if (!checkParticipantConn(conn, uploaderId, conversationId)) return@withUserRls false
        conn.prepareStatement(
            "INSERT INTO encrypted_voice_blobs (id, conversation_id, uploader_id, storage_key, mime_type, byte_size, view_once) VALUES (?, ?, ?, ?, ?, ?, ?)"
        ).use { s ->
            s.setObject(1, blobId)
            s.setObject(2, conversationId)
            s.setObject(3, uploaderId)
            s.setString(4, storageKey)
            s.setString(5, mimeType)
            s.setLong(6, byteSize)
            s.setBoolean(7, viewOnce)
            s.executeUpdate()
        }
        true
    }

    override fun findVoiceBlobForParticipantRls(viewerId: UUID, conversationId: UUID, blobId: UUID): VoiceBlobRecord? =
        withUserRls(viewerId) { conn ->
            if (!checkParticipantConn(conn, viewerId, conversationId)) return@withUserRls null
            conn.prepareStatement(
                "SELECT id, conversation_id, uploader_id, storage_key, mime_type, byte_size, view_once, consumed_at FROM encrypted_voice_blobs WHERE id = ? AND conversation_id = ?"
            ).use { s ->
                s.setObject(1, blobId)
                s.setObject(2, conversationId)
                s.executeQuery().use { rs ->
                    if (!rs.next()) return@withUserRls null
                    VoiceBlobRecord(
                        id = rs.getObject(1, UUID::class.java),
                        conversationId = rs.getObject(2, UUID::class.java),
                        uploaderId = rs.getObject(3, UUID::class.java),
                        storageKey = rs.getString(4),
                        mimeType = rs.getString(5),
                        byteSize = rs.getLong(6),
                        viewOnce = rs.getBoolean(7),
                        consumedAt = rs.getTimestamp(8)?.toInstant()
                    )
                }
            }
        }

    override fun consumeViewOnceRls(viewerId: UUID, conversationId: UUID, messageId: UUID, now: Instant): ViewOnceConsumeResult =
        withServiceRole { conn ->
            if (!checkParticipantConn(conn, viewerId, conversationId)) return@withServiceRole ViewOnceConsumeResult.Forbidden
            var senderId: UUID? = null
            var recipientId: UUID? = null
            var mediaUrl: String? = null
            conn.prepareStatement(
                "SELECT sender_id, recipient_user_id, media_url FROM encrypted_messages WHERE id = ? AND conversation_id = ?"
            ).use { s ->
                s.setObject(1, messageId)
                s.setObject(2, conversationId)
                s.executeQuery().use { rs ->
                    if (rs.next()) {
                        senderId = rs.getObject(1, UUID::class.java)
                        recipientId = rs.getObject(2, UUID::class.java)
                        mediaUrl = rs.getString(3)
                    }
                }
            }
            val sId = senderId ?: return@withServiceRole ViewOnceConsumeResult.NotFound
            val rId = recipientId ?: return@withServiceRole ViewOnceConsumeResult.NotFound
            if (rId != viewerId) return@withServiceRole ViewOnceConsumeResult.Forbidden

            conn.prepareStatement(
                "UPDATE encrypted_messages SET view_once_consumed_at = ?, ciphertext_b64 = '', media_url = NULL WHERE id = ?"
            ).use { s ->
                s.setTimestamp(1, Timestamp.from(now))
                s.setObject(2, messageId)
                s.executeUpdate()
            }

            var storageKey: String? = null
            val blobId = mediaUrl?.substringAfterLast("/")?.substringBefore("?")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (blobId != null) {
                conn.prepareStatement("UPDATE encrypted_voice_blobs SET consumed_at = ? WHERE id = ? RETURNING storage_key").use { s ->
                    s.setTimestamp(1, Timestamp.from(now))
                    s.setObject(2, blobId)
                    s.executeQuery().use { rs ->
                        if (rs.next()) storageKey = rs.getString(1)
                    }
                }
            }
            ViewOnceConsumeResult.Consumed(messageId, sId, rId, storageKey)
        }

    override fun listSharedMediaRls(
        viewerId: UUID,
        conversationId: UUID,
        kind: String,
        limit: Int,
        offset: Int
    ): SharedMediaPageResponse? = withUserRls(viewerId) { conn ->
        if (!checkParticipantConn(conn, viewerId, conversationId)) return@withUserRls null
        val cleanKind = kind.trim().uppercase().let { if (it in setOf("MEDIA", "LINKS", "DOCS")) it else "MEDIA" }
        val items = mutableListOf<SharedMediaItemDto>()
        if (cleanKind == "MEDIA") {
            conn.prepareStatement(
                """
                SELECT id, envelope_type, sticker_title, media_url, media_mime, view_once, view_once_consumed_at, created_at
                FROM encrypted_messages
                WHERE conversation_id = ? AND envelope_type IN ('GIF', 'STICKER', 'CLIP', 'VOICE')
                ORDER BY created_at DESC LIMIT ? OFFSET ?
                """.trimIndent()
            ).use { s ->
                s.setObject(1, conversationId)
                s.setInt(2, limit.coerceIn(1, 50))
                s.setInt(3, offset.coerceAtLeast(0))
                s.executeQuery().use { rs ->
                    while (rs.next()) {
                        val voConsumed = rs.getTimestamp(7) != null
                        val envType = rs.getString(2)
                        items.add(
                            SharedMediaItemDto(
                                messageId = rs.getObject(1, UUID::class.java).toString(),
                                envelopeType = envType,
                                kind = cleanKind,
                                title = rs.getString(3) ?: if (envType == "VOICE") "Voice message" else envType,
                                mediaUrl = if (voConsumed) null else rs.getString(4),
                                mediaMime = rs.getString(5),
                                viewOnce = rs.getBoolean(6),
                                viewOnceConsumed = voConsumed,
                                createdAtEpochMs = rs.getTimestamp(8).toInstant().toEpochMilli()
                            )
                        )
                    }
                }
            }
        }
        SharedMediaPageResponse(conversationId.toString(), cleanKind, items, items.size)
    }

    override fun getConversationPeerRls(viewerId: UUID, conversationId: UUID): UUID? = withServiceRole { conn ->
        if (!checkParticipantConn(conn, viewerId, conversationId)) return@withServiceRole null
        peerIdConn(conn, viewerId, conversationId)
    }

    override fun isParticipantRls(viewerId: UUID, conversationId: UUID): Boolean = withUserRls(viewerId) { conn ->
        checkParticipantConn(conn, viewerId, conversationId)
    }

    private fun checkParticipantConn(conn: Connection, userId: UUID, conversationId: UUID): Boolean {
        return conn.prepareStatement("SELECT 1 FROM conversation_participants WHERE conversation_id = ? AND user_id = ?").use { s ->
            s.setObject(1, conversationId)
            s.setObject(2, userId)
            s.executeQuery().use { it.next() }
        }
    }

    private fun peerIdConn(conn: Connection, viewerId: UUID, conversationId: UUID): UUID? {
        return conn.prepareStatement("SELECT user_id FROM conversation_participants WHERE conversation_id = ? AND user_id <> ? LIMIT 1").use { s ->
            s.setObject(1, conversationId)
            s.setObject(2, viewerId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getObject(1, UUID::class.java) else null }
        }
    }

    private fun totalUnreadConn(conn: Connection, userId: UUID): Int {
        return conn.prepareStatement("SELECT COALESCE(SUM(unread_count), 0) FROM conversation_participants WHERE user_id = ?").use { s ->
            s.setObject(1, userId)
            s.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    private fun mapMessage(rs: java.sql.ResultSet): ChatMessageDto = ChatMessageDto(
        id = rs.getObject(1, UUID::class.java).toString(),
        conversationId = rs.getObject(2, UUID::class.java).toString(),
        senderId = rs.getObject(3, UUID::class.java).toString(),
        senderDeviceId = rs.getString(4),
        recipientUserId = rs.getObject(5, UUID::class.java).toString(),
        clientMessageId = rs.getString(6),
        seq = rs.getLong(7),
        envelopeType = rs.getString(8),
        ciphertextB64 = rs.getString(9),
        signalMessageType = rs.getInt(10),
        mediaUrl = rs.getString(11),
        mediaMime = rs.getString(12),
        stickerId = rs.getString(13),
        stickerTitle = rs.getString(14),
        durationMs = rs.getInt(15),
        waveformCsv = rs.getString(16),
        viewOnce = rs.getBoolean(17),
        viewOnceConsumed = rs.getTimestamp(18) != null,
        isDelivered = rs.getBoolean(19),
        isRead = rs.getBoolean(20),
        expiresAtEpochMs = rs.getTimestamp(21)?.toInstant()?.toEpochMilli(),
        createdAtEpochMs = rs.getTimestamp(22).toInstant().toEpochMilli()
    )
}
