package com.telefam.developersforrum.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

object ChatMessageSyncState {
    const val QUEUED = "QUEUED"
    const val SENT = "SENT"
    const val DELIVERED = "DELIVERED"
    const val READ = "READ"
    const val FAILED = "FAILED"
}

object ChatActionType {
    const val REACT = "REACT"
    const val EDIT = "EDIT"
    const val PIN = "PIN"
    const val UNPIN = "UNPIN"
    const val DELETE_ME = "DELETE_ME"
    const val UNSEND = "UNSEND"
}

@Entity(
    tableName = "cached_conversations",
    indices = [
        Index(value = ["ownerScopeHash", "lastMessageAtEpochMs"])
    ]
)
data class CachedConversationEntity(
    @PrimaryKey val conversationId: String,
    val ownerScopeHash: String,
    val kind: String = "DIRECT",
    val peerUserId: String,
    val peerDisplayName: String,
    val peerCustomNickname: String? = null,
    val peerUsername: String,
    val peerAvatarUrl: String? = null,
    val peerIsOnline: Boolean = false,
    val peerLastSeenEpochMs: Long = 0L,
    val peerIdentityKeyB64: String? = null,
    val encryptedLastSnippet: String = "",
    val lastMessageType: String? = null,
    val lastMessageSenderId: String? = null,
    val lastMessageAtEpochMs: Long = 0L,
    val lastMessageSeq: Long = 0L,
    val lastMessageRead: Boolean = false,
    val lastMessageQueued: Boolean = false,
    val lastMessageViewOnce: Boolean = false,
    val unreadCount: Int = 0,
    val isMuted: Boolean = false,
    val disappearingTtlSec: Long = 0L,
    val isBlockedByViewer: Boolean = false,
    val hasBlockedViewer: Boolean = false
)

@Entity(
    tableName = "cached_chat_messages",
    indices = [
        Index(value = ["ownerScopeHash", "conversationId", "seq"]),
        Index(value = ["ownerScopeHash", "conversationId", "createdAtEpochMs"]),
        Index(value = ["expiresAtEpochMs"])
    ]
)
data class CachedChatMessageEntity(
    @PrimaryKey val id: String,
    val ownerScopeHash: String,
    val conversationId: String,
    val clientMessageId: String,
    val senderId: String,
    val senderDeviceId: String,
    val recipientUserId: String,
    val seq: Long,
    val envelopeType: String, // TEXT, STICKER, GIF, CLIP, VOICE
    val encryptedPlaintext: String, // Tink AEAD encrypted locally at rest
    val mediaUrl: String? = null,
    val localMediaPath: String? = null,
    val mediaMime: String? = null,
    val stickerId: String? = null,
    val stickerTitle: String? = null,
    val durationMs: Int = 0,
    val waveformCsv: String? = null,
    val viewOnce: Boolean = false,
    val viewOnceConsumed: Boolean = false,
    val syncState: String = ChatMessageSyncState.SENT,
    val replyToMessageId: String? = null,
    val forwardedFromName: String? = null,
    val editedAtEpochMs: Long? = null,
    val reactionsJson: String = "[]",
    val isPinned: Boolean = false,
    val expiresAtEpochMs: Long? = null,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "cached_pinned_messages",
    indices = [
        Index(value = ["ownerScopeHash", "conversationId", "pinnedAtEpochMs"])
    ]
)
data class CachedPinnedMessageEntity(
    @PrimaryKey val messageId: String,
    val ownerScopeHash: String,
    val conversationId: String,
    val senderId: String,
    val seq: Long,
    val envelopeType: String,
    val encryptedSnippet: String, // Tink AEAD encrypted locally at rest
    val pinnedBy: String,
    val pinnedAtEpochMs: Long
)

@Entity(
    tableName = "pending_chat_outbox",
    indices = [
        Index(value = ["ownerScopeHash", "createdAtEpochMs"])
    ]
)
data class PendingChatOutboxEntity(
    @PrimaryKey val clientMessageId: String,
    val ownerScopeHash: String,
    val conversationId: String,
    val peerUserId: String,
    val envelopeType: String,
    val encryptedPlaintext: String, // Tink AEAD encrypted locally at rest
    val localAudioPath: String? = null,
    val mediaUrl: String? = null,
    val mediaMime: String? = null,
    val stickerId: String? = null,
    val stickerTitle: String? = null,
    val durationMs: Int = 0,
    val waveformCsv: String? = null,
    val viewOnce: Boolean = false,
    val replyToMessageId: String? = null,
    val forwardedFromName: String? = null,
    val retryCount: Int = 0,
    val status: String = ChatMessageSyncState.QUEUED,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "pending_chat_actions",
    indices = [
        Index(value = ["ownerScopeHash", "createdAtEpochMs"])
    ]
)
data class PendingChatActionEntity(
    @PrimaryKey val actionId: String,
    val ownerScopeHash: String,
    val conversationId: String,
    val messageId: String,
    val peerUserId: String,
    val actionType: String, // REACT, EDIT, PIN, UNPIN, DELETE_ME, UNSEND
    val payloadText: String = "",
    val retryCount: Int = 0,
    val status: String = ChatMessageSyncState.QUEUED,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "cached_stickers",
    indices = [
        Index(value = ["tab", "cachedAtEpochMs"])
    ]
)
data class CachedStickerEntity(
    @PrimaryKey val id: String,
    val tab: String, // GIFS, STICKERS, CLIPS
    val title: String,
    val remoteUrl: String,
    val previewUrl: String? = null,
    val localFilePath: String? = null,
    val mimeType: String,
    val isGreetingCandidate: Boolean = false,
    val cachedAtEpochMs: Long
)

@Dao
interface ChatDao {
    @Query(
        """
        SELECT * FROM cached_conversations
        WHERE ownerScopeHash = :scopeHash
          AND (:q = '' OR LOWER(COALESCE(peerCustomNickname, peerDisplayName)) LIKE '%' || LOWER(:q) || '%' OR LOWER(peerUsername) LIKE '%' || LOWER(:q) || '%')
        ORDER BY lastMessageAtEpochMs DESC
        """
    )
    fun observeConversations(scopeHash: String, q: String): Flow<List<CachedConversationEntity>>

    @Query("SELECT COALESCE(SUM(unreadCount), 0) FROM cached_conversations WHERE ownerScopeHash = :scopeHash")
    fun observeTotalUnread(scopeHash: String): Flow<Int>

    @Query("SELECT * FROM cached_conversations WHERE conversationId = :conversationId AND ownerScopeHash = :scopeHash LIMIT 1")
    suspend fun getConversation(conversationId: String, scopeHash: String): CachedConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(items: List<CachedConversationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(item: CachedConversationEntity)

    @Query("UPDATE cached_conversations SET unreadCount = 0 WHERE conversationId = :conversationId AND ownerScopeHash = :scopeHash")
    suspend fun clearConversationUnread(conversationId: String, scopeHash: String)

    @Query("UPDATE cached_conversations SET unreadCount = :unreadCount WHERE conversationId = :conversationId AND ownerScopeHash = :scopeHash")
    suspend fun setConversationUnreadCount(conversationId: String, scopeHash: String, unreadCount: Int)

    @Query("UPDATE cached_conversations SET isMuted = :muted, disappearingTtlSec = :ttlSec WHERE conversationId = :conversationId AND ownerScopeHash = :scopeHash")
    suspend fun updateConversationSettings(conversationId: String, scopeHash: String, muted: Boolean, ttlSec: Long)

    @Query("UPDATE cached_conversations SET isBlockedByViewer = :blockedByViewer, hasBlockedViewer = :hasBlockedViewer WHERE peerUserId = :peerUserId AND ownerScopeHash = :scopeHash")
    suspend fun updateBlockStateForPeer(peerUserId: String, scopeHash: String, blockedByViewer: Boolean, hasBlockedViewer: Boolean)

    @Query(
        """
        SELECT * FROM cached_chat_messages
        WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId
        ORDER BY CASE WHEN seq > 0 THEN seq ELSE 9223372036854775807 END ASC, createdAtEpochMs ASC
        """
    )
    fun observeMessages(scopeHash: String, conversationId: String): Flow<List<CachedChatMessageEntity>>

    @Query("SELECT * FROM cached_chat_messages WHERE id = :id AND ownerScopeHash = :scopeHash LIMIT 1")
    suspend fun getMessageById(id: String, scopeHash: String): CachedChatMessageEntity?

    @Query(
        """
        SELECT * FROM cached_chat_messages
        WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId
        ORDER BY CASE WHEN seq > 0 THEN seq ELSE 9223372036854775807 END DESC, createdAtEpochMs DESC
        LIMIT 1
        """
    )
    suspend fun getLatestMessageForConversation(scopeHash: String, conversationId: String): CachedChatMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(items: List<CachedChatMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(item: CachedChatMessageEntity)

    @Query("DELETE FROM cached_chat_messages WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId AND clientMessageId = :clientMsgId")
    suspend fun deleteTempByClientMsgId(scopeHash: String, conversationId: String, clientMsgId: String)

    @Query("DELETE FROM cached_chat_messages WHERE ownerScopeHash = :scopeHash AND id = :messageId")
    suspend fun deleteMessageById(scopeHash: String, messageId: String)

    @Query("UPDATE cached_chat_messages SET replyToMessageId = NULL WHERE ownerScopeHash = :scopeHash AND replyToMessageId = :targetMessageId")
    suspend fun clearReplyReferencesTo(scopeHash: String, targetMessageId: String)

    @Query("UPDATE cached_chat_messages SET reactionsJson = :reactionsJson WHERE ownerScopeHash = :scopeHash AND id = :messageId")
    suspend fun updateMessageReactions(scopeHash: String, messageId: String, reactionsJson: String)

    @Query("UPDATE cached_chat_messages SET encryptedPlaintext = :encryptedPlaintext, editedAtEpochMs = :editedAtEpochMs WHERE ownerScopeHash = :scopeHash AND id = :messageId")
    suspend fun updateMessageEdited(scopeHash: String, messageId: String, encryptedPlaintext: String, editedAtEpochMs: Long)

    @Query("UPDATE cached_chat_messages SET isPinned = :pinned WHERE ownerScopeHash = :scopeHash AND id = :messageId")
    suspend fun updateMessagePinnedFlag(scopeHash: String, messageId: String, pinned: Boolean)

    @Query("UPDATE cached_chat_messages SET isPinned = 0 WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId")
    suspend fun clearConversationPinnedFlags(scopeHash: String, conversationId: String)

    @Query("UPDATE cached_chat_messages SET syncState = :readState WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId AND seq > 0 AND seq <= :upToSeq")
    suspend fun markMessagesReadUpTo(scopeHash: String, conversationId: String, upToSeq: Long, readState: String = ChatMessageSyncState.READ)

    @Query("UPDATE cached_chat_messages SET viewOnceConsumed = 1, encryptedPlaintext = '', localMediaPath = NULL, mediaUrl = NULL, waveformCsv = NULL WHERE id = :messageId AND ownerScopeHash = :scopeHash")
    suspend fun markViewOnceConsumedLocal(messageId: String, scopeHash: String)

    @Query("DELETE FROM cached_chat_messages WHERE expiresAtEpochMs IS NOT NULL AND expiresAtEpochMs <= :nowEpochMs")
    suspend fun purgeExpiredMessages(nowEpochMs: Long)

    @Query("SELECT * FROM cached_chat_messages WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId AND viewOnce = 0 ORDER BY seq DESC LIMIT 100")
    suspend fun listSharedMediaMessages(scopeHash: String, conversationId: String): List<CachedChatMessageEntity>

    @Query(
        """
        SELECT * FROM cached_pinned_messages
        WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId
        ORDER BY pinnedAtEpochMs DESC
        LIMIT 3
        """
    )
    fun observePinnedMessages(scopeHash: String, conversationId: String): Flow<List<CachedPinnedMessageEntity>>

    @Query(
        """
        SELECT * FROM cached_pinned_messages
        WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId
        ORDER BY pinnedAtEpochMs ASC
        """
    )
    suspend fun getPinnedMessagesAsc(scopeHash: String, conversationId: String): List<CachedPinnedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPinnedMessages(items: List<CachedPinnedMessageEntity>)

    @Query("DELETE FROM cached_pinned_messages WHERE ownerScopeHash = :scopeHash AND conversationId = :conversationId")
    suspend fun deletePinnedByConversation(scopeHash: String, conversationId: String)

    @Query("DELETE FROM cached_pinned_messages WHERE ownerScopeHash = :scopeHash AND messageId = :messageId")
    suspend fun deletePinnedByMessageId(scopeHash: String, messageId: String)

    @Transaction
    suspend fun replacePinnedForConversation(
        scopeHash: String,
        conversationId: String,
        pins: List<CachedPinnedMessageEntity>
    ) {
        deletePinnedByConversation(scopeHash, conversationId)
        clearConversationPinnedFlags(scopeHash, conversationId)
        if (pins.isNotEmpty()) {
            insertPinnedMessages(pins)
            pins.forEach { p ->
                updateMessagePinnedFlag(scopeHash, p.messageId, true)
            }
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOutbox(item: PendingChatOutboxEntity)

    @Query("SELECT * FROM pending_chat_outbox WHERE ownerScopeHash = :scopeHash AND status IN ('QUEUED', 'FAILED') ORDER BY createdAtEpochMs ASC")
    suspend fun getPendingOutbox(scopeHash: String): List<PendingChatOutboxEntity>

    @Query("UPDATE pending_chat_outbox SET mediaUrl = :mediaUrl WHERE clientMessageId = :clientMessageId")
    suspend fun updateOutboxMediaUrl(clientMessageId: String, mediaUrl: String)

    @Query("UPDATE pending_chat_outbox SET retryCount = retryCount + 1, status = :status WHERE clientMessageId = :clientMessageId")
    suspend fun markOutboxRetry(clientMessageId: String, status: String)

    @Query("DELETE FROM pending_chat_outbox WHERE clientMessageId = :clientMessageId")
    suspend fun deleteOutboxByClientMsgId(clientMessageId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueChatAction(action: PendingChatActionEntity)

    @Query("SELECT * FROM pending_chat_actions WHERE ownerScopeHash = :scopeHash AND status IN ('QUEUED', 'FAILED') ORDER BY createdAtEpochMs ASC")
    suspend fun getPendingChatActions(scopeHash: String): List<PendingChatActionEntity>

    @Query("UPDATE pending_chat_actions SET retryCount = retryCount + 1, status = :status WHERE actionId = :actionId")
    suspend fun markChatActionRetry(actionId: String, status: String)

    @Query("DELETE FROM pending_chat_actions WHERE actionId = :actionId")
    suspend fun deleteChatAction(actionId: String)

    @Query("SELECT * FROM cached_stickers WHERE tab = :tab ORDER BY cachedAtEpochMs DESC")
    suspend fun getCachedStickers(tab: String): List<CachedStickerEntity>

    @Query("SELECT * FROM cached_stickers WHERE isGreetingCandidate = 1 LIMIT 1")
    suspend fun getCachedGreetingSticker(): CachedStickerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStickers(items: List<CachedStickerEntity>)

    @Query("UPDATE cached_stickers SET localFilePath = :localPath WHERE id = :id")
    suspend fun updateStickerLocalPath(id: String, localPath: String)
}
