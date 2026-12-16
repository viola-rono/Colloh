package com.telefam.developersforrum.backend

import com.telefam.developersforrum.backend.data.ChatOpenResult
import com.telefam.developersforrum.backend.data.ChatRepository
import com.telefam.developersforrum.backend.data.DeleteMessageResult
import com.telefam.developersforrum.backend.data.EditMessageResult
import com.telefam.developersforrum.backend.data.PinMessageResult
import com.telefam.developersforrum.backend.data.ReactMessageResult
import com.telefam.developersforrum.backend.data.SendMessageResult
import com.telefam.developersforrum.backend.data.TelefamRepository
import com.telefam.developersforrum.backend.data.ViewOnceConsumeResult
import com.telefam.developersforrum.backend.model.*
import com.telefam.developersforrum.backend.security.MediaSanitizer
import com.telefam.developersforrum.backend.security.SecurityPrimitives
import com.telefam.developersforrum.backend.security.StickerCatalogProvider
import com.telefam.developersforrum.backend.security.TelefamRealtimeHub
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.utils.io.toByteArray
import io.ktor.websocket.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

fun Route.telefamChatRoutes(
    telefamRepo: TelefamRepository,
    chatRepo: ChatRepository,
    mediaSanitizer: MediaSanitizer,
    stickerService: StickerCatalogProvider,
    realtimeHub: TelefamRealtimeHub,
    primitives: SecurityPrimitives,
    enforceRateLimit: suspend (ApplicationCall, String, String, Int, Long) -> Boolean,
    clientIpHash: (ApplicationCall) -> String
) {
    val wsJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    authenticate("telefam-jwt") {
        // ── Signal Protocol PreKey Bundles & PIN Encrypted Backups ──

        post("/v1/e2ee/bundles") {
            val principal = call.principal<JWTPrincipal>()!!
            val userId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "E2EE_BUNDLE_WRITE", userId.toString(), 40, 3600)) return@post
            val req = runCatching { Json.decodeFromString<PublishPreKeyBundleRequest>(call.receiveText()) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            if (!chatRepo.publishPreKeyBundleRls(userId, req)) {
                return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }
            call.respond(mapOf("published" to true))
        }

        get("/v1/e2ee/bundles/{userId}") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "E2EE_BUNDLE_READ", viewerId.toString(), 120, 60)) return@get
            val targetId = runCatching { UUID.fromString(call.parameters["userId"]) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val res = chatRepo.getPeerBundlesRls(targetId)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
            call.respond(res)
        }

        put("/v1/e2ee/backup") {
            val principal = call.principal<JWTPrincipal>()!!
            val userId = UUID.fromString(principal.payload.subject)
            val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
            if (!enforceRateLimit(call, "E2EE_BACKUP_WRITE", userId.toString(), 15, 3600)) return@put
            val req = runCatching { Json.decodeFromString<UpsertKeyBackupRequest>(call.receiveText()) }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            if (req.encryptedBlobB64.isBlank() || req.saltB64.isBlank() || req.encryptedBlobB64.length > 131_072) {
                return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }
            val updatedAt = chatRepo.upsertKeyBackupRls(userId, req)
            telefamRepo.recordAudit(userId, sessionId, "E2EE_PIN_BACKUP_SAVED", clientIpHash(call), null)
            call.respond(
                KeyBackupEnvelopeResponse(
                    exists = true,
                    encryptedBlobB64 = req.encryptedBlobB64,
                    saltB64 = req.saltB64,
                    kdfIterations = req.kdfIterations,
                    backupVersion = req.backupVersion,
                    updatedAtEpochMs = updatedAt
                )
            )
        }

        post("/v1/e2ee/backup/recover") {
            val principal = call.principal<JWTPrincipal>()!!
            val userId = UUID.fromString(principal.payload.subject)
            val sessionId = UUID.fromString(principal.payload.getClaim("sid").asString())
            val (envelope, retryAfter) = chatRepo.recoverKeyBackupRls(userId)
            if (retryAfter != null) {
                telefamRepo.recordAudit(userId, sessionId, "E2EE_BACKUP_RATE_LIMITED", clientIpHash(call), null)
                return@post call.respond(
                    HttpStatusCode.TooManyRequests,
                    ApiErrorResponse("Error has occurred, try again later", retryAfterSeconds = retryAfter)
                )
            }
            telefamRepo.recordAudit(userId, sessionId, "E2EE_PIN_BACKUP_RECOVERED", clientIpHash(call), null)
            call.respond(envelope ?: KeyBackupEnvelopeResponse(exists = false))
        }

        // ── Chats & E2EE Conversations ──

        get("/v1/chats") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHATS_LIST", viewerId.toString(), 120, 60)) return@get
            val query = call.request.queryParameters["q"] ?: ""
            val beforeEpochMs = call.request.queryParameters["beforeEpochMs"]?.toLongOrNull() ?: 0L
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 25
            call.respond(chatRepo.listChatsRls(viewerId, query, beforeEpochMs, limit))
        }

        post("/v1/chats/direct/{targetUserId}") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHATS_OPEN", viewerId.toString(), 60, 60)) return@post
            val targetId = runCatching { UUID.fromString(call.parameters["targetUserId"]) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            when (val res = chatRepo.openDirectChatRls(viewerId, targetId)) {
                is ChatOpenResult.Opened -> call.respond(res.chat)
                ChatOpenResult.InvalidTarget -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
                ChatOpenResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                ChatOpenResult.Blocked -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            }
        }

        get("/v1/chats/{chatId}/messages") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGES_READ", viewerId.toString(), 180, 60)) return@get
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val beforeSeq = call.request.queryParameters["beforeSeq"]?.toLongOrNull() ?: 0L
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 30
            val page = chatRepo.listMessagesRls(viewerId, chatId, beforeSeq, limit)
                ?: return@get call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            call.respond(page)
        }

        post("/v1/chats/{chatId}/messages") {
            val principal = call.principal<JWTPrincipal>()!!
            val senderId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGE_SEND", senderId.toString(), 120, 60)) return@post
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val req = runCatching { Json.decodeFromString<SendMessageRequest>(call.receiveText()) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            when (val res = chatRepo.sendMessageRls(senderId, chatId, req)) {
                is SendMessageResult.Sent -> {
                    realtimeHub.publishChatFrame(
                        res.recipientUserId,
                        ChatWsServerFrame(
                            type = "MESSAGE_NEW",
                            conversationId = chatId.toString(),
                            actorUserId = senderId.toString(),
                            message = res.message,
                            totalUnreadCount = res.recipientTotalUnread
                        )
                    )
                    realtimeHub.publishChatFrame(
                        senderId,
                        ChatWsServerFrame(
                            type = "MESSAGE_SYNC",
                            conversationId = chatId.toString(),
                            actorUserId = senderId.toString(),
                            message = res.message,
                            totalUnreadCount = res.senderTotalUnread
                        )
                    )
                    call.respond(res.message)
                }
                SendMessageResult.Blocked, SendMessageResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                SendMessageResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                SendMessageResult.InvalidInput -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }
        }

        put("/v1/chats/{chatId}/messages/{messageId}/reaction") {
            val principal = call.principal<JWTPrincipal>()!!
            val actorId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGE_REACT", actorId.toString(), 180, 60)) return@put
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val messageId = runCatching { UUID.fromString(call.parameters["messageId"]) }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val req = runCatching { Json.decodeFromString<ReactMessageRequest>(call.receiveText()) }.getOrNull()
                ?: return@put call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            when (val res = chatRepo.reactToMessageRls(actorId, chatId, messageId, req.emoji)) {
                is ReactMessageResult.Updated -> {
                    realtimeHub.publishChatFrames(
                        listOf(actorId, res.recipientUserId),
                        ChatWsServerFrame(
                            type = "MESSAGE_REACTION_UPDATED",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            messageId = res.messageId.toString(),
                            reactions = res.reactions
                        )
                    )
                    call.respond(ReactMessageResponse(messageId = res.messageId.toString(), reactions = res.reactions))
                }
                ReactMessageResult.Blocked, ReactMessageResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                ReactMessageResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                ReactMessageResult.InvalidInput -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }
        }

        patch("/v1/chats/{chatId}/messages/{messageId}") {
            val principal = call.principal<JWTPrincipal>()!!
            val actorId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGE_EDIT", actorId.toString(), 90, 60)) return@patch
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val messageId = runCatching { UUID.fromString(call.parameters["messageId"]) }.getOrNull()
                ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val req = runCatching { Json.decodeFromString<EditMessageRequest>(call.receiveText()) }.getOrNull()
                ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            when (val res = chatRepo.editMessageRls(actorId, chatId, messageId, req)) {
                is EditMessageResult.Edited -> {
                    realtimeHub.publishChatFrames(
                        listOf(actorId, res.recipientUserId),
                        ChatWsServerFrame(
                            type = "MESSAGE_EDITED",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            message = res.message,
                            messageId = res.message.id
                        )
                    )
                    call.respond(res.message)
                }
                EditMessageResult.Blocked, EditMessageResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                EditMessageResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                EditMessageResult.InvalidInput -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }
        }

        post("/v1/chats/{chatId}/messages/{messageId}/pin") {
            val principal = call.principal<JWTPrincipal>()!!
            val actorId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGE_PIN", actorId.toString(), 90, 60)) return@post
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val messageId = runCatching { UUID.fromString(call.parameters["messageId"]) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val bodyTxt = call.receiveText()
            val req = if (bodyTxt.isBlank()) PinMessageRequest(false) else {
                runCatching { Json.decodeFromString<PinMessageRequest>(bodyTxt) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }

            when (val res = chatRepo.pinMessageRls(actorId, chatId, messageId, req.replaceOldest)) {
                is PinMessageResult.Updated -> {
                    realtimeHub.publishChatFrames(
                        listOf(actorId, res.recipientUserId),
                        ChatWsServerFrame(
                            type = "MESSAGE_PINNED",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            messageId = messageId.toString(),
                            pinnedMessages = res.pinnedMessages
                        )
                    )
                    call.respond(PinMessagesResponse(conversationId = chatId.toString(), pinnedMessages = res.pinnedMessages))
                }
                PinMessageResult.MaxPinsReached -> call.respond(
                    HttpStatusCode.Conflict,
                    ApiErrorResponse(error = "Maximum 3 pinned messages reached", actionCode = "PIN_LIMIT_REACHED")
                )
                PinMessageResult.Blocked, PinMessageResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                PinMessageResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
            }
        }

        delete("/v1/chats/{chatId}/messages/{messageId}/pin") {
            val principal = call.principal<JWTPrincipal>()!!
            val actorId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGE_UNPIN", actorId.toString(), 90, 60)) return@delete
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val messageId = runCatching { UUID.fromString(call.parameters["messageId"]) }.getOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            when (val res = chatRepo.unpinMessageRls(actorId, chatId, messageId)) {
                is PinMessageResult.Updated -> {
                    realtimeHub.publishChatFrames(
                        listOf(actorId, res.recipientUserId),
                        ChatWsServerFrame(
                            type = "MESSAGE_UNPINNED",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            messageId = messageId.toString(),
                            pinnedMessages = res.pinnedMessages
                        )
                    )
                    call.respond(PinMessagesResponse(conversationId = chatId.toString(), pinnedMessages = res.pinnedMessages))
                }
                PinMessageResult.Blocked, PinMessageResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                PinMessageResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                PinMessageResult.MaxPinsReached -> call.respond(HttpStatusCode.Conflict, ApiErrorResponse())
            }
        }

        delete("/v1/chats/{chatId}/messages/{messageId}") {
            val principal = call.principal<JWTPrincipal>()!!
            val actorId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MESSAGE_DELETE", actorId.toString(), 120, 60)) return@delete
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val messageId = runCatching { UUID.fromString(call.parameters["messageId"]) }.getOrNull()
                ?: return@delete call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val scope = call.request.queryParameters["scope"] ?: "me"

            when (val res = chatRepo.deleteMessageRls(actorId, chatId, messageId, scope)) {
                is DeleteMessageResult.DeletedForMe -> {
                    realtimeHub.publishChatFrame(
                        actorId,
                        ChatWsServerFrame(
                            type = "MESSAGE_DELETED_FOR_ME",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            messageId = res.messageId.toString(),
                            deletedScope = "me",
                            unreadCount = res.unreadCount,
                            totalUnreadCount = res.totalUnreadCount
                        )
                    )
                    call.respond(
                        DeleteMessageResponse(
                            scope = "me",
                            messageId = res.messageId.toString(),
                            conversationId = chatId.toString(),
                            unreadCount = res.unreadCount,
                            totalUnreadCount = res.totalUnreadCount
                        )
                    )
                }
                is DeleteMessageResult.UnsentForEveryone -> {
                    res.mediaStorageKey?.let { mediaSanitizer.deleteConfinedFile(it) }
                    realtimeHub.publishChatFrame(
                        res.senderId,
                        ChatWsServerFrame(
                            type = "MESSAGE_UNSENT",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            messageId = res.messageId.toString(),
                            pinnedMessages = res.pinnedMessagesForSender,
                            deletedScope = "everyone",
                            unreadCount = res.senderUnreadCount,
                            totalUnreadCount = res.senderTotalUnread
                        )
                    )
                    realtimeHub.publishChatFrame(
                        res.recipientId,
                        ChatWsServerFrame(
                            type = "MESSAGE_UNSENT",
                            conversationId = chatId.toString(),
                            actorUserId = actorId.toString(),
                            messageId = res.messageId.toString(),
                            pinnedMessages = res.pinnedMessagesForRecipient,
                            deletedScope = "everyone",
                            unreadCount = res.recipientUnreadCount,
                            totalUnreadCount = res.recipientTotalUnread
                        )
                    )
                    call.respond(
                        DeleteMessageResponse(
                            scope = "everyone",
                            messageId = res.messageId.toString(),
                            conversationId = chatId.toString(),
                            unreadCount = res.senderUnreadCount,
                            totalUnreadCount = res.senderTotalUnread
                        )
                    )
                }
                DeleteMessageResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                DeleteMessageResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
                DeleteMessageResult.InvalidInput -> call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            }
        }

        post("/v1/chats/{chatId}/voice") {
            val principal = call.principal<JWTPrincipal>()!!
            val uploaderId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_VOICE_UPLOAD", uploaderId.toString(), 40, 3600)) return@post
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            if (!chatRepo.isParticipantRls(uploaderId, chatId)) {
                return@post call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            }
            val peerId = chatRepo.getConversationPeerRls(uploaderId, chatId)
            if (peerId != null && telefamRepo.isBlockedBetween(uploaderId, peerId)) {
                return@post call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            }

            var viewOnce = false
            var audioBytes: ByteArray? = null
            var claimedMime: String? = null
            var claimedExt: String? = null

            val multipart = call.receiveMultipart()
            multipart.forEachPart { part ->
                when (part) {
                    is PartData.FormItem -> {
                        if (part.name == "viewOnce") {
                            viewOnce = part.value.trim().equals("true", ignoreCase = true)
                        }
                    }
                    is PartData.FileItem -> {
                        if ((part.name == "file" || part.name == "audio") && audioBytes == null) {
                            claimedMime = part.contentType?.toString()
                            claimedExt = part.originalFileName.orEmpty().substringAfterLast('.', "")
                            audioBytes = part.provider().toByteArray()
                        }
                    }
                    else -> Unit
                }
                part.dispose()
            }

            val bytes = audioBytes ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val sanitized = mediaSanitizer.inspectAndSanitizeVoice(chatId, uploaderId, bytes, claimedMime, claimedExt)
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            if (!chatRepo.registerVoiceBlobRls(sanitized.blobId, chatId, uploaderId, sanitized.storageKey, sanitized.mimeType, sanitized.byteSize, viewOnce)) {
                mediaSanitizer.deleteConfinedFile(sanitized.storageKey)
                return@post call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            }

            call.respond(
                VoiceUploadResponse(
                    blobId = sanitized.blobId.toString(),
                    url = "/v1/chats/$chatId/voice/${sanitized.blobId}",
                    mimeType = sanitized.mimeType,
                    byteSize = sanitized.byteSize,
                    viewOnce = viewOnce
                )
            )
        }

        get("/v1/chats/{chatId}/voice/{blobId}") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val blobId = runCatching { UUID.fromString(call.parameters["blobId"]) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            val blob = chatRepo.findVoiceBlobForParticipantRls(viewerId, chatId, blobId)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
            if (blob.consumedAt != null) {
                return@get call.respond(HttpStatusCode.Gone, ApiErrorResponse())
            }
            val file = mediaSanitizer.resolveConfinement(blob.storageKey)
                ?: return@get call.respond(HttpStatusCode.NotFound, ApiErrorResponse())

            call.response.header("X-Content-Type-Options", "nosniff")
            call.response.header("Cache-Control", "no-store")
            call.respondBytes(file.readBytes(), ContentType.parse(blob.mimeType))
        }

        suspend fun handleConsumeViewOnce(call: ApplicationCall) {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val messageId = runCatching { UUID.fromString(call.parameters["messageId"]) }.getOrNull()
                ?: return call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            when (val res = chatRepo.consumeViewOnceRls(viewerId, chatId, messageId)) {
                is ViewOnceConsumeResult.Consumed -> {
                    res.mediaStorageKey?.let { mediaSanitizer.deleteConfinedFile(it) }
                    realtimeHub.publishChatFrames(
                        listOf(res.senderId, res.recipientId),
                        ChatWsServerFrame(
                            type = "VIEW_ONCE_CONSUMED",
                            conversationId = chatId.toString(),
                            actorUserId = viewerId.toString(),
                            consumedMessageId = messageId.toString()
                        )
                    )
                    call.respond(ConsumeViewOnceResponse(consumed = true, messageId = messageId.toString()))
                }
                ViewOnceConsumeResult.Forbidden -> call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
                ViewOnceConsumeResult.NotFound -> call.respond(HttpStatusCode.NotFound, ApiErrorResponse())
            }
        }

        post("/v1/chats/{chatId}/messages/{messageId}/consume-view-once") {
            handleConsumeViewOnce(call)
        }
        post("/v1/chats/{chatId}/messages/{messageId}/consume") {
            handleConsumeViewOnce(call)
        }

        post("/v1/chats/{chatId}/read") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val req = runCatching { Json.decodeFromString<MarkReadRequest>(call.receiveText()) }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val (peerId, myTotalUnread) = chatRepo.markReadRls(viewerId, chatId, req.upToSeq)
                ?: return@post call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())

            realtimeHub.publishChatFrame(
                peerId,
                ChatWsServerFrame(
                    type = "MESSAGE_READ",
                    conversationId = chatId.toString(),
                    actorUserId = viewerId.toString(),
                    upToSeq = req.upToSeq
                )
            )
            realtimeHub.publishChatFrame(
                viewerId,
                ChatWsServerFrame(
                    type = "UNREAD_SYNC",
                    conversationId = chatId.toString(),
                    actorUserId = viewerId.toString(),
                    totalUnreadCount = myTotalUnread
                )
            )
            call.respond(MarkReadResponse(readUpToSeq = req.upToSeq, totalUnreadCount = myTotalUnread))
        }

        patch("/v1/chats/{chatId}/settings") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_SETTINGS_UPDATE", viewerId.toString(), 40, 3600)) return@patch
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val req = runCatching { Json.decodeFromString<UpdateChatSettingsRequest>(call.receiveText()) }.getOrNull()
                ?: return@patch call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())

            val (resp, peerId) = chatRepo.updateChatSettingsRls(viewerId, chatId, req)
                ?: return@patch call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())

            if (req.disappearingTtlSec != null) {
                realtimeHub.publishChatFrames(
                    listOf(viewerId, peerId),
                    ChatWsServerFrame(
                        type = "CHAT_SETTINGS_UPDATED",
                        conversationId = chatId.toString(),
                        actorUserId = viewerId.toString(),
                        disappearingTtlSec = resp.disappearingTtlSec
                    )
                )
            }
            call.respond(resp)
        }

        get("/v1/chats/{chatId}/shared-media") {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "CHAT_MEDIA_LIST", viewerId.toString(), 60, 60)) return@get
            val chatId = runCatching { UUID.fromString(call.parameters["chatId"]) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.BadRequest, ApiErrorResponse())
            val kind = call.request.queryParameters["kind"] ?: "MEDIA"
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 30
            val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val res = chatRepo.listSharedMediaRls(viewerId, chatId, kind, limit, offset)
                ?: return@get call.respond(HttpStatusCode.Forbidden, ApiErrorResponse())
            call.respond(res)
        }

        // ── Stickers / GIFs / Clips Proxy (open-mood-sticker-atlas.lovable.app) ──

        suspend fun handleStickers(call: ApplicationCall) {
            val principal = call.principal<JWTPrincipal>()!!
            val viewerId = UUID.fromString(principal.payload.subject)
            if (!enforceRateLimit(call, "STICKERS_READ", viewerId.toString(), 120, 60)) return
            val tab = call.request.queryParameters["tab"] ?: "STICKERS"
            val q = call.request.queryParameters["q"] ?: ""
            val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 1
            call.respond(stickerService.fetchCatalog(tab, q, page))
        }

        get("/v1/stickers") { handleStickers(call) }
        get("/v1/stickers/catalog") { handleStickers(call) }

        // ── Authenticated Real-Time WebSocket ──

        webSocket("/v1/ws/chat") {
            val principal = call.principal<JWTPrincipal>()!!
            val userId = UUID.fromString(principal.payload.subject)

            val writerJob = launch {
                realtimeHub.subscribeChat(userId).collect { frame ->
                    send(Frame.Text(wsJson.encodeToString(frame)))
                }
            }
            send(
                Frame.Text(
                    wsJson.encodeToString(
                        ChatWsServerFrame(
                            type = "WS_CONNECTED",
                            actorUserId = userId.toString()
                        )
                    )
                )
            )
            try {
                for (incomingFrame in incoming) {
                    if (incomingFrame is Frame.Text) {
                        val txt = incomingFrame.readText()
                        val parsed = runCatching { wsJson.decodeFromString<ChatWsClientFrame>(txt) }.getOrNull() ?: continue
                        val cmd = (parsed.type ?: parsed.action ?: "").uppercase()
                        if (cmd == "TYPING" && !parsed.conversationId.isNullOrBlank()) {
                            val cid = runCatching { UUID.fromString(parsed.conversationId) }.getOrNull() ?: continue
                            val peerId = chatRepo.getConversationPeerRls(userId, cid) ?: continue
                            if (!telefamRepo.isBlockedBetween(userId, peerId)) {
                                realtimeHub.publishChatFrame(
                                    peerId,
                                    ChatWsServerFrame(
                                        type = "TYPING_UPDATED",
                                        conversationId = cid.toString(),
                                        actorUserId = userId.toString(),
                                        isTyping = parsed.isTyping == true
                                    )
                                )
                            }
                        }
                    }
                }
            } finally {
                writerJob.cancel()
            }
        }
    }
}
