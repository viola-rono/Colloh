package com.telefam.developersforrum.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class ApiErrorResponse(
    val error: String = "Error has occurred, try again",
    val retryAfterSeconds: Long? = null,
    val actionCode: String? = null
)

@Serializable
data class OtpChallengeRequest(
    val phoneNumber: String,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String,
    val attestationToken: String? = null,
    val devicePublicKeyB64: String,
    val clientRiskSignals: ClientRiskSignals = ClientRiskSignals()
)

@Serializable
data class ClientRiskSignals(
    val integrityVerdict: String = "UNKNOWN",
    val suspectedTamper: Boolean = false
)

@Serializable
data class OtpChallengeResponse(
    val allowed: Boolean,
    val normalizedPhoneE164: String,
    val remainingAttemptsHour: Int,
    val retryAfterSeconds: Long = 0L,
    val riskStatus: String = "TRUSTED"
)

@Serializable
data class OtpVerifyRequest(
    val firebaseIdToken: String,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String,
    val attestationToken: String? = null,
    val devicePublicKeyB64: String
)

@Serializable
data class LinkPhoneRequest(
    val firebaseIdToken: String,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String,
    val attestationToken: String? = null,
    val devicePublicKeyB64: String
)

@Serializable
data class SocialAuthRequest(
    val idToken: String,
    val nonce: String? = null,
    val suggestedCountryIso: String? = null,
    val deviceId: String,
    val platform: String,
    val attestationToken: String? = null,
    val devicePublicKeyB64: String,
    val clientRiskSignals: ClientRiskSignals = ClientRiskSignals()
)

@Serializable
data class RefreshTokenRequest(
    val refreshToken: String,
    val deviceId: String
)

@Serializable
data class UpdateProfileRequest(
    val displayName: String,
    val username: String,
    val bio: String = "",
    val dateOfBirth: String? = null,
    val gender: String? = null,
    val countryIso: String? = null
)

@Serializable
data class MediaUploadResponse(
    val mediaId: String,
    val url: String,
    val kind: String,
    val slotIndex: Int,
    val avatarUrl: String? = null,
    val backgroundPhotos: List<String> = emptyList(),
    val syncVersion: Long
)

@Serializable
data class AuthSessionResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
    val user: UserProfileDto,
    val riskStatus: String
)

@Serializable
data class UserProfileDto(
    val id: String,
    val displayName: String,
    val username: String,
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
    val riskStatus: String,
    val syncVersion: Long,
    val updatedAtEpochMs: Long,
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val subscribersCount: Long = 0L
)

@Serializable
data class ContactUserDto(
    val id: String,
    val displayName: String,
    val customNickname: String? = null,
    val username: String,
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false,
    val mutualCount: Int = 0,
    val suggestionScore: Int = 0
)

@Serializable
data class ContactsPageResponse(
    val items: List<ContactUserDto>,
    val nextOffset: Int,
    val hasMore: Boolean,
    val serverEpochMs: Long
)

@Serializable
data class PublicUserProfileResponse(
    val id: String,
    val displayName: String,
    val customNickname: String? = null,
    val username: String,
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

@Serializable
data class ConnectionUserDto(
    val id: String,
    val displayName: String,
    val customNickname: String? = null,
    val username: String,
    val countryIso: String? = null,
    val avatarUrl: String? = null,
    val iFollow: Boolean = false,
    val followsMe: Boolean = false,
    val isFriend: Boolean = false
)

@Serializable
data class ConnectionsPageResponse(
    val kind: String,
    val targetUserId: String,
    val items: List<ConnectionUserDto>,
    val totalCount: Long,
    val nextOffset: Int,
    val hasMore: Boolean,
    val serverEpochMs: Long
)

@Serializable
data class NicknameMutationRequest(
    val nickname: String
)

@Serializable
data class NicknameMutationResponse(
    val targetUserId: String,
    val customNickname: String? = null,
    val serverEpochMs: Long
)

@Serializable
data class BlockMutationResponse(
    val targetUserId: String,
    val isBlockedByViewer: Boolean,
    val hasBlockedViewer: Boolean,
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean,
    val serverEpochMs: Long
)

@Serializable
data class ReportUserRequest(
    val reason: String,
    val details: String = "",
    val alsoBlock: Boolean = false,
    val idempotencyKey: String
)

@Serializable
data class ReportUserResponse(
    val reportId: String,
    val targetUserId: String,
    val reason: String,
    val blockedUser: Boolean,
    val createdAtEpochMs: Long
)

@Serializable
data class RealtimeEventDto(
    val type: String,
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
    val serverEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class FollowMutationRequest(
    val targetUserId: String,
    val follow: Boolean,
    val idempotencyKey: String
)

@Serializable
data class FollowMutationResponse(
    val targetUserId: String,
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean,
    val serverEpochMs: Long
)

@Serializable
data class HomeBootstrapResponse(
    val storiesComingSoon: Boolean = true,
    val postsComingSoon: Boolean = true,
    val reelsComingSoon: Boolean = true,
    val chatsComingSoon: Boolean = false,
    val searchComingSoon: Boolean = true,
    val notificationsComingSoon: Boolean = true,
    val contactsComingSoon: Boolean = false,
    val settingsComingSoon: Boolean = true,
    val followersComingSoon: Boolean = false,
    val followingComingSoon: Boolean = false,
    val profileSyncVersion: Long
)
