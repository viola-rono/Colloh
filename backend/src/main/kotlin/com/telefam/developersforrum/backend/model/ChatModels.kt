package com.telefam.developersforrum.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class OneTimePreKeyDto(
    val keyId: Int,
    val publicKeyB64: String
)

@Serializable
data class PublishPreKeyBundleRequest(
    val deviceId: String,
    val registrationId: Int,
    val identityKeyB64: String,
    val signedPreKeyId: Int,
    val signedPreKeyB64: String,
    val signedPreKeySigB64: String,
    val oneTimePreKeys: List<OneTimePreKeyDto> = emptyList(),
    val kyberPreKeyId: Int = 0,
    val kyberPreKeyB64: String? = null,
    val kyberPreKeySigB64: String? = null
)

@Serializable
data class PeerDeviceBundleDto(
    val userId: String,
    val deviceId: String,
    val registrationId: Int,
    val identityKeyB64: String,
    val signedPreKeyId: Int,
    val signedPreKeyB64: String,
    val signedPreKeySigB64: String,
    val oneTimePreKey: OneTimePreKeyDto? = null,
    val kyberPreKeyId: Int? = null,
    val kyberPreKeyB64: String? = null,
    val kyberPreKeySigB64: String? = null
)

@Serializable
data class PeerBundlesResponse(
    val userId: String,
    val bundles: List<PeerDeviceBundleDto>
)

@Serializable
data class UpsertKeyBackupRequest(
    val encryptedBlobB64: String,
    val saltB64: String,
    val kdfIterations: Int,
    val backupVersion: Int = 1
)

@Serializable
data class KeyBackupEnvelopeResponse(
    val exists: Boolean,
    val encryptedBlobB64: String? = null,
    val saltB64: String? = null,
    val kdfIterations: Int = 0,
    val backupVersion: Int = 1,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class ChatConversationSummaryDto(
    val conversationId: String,
    val kind: String = "DIRECT",
    val peerUserId: String,
    val peerDisplayName: String,
    val peerCustomNickname: String? = null,
    val peerUsername: String,
    val peerAvatarUrl: String? = null,
    val peerIsOnline: Boolean = false,
    val peerLastSeenEpochMs: Long = 0L,
    val peerIdentityKeyB64: String? = null,
    val lastMessageId: String? = null,
    val lastMessageType: String? = null,
    val lastMessageCiphertextB64: String? = null,
    val lastMessageSignalType: Int = 3,
    val lastMessageSenderId: String? = null,
    val lastMessageStickerTitle: String? = null,
    val lastMessageSeq: Long = 0L,
    val lastMessageAtEpochMs: Long = 0L,
    val lastMessageRead: Boolean = false,
    val lastMessageViewOnce: Boolean = false,
    val unreadCount: Int = 0,
    val isMuted: Boolean = false,
    val disappearingTtlSec: Long = 0L,
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false
)

@Serializable
data class ChatsPageResponse(
    val items: List<ChatConversationSummaryDto>,
    val totalUnreadCount: Int,
    val nextBeforeEpochMs: Long,
    val hasMore: Boolean,
    val serverEpochMs: Long
)

@Serializable
data class MessageReactionDto(
    val emoji: String,
    val userId: String,
    val updatedAtEpochMs: Long
)

@Serializable
data class PinnedMessageSummaryDto(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val seq: Long,
    val envelopeType: String,
    val ciphertextB64: String,
    val signalMessageType: Int = 3,
    val stickerTitle: String? = null,
    val pinnedBy: String,
    val pinnedAtEpochMs: Long
)

@Serializable
data class OpenDirectChatResponse(
    val conversationId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val peerCustomNickname: String? = null,
    val peerUsername: String,
    val peerAvatarUrl: String? = null,
    val peerIsOnline: Boolean = false,
    val peerLastSeenEpochMs: Long = 0L,
    val peerIdentityKeyB64: String? = null,
    val isMuted: Boolean = false,
    val disappearingTtlSec: Long = 0L,
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false,
    val unreadCount: Int = 0,
    val pinnedMessages: List<PinnedMessageSummaryDto> = emptyList()
)

@Serializable
data class SendMessageRequest(
    val clientMessageId: String,
    val senderDeviceId: String,
    val envelopeType: String,
    val ciphertextB64: String,
    val signalMessageType: Int = 3,
    val mediaUrl: String? = null,
    val mediaMime: String? = null,
    val stickerId: String? = null,
    val stickerTitle: String? = null,
    val durationMs: Int = 0,
    val waveformCsv: String? = null,
    val viewOnce: Boolean = false,
    val replyToMessageId: String? = null,
    val forwardedFromName: String? = null
)

@Serializable
data class ChatMessageDto(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val senderDeviceId: String,
    val recipientUserId: String,
    val clientMessageId: String,
    val seq: Long,
    val envelopeType: String,
    val ciphertextB64: String,
    val signalMessageType: Int,
    val mediaUrl: String? = null,
    val mediaMime: String? = null,
    val stickerId: String? = null,
    val stickerTitle: String? = null,
    val durationMs: Int = 0,
    val waveformCsv: String? = null,
    val viewOnce: Boolean = false,
    val viewOnceConsumed: Boolean = false,
    val isDelivered: Boolean = true,
    val isRead: Boolean = false,
    val replyToMessageId: String? = null,
    val forwardedFromName: String? = null,
    val editedAtEpochMs: Long? = null,
    val reactions: List<MessageReactionDto> = emptyList(),
    val isPinned: Boolean = false,
    val expiresAtEpochMs: Long? = null,
    val createdAtEpochMs: Long
)

@Serializable
data class ChatMessagesPageResponse(
    val conversationId: String,
    val items: List<ChatMessageDto>,
    val nextBeforeSeq: Long,
    val hasMore: Boolean,
    val serverEpochMs: Long,
    val pinnedMessages: List<PinnedMessageSummaryDto> = emptyList()
)

@Serializable
data class ReactMessageRequest(
    val emoji: String
)

@Serializable
data class ReactMessageResponse(
    val messageId: String,
    val reactions: List<MessageReactionDto>,
    val serverEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class EditMessageRequest(
    val ciphertextB64: String,
    val signalMessageType: Int = 3
)

@Serializable
data class PinMessageRequest(
    val replaceOldest: Boolean = false
)

@Serializable
data class PinMessagesResponse(
    val conversationId: String,
    val pinnedMessages: List<PinnedMessageSummaryDto>,
    val serverEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class DeleteMessageResponse(
    val scope: String,
    val messageId: String,
    val conversationId: String,
    val unreadCount: Int? = null,
    val totalUnreadCount: Int? = null,
    val serverEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class VoiceUploadResponse(
    val blobId: String,
    val url: String,
    val mimeType: String,
    val byteSize: Long,
    val viewOnce: Boolean
)

@Serializable
data class MarkReadRequest(
    val upToSeq: Long
)

@Serializable
data class MarkReadResponse(
    val readUpToSeq: Long,
    val totalUnreadCount: Int
)

@Serializable
data class ConsumeViewOnceResponse(
    val consumed: Boolean,
    val messageId: String
)

@Serializable
data class UpdateChatSettingsRequest(
    val isMuted: Boolean? = null,
    val disappearingTtlSec: Long? = null
)

@Serializable
data class ChatSettingsResponse(
    val conversationId: String,
    val isMuted: Boolean,
    val disappearingTtlSec: Long,
    val serverEpochMs: Long
)

@Serializable
data class SharedMediaItemDto(
    val messageId: String,
    val envelopeType: String,
    val kind: String,
    val title: String,
    val mediaUrl: String? = null,
    val mediaMime: String? = null,
    val viewOnce: Boolean = false,
    val viewOnceConsumed: Boolean = false,
    val createdAtEpochMs: Long
)

@Serializable
data class SharedMediaPageResponse(
    val conversationId: String,
    val kind: String,
    val items: List<SharedMediaItemDto>,
    val totalCount: Int
)

@Serializable
data class StickerItemDto(
    val id: String,
    val title: String,
    val kind: String,
    val url: String,
    val previewUrl: String? = null,
    val mimeType: String
)

@Serializable
data class StickerCatalogResponse(
    val tab: String,
    val upstreamAvailable: Boolean,
    val items: List<StickerItemDto>,
    val greetingItem: StickerItemDto? = null,
    val fetchedAtEpochMs: Long
)

@Serializable
data class ChatWsServerFrame(
    val type: String,
    val conversationId: String? = null,
    val actorUserId: String? = null,
    val message: ChatMessageDto? = null,
    val messageId: String? = null,
    val reactions: List<MessageReactionDto>? = null,
    val pinnedMessages: List<PinnedMessageSummaryDto>? = null,
    val deletedScope: String? = null,
    val unreadCount: Int? = null,
    val upToSeq: Long? = null,
    val totalUnreadCount: Int? = null,
    val consumedMessageId: String? = null,
    val isTyping: Boolean? = null,
    val disappearingTtlSec: Long? = null,
    val isBlockedByViewer: Boolean? = null,
    val hasBlockedViewer: Boolean? = null,
    val serverEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class ChatWsClientFrame(
    val type: String? = null,
    val action: String? = null,
    val conversationId: String? = null,
    val isTyping: Boolean? = null
)
