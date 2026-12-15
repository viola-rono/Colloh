package com.telefam.developersforrum.app.data

import androidx.annotation.Keep
import com.squareup.moshi.JsonClass

@Keep
@JsonClass(generateAdapter = true)
data class ClientRiskSignalsPayload(
    val integrityVerdict: String = "UNKNOWN",
    val suspectedTamper: Boolean = false
)

@Keep
@JsonClass(generateAdapter = true)
data class OtpChallengePayload(
    val phoneNumber: String,
    val suggestedCountryIso: String?,
    val deviceId: String,
    val platform: String = "ANDROID",
    val attestationToken: String?,
    val devicePublicKeyB64: String,
    val clientRiskSignals: ClientRiskSignalsPayload
)

@Keep
@JsonClass(generateAdapter = true)
data class OtpChallengeReply(
    val allowed: Boolean = false,
    val normalizedPhoneE164: String = "",
    val remainingAttemptsHour: Int = 0,
    val retryAfterSeconds: Long = 0L,
    val riskStatus: String = "TRUSTED"
)

@Keep
@JsonClass(generateAdapter = true)
data class OtpVerifyPayload(
    val firebaseIdToken: String,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String = "ANDROID",
    val attestationToken: String?,
    val devicePublicKeyB64: String
)

@Keep
@JsonClass(generateAdapter = true)
data class LinkPhonePayload(
    val firebaseIdToken: String,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String = "ANDROID",
    val attestationToken: String?,
    val devicePublicKeyB64: String
)

@Keep
@JsonClass(generateAdapter = true)
data class SocialAuthPayload(
    val idToken: String,
    val nonce: String? = null,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String = "ANDROID",
    val attestationToken: String?,
    val devicePublicKeyB64: String,
    val clientRiskSignals: ClientRiskSignalsPayload = ClientRiskSignalsPayload()
)

@Keep
@JsonClass(generateAdapter = true)
data class RefreshTokenPayload(
    val refreshToken: String,
    val deviceId: String
)

@Keep
@JsonClass(generateAdapter = true)
data class UpdateProfilePayload(
    val displayName: String,
    val username: String,
    val bio: String = "",
    val dateOfBirth: String? = null,
    val gender: String? = null,
    val countryIso: String? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class MediaUploadReply(
    val mediaId: String = "",
    val url: String = "",
    val kind: String = "AVATAR",
    val slotIndex: Int = 0,
    val avatarUrl: String? = null,
    val backgroundPhotos: List<String> = emptyList(),
    val syncVersion: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class UserProfileReply(
    val id: String = "",
    val displayName: String = "Telefam User",
    val username: String = "tele283838",
    val bio: String = "",
    val dateOfBirth: String? = null,
    val gender: String? = null,
    val countryIso: String? = null,
    val phoneMasked: String? = null,
    val authProvider: String = "PHONE",
    val phoneVerified: Boolean = false,
    val avatarUrl: String? = null,
    val backgroundPhotos: List<String> = emptyList(),
    val requiresPhoneStepUp: Boolean = false,
    val isVerified: Boolean = false,
    val riskStatus: String = "TRUSTED",
    val syncVersion: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val subscribersCount: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class AuthSessionReply(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresInSeconds: Long = 600L,
    val user: UserProfileReply = UserProfileReply(),
    val riskStatus: String = "TRUSTED"
)

@Keep
@JsonClass(generateAdapter = true)
data class MaskedErrorReply(
    val error: String = "Error has occurred, try again",
    val retryAfterSeconds: Long? = null,
    val actionCode: String? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class ContactUserReply(
    val id: String = "",
    val displayName: String = "",
    val customNickname: String? = null,
    val username: String = "",
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val mutualCount: Int = 0,
    val suggestionScore: Int = 0
)

@Keep
@JsonClass(generateAdapter = true)
data class ContactsPageReply(
    val items: List<ContactUserReply> = emptyList(),
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class PublicUserProfileReply(
    val id: String = "",
    val displayName: String = "",
    val customNickname: String? = null,
    val username: String = "",
    val bio: String = "",
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val backgroundPhotos: List<String> = emptyList(),
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val subscribersCount: Long = 0L,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false,
    val isAvailable: Boolean = true,
    val isVerified: Boolean = false,
    val postsComingSoon: Boolean = true,
    val reelsComingSoon: Boolean = true,
    val repostsComingSoon: Boolean = true,
    val messageComingSoon: Boolean = false,
    val subscribeComingSoon: Boolean = true,
    val profileLink: String = "",
    val syncVersion: Long = 1L,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ConnectionUserReply(
    val id: String = "",
    val displayName: String = "",
    val customNickname: String? = null,
    val username: String = "",
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false
)

@Keep
@JsonClass(generateAdapter = true)
data class ConnectionsPageReply(
    val kind: String = "FOLLOWERS",
    val targetUserId: String = "",
    val items: List<ConnectionUserReply> = emptyList(),
    val totalCount: Long = 0L,
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class NicknameMutationPayload(
    val nickname: String
)

@Keep
@JsonClass(generateAdapter = true)
data class NicknameMutationReply(
    val targetUserId: String = "",
    val customNickname: String? = null,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class BlockMutationReply(
    val targetUserId: String = "",
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ReportUserPayload(
    val reason: String,
    val details: String = "",
    val alsoBlock: Boolean = false,
    val idempotencyKey: String
)

@Keep
@JsonClass(generateAdapter = true)
data class ReportUserReply(
    val reportId: String = "",
    val targetUserId: String = "",
    val reason: String = "",
    val blockedUser: Boolean = false,
    val createdAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class RealtimeEventReply(
    val type: String = "",
    val actorUserId: String? = null,
    val targetUserId: String? = null,
    val followersCount: Long? = null,
    val followingCount: Long? = null,
    val subscribersCount: Long? = null,
    val iFollow: Boolean? = null,
    val followsMe: Boolean? = null,
    val isFriend: Boolean? = null,
    val isBlockedByViewer: Boolean? = null,
    val hasBlockedViewer: Boolean? = null,
    val customNickname: String? = null,
    val displayName: String? = null,
    val username: String? = null,
    val bio: String? = null,
    val avatarUrl: String? = null,
    val backgroundPhotos: List<String>? = null,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class FollowMutationPayload(
    val targetUserId: String,
    val follow: Boolean,
    val idempotencyKey: String
)

@Keep
@JsonClass(generateAdapter = true)
data class FollowMutationReply(
    val targetUserId: String = "",
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class OneTimePreKeyPayload(
    val keyId: Int,
    val publicKeyB64: String
)

@Keep
@JsonClass(generateAdapter = true)
data class PublishPreKeyBundlePayload(
    val deviceId: String,
    val registrationId: Int,
    val identityKeyB64: String,
    val signedPreKeyId: Int,
    val signedPreKeyB64: String,
    val signedPreKeySigB64: String,
    val oneTimePreKeys: List<OneTimePreKeyPayload> = emptyList(),
    val kyberPreKeyId: Int = 1,
    val kyberPreKeyB64: String? = null,
    val kyberPreKeySigB64: String? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class PeerDeviceBundleReply(
    val userId: String = "",
    val deviceId: String = "",
    val registrationId: Int = 0,
    val identityKeyB64: String = "",
    val signedPreKeyId: Int = 1,
    val signedPreKeyB64: String = "",
    val signedPreKeySigB64: String = "",
    val oneTimePreKey: OneTimePreKeyPayload? = null,
    val kyberPreKeyId: Int = 1,
    val kyberPreKeyB64: String? = null,
    val kyberPreKeySigB64: String? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class PeerBundlesReply(
    val userId: String = "",
    val bundles: List<PeerDeviceBundleReply> = emptyList()
)

@Keep
@JsonClass(generateAdapter = true)
data class UpsertKeyBackupPayload(
    val encryptedBlobB64: String,
    val saltB64: String,
    val kdfIterations: Int = 200_000,
    val backupVersion: Int = 1
)

@Keep
@JsonClass(generateAdapter = true)
data class RecoverKeyBackupAttemptPayload(
    val success: Boolean? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class KeyBackupEnvelopeReply(
    val exists: Boolean = false,
    val encryptedBlobB64: String? = null,
    val saltB64: String? = null,
    val kdfIterations: Int = 200_000,
    val backupVersion: Int = 1,
    val updatedAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class MessageReactionReply(
    val emoji: String = "",
    val userId: String = "",
    val updatedAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class PinnedMessageSummaryReply(
    val messageId: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val seq: Long = 0L,
    val envelopeType: String = "TEXT",
    val ciphertextB64: String = "",
    val signalMessageType: Int = 3,
    val stickerTitle: String? = null,
    val pinnedBy: String = "",
    val pinnedAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class OpenDirectChatReply(
    val conversationId: String = "",
    val peerUserId: String = "",
    val peerDisplayName: String = "",
    val peerCustomNickname: String? = null,
    val peerUsername: String = "",
    val peerAvatarUrl: String? = null,
    val peerIsOnline: Boolean = false,
    val peerLastSeenEpochMs: Long = 0L,
    val peerIdentityKeyB64: String? = null,
    val isMuted: Boolean = false,
    val disappearingTtlSec: Long = 0L,
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false,
    val unreadCount: Int = 0,
    val pinnedMessages: List<PinnedMessageSummaryReply> = emptyList()
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatConversationSummaryReply(
    val conversationId: String = "",
    val kind: String = "DIRECT",
    val peerUserId: String = "",
    val peerDisplayName: String = "",
    val peerCustomNickname: String? = null,
    val peerUsername: String = "",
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

@Keep
@JsonClass(generateAdapter = true)
data class ChatsPageReply(
    val items: List<ChatConversationSummaryReply> = emptyList(),
    val totalUnreadCount: Int = 0,
    val nextBeforeEpochMs: Long = 0L,
    val hasMore: Boolean = false,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatMessageReply(
    val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderDeviceId: String = "",
    val recipientUserId: String = "",
    val clientMessageId: String = "",
    val seq: Long = 0L,
    val envelopeType: String = "TEXT",
    val ciphertextB64: String = "",
    val signalMessageType: Int = 3,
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
    val reactions: List<MessageReactionReply> = emptyList(),
    val isPinned: Boolean = false,
    val expiresAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatMessagesPageReply(
    val conversationId: String = "",
    val items: List<ChatMessageReply> = emptyList(),
    val nextBeforeSeq: Long = 0L,
    val hasMore: Boolean = false,
    val serverEpochMs: Long = 0L,
    val pinnedMessages: List<PinnedMessageSummaryReply> = emptyList()
)

@Keep
@JsonClass(generateAdapter = true)
data class SendEncryptedMessagePayload(
    val clientMessageId: String,
    val senderDeviceId: String,
    val envelopeType: String = "TEXT",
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

@Keep
@JsonClass(generateAdapter = true)
data class ReactMessagePayload(
    val emoji: String
)

@Keep
@JsonClass(generateAdapter = true)
data class ReactMessageReply(
    val messageId: String = "",
    val reactions: List<MessageReactionReply> = emptyList()
)

@Keep
@JsonClass(generateAdapter = true)
data class EditMessagePayload(
    val ciphertextB64: String,
    val signalMessageType: Int = 3
)

@Keep
@JsonClass(generateAdapter = true)
data class PinMessagePayload(
    val replaceOldest: Boolean = false
)

@Keep
@JsonClass(generateAdapter = true)
data class PinMessagesReply(
    val conversationId: String = "",
    val pinnedMessages: List<PinnedMessageSummaryReply> = emptyList()
)

@Keep
@JsonClass(generateAdapter = true)
data class DeleteMessageReply(
    val scope: String = "me",
    val messageId: String = "",
    val conversationId: String = "",
    val unreadCount: Int? = null,
    val totalUnreadCount: Int? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class VoiceBlobUploadReply(
    val blobId: String = "",
    val url: String = "",
    val mimeType: String = "audio/mp4",
    val byteSize: Long = 0L,
    val viewOnce: Boolean = false
)

@Keep
@JsonClass(generateAdapter = true)
data class ConsumeViewOnceReply(
    val messageId: String = "",
    val conversationId: String = "",
    val consumedAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatReadAckPayload(
    val upToSeq: Long
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatReadAckReply(
    val conversationId: String = "",
    val upToSeq: Long = 0L,
    val totalUnreadCount: Int = 0,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatSettingsPatchPayload(
    val isMuted: Boolean? = null,
    val disappearingTtlSec: Long? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatSettingsReply(
    val conversationId: String = "",
    val isMuted: Boolean = false,
    val disappearingTtlSec: Long = 0L,
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class SharedChatMediaReply(
    val conversationId: String = "",
    val items: List<ChatMessageReply> = emptyList(),
    val serverEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class StickerCatalogItemReply(
    val id: String = "",
    val title: String = "",
    val kind: String = "STICKERS",
    val url: String = "",
    val previewUrl: String? = null,
    val mimeType: String = "image/webp"
)

@Keep
@JsonClass(generateAdapter = true)
data class StickerCatalogReply(
    val tab: String = "STICKERS",
    val upstreamAvailable: Boolean = false,
    val items: List<StickerCatalogItemReply> = emptyList(),
    val greetingItem: StickerCatalogItemReply? = null,
    val fetchedAtEpochMs: Long = 0L
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatWsClientPayload(
    val action: String,
    val conversationId: String? = null,
    val isTyping: Boolean? = null,
    val upToSeq: Long? = null
)

@Keep
@JsonClass(generateAdapter = true)
data class ChatWsServerEvent(
    val type: String = "",
    val conversationId: String? = null,
    val actorUserId: String? = null,
    val message: ChatMessageReply? = null,
    val messageId: String? = null,
    val reactions: List<MessageReactionReply>? = null,
    val pinnedMessages: List<PinnedMessageSummaryReply>? = null,
    val deletedScope: String? = null,
    val unreadCount: Int? = null,
    val upToSeq: Long? = null,
    val totalUnreadCount: Int? = null,
    val consumedMessageId: String? = null,
    val isTyping: Boolean? = null,
    val isOnline: Boolean? = null,
    val lastSeenEpochMs: Long? = null,
    val disappearingTtlSec: Long? = null,
    val isBlockedByViewer: Boolean? = null,
    val hasBlockedViewer: Boolean? = null,
    val serverEpochMs: Long = 0L
)

