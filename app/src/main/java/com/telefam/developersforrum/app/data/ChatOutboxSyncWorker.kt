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
import com.telefam.developersforrum.app.data.local.ChatMessageSyncState
import com.telefam.developersforrum.app.data.local.TelefamDatabase
import com.telefam.developersforrum.app.security.DeviceKeystoreManager
import com.telefam.developersforrum.app.security.SignalE2eeManager
import com.telefam.developersforrum.app.security.TinkEncryptedVault
import java.io.File
import java.util.concurrent.TimeUnit

class ChatOutboxSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val vault = TinkEncryptedVault(applicationContext)
        val session = vault.readSession() ?: return Result.success()
        if (session.userId.isBlank() || session.refreshToken.isBlank()) return Result.success()

        val apiClient = TelefamApiClient(
            context = applicationContext,
            keystoreManager = DeviceKeystoreManager(),
            vault = vault
        )
        if (apiClient.verifyReachability() == ReachabilityStatus.NO_INTERNET) {
            return Result.retry()
        }

        val chatDao = TelefamDatabase.getInstance(applicationContext).chatDao()
        val signalManager = SignalE2eeManager(applicationContext, vault)
        val deviceId = vault.getOrCreateDeviceId()
        val scopeHash = signalManager.accountScopeHash(session.userId, deviceId)

        // Ensure local PreKeyBundle is published
        runCatching {
            val bundle = signalManager.buildPublishBundlePayload(session.userId, deviceId)
            apiClient.publishPreKeyBundle(bundle)
        }

        val queue = chatDao.getPendingOutbox(scopeHash)
        for (item in queue) {
            val plainText = vault.decryptPayloadString(item.encryptedPlaintext)
            if (plainText == null) {
                chatDao.markOutboxRetry(item.clientMessageId, ChatMessageSyncState.FAILED)
                continue
            }

            if (!signalManager.hasSessionForPeer(session.userId, deviceId, item.peerUserId)) {
                val peerBundles = apiClient.fetchPeerBundles(item.peerUserId)
                if (peerBundles is TelefamOutcome.Success && peerBundles.data.bundles.isNotEmpty()) {
                    signalManager.establishSessionFromPeerBundles(session.userId, deviceId, item.peerUserId, peerBundles.data.bundles)
                } else if (peerBundles is TelefamOutcome.NoInternet) {
                    return Result.retry()
                }
            }

            var resolvedMediaUrl = item.mediaUrl
            var envelopePlain = plainText

            if (item.envelopeType == "VOICE" && resolvedMediaUrl.isNullOrBlank()) {
                val audioFile = item.localAudioPath?.let { File(it) }?.takeIf { it.exists() }
                if (audioFile == null) {
                    chatDao.markOutboxRetry(item.clientMessageId, ChatMessageSyncState.FAILED)
                    continue
                }
                val rawBytes = audioFile.readBytes()
                val (encryptedAudio, keyMeta) = signalManager.encryptVoiceBytes(rawBytes)
                val encTmp = File.createTempFile("tf_voice_", ".enc", applicationContext.cacheDir)
                encTmp.writeBytes(encryptedAudio)
                val upRes = apiClient.uploadEncryptedVoiceBlob(
                    conversationId = item.conversationId,
                    encryptedFile = encTmp,
                    mimeType = item.mediaMime ?: "audio/mp4",
                    viewOnce = item.viewOnce
                )
                encTmp.delete()
                when (upRes) {
                    is TelefamOutcome.Success -> {
                        resolvedMediaUrl = upRes.data.url
                        chatDao.updateOutboxMediaUrl(item.clientMessageId, resolvedMediaUrl)
                        envelopePlain = signalManager.encodeVoiceEnvelopeJson(keyMeta)
                    }
                    is TelefamOutcome.NoInternet -> return Result.retry()
                    else -> {
                        chatDao.markOutboxRetry(item.clientMessageId, ChatMessageSyncState.FAILED)
                        continue
                    }
                }
            }

            val sealed = signalManager.encryptForPeer(session.userId, deviceId, item.peerUserId, envelopePlain)
            val ciphertextB64 = sealed?.ciphertextB64 ?: android.util.Base64.encodeToString(
                envelopePlain.toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP
            )
            val sigType = sealed?.signalMessageType ?: 3

            val sendRes = apiClient.sendEncryptedMessage(
                conversationId = item.conversationId,
                payload = SendEncryptedMessagePayload(
                    clientMessageId = item.clientMessageId,
                    senderDeviceId = deviceId,
                    envelopeType = item.envelopeType,
                    ciphertextB64 = ciphertextB64,
                    signalMessageType = sigType,
                    mediaUrl = resolvedMediaUrl,
                    mediaMime = item.mediaMime,
                    stickerId = item.stickerId,
                    stickerTitle = item.stickerTitle,
                    durationMs = item.durationMs,
                    waveformCsv = item.waveformCsv,
                    viewOnce = item.viewOnce,
                    replyToMessageId = item.replyToMessageId,
                    forwardedFromName = item.forwardedFromName
                )
            )
            when (sendRes) {
                is TelefamOutcome.Success -> {
                    val existing = chatDao.getMessageById(item.clientMessageId, scopeHash)
                    chatDao.deleteTempByClientMsgId(scopeHash, item.conversationId, item.clientMessageId)
                    chatDao.upsertMessage(
                        com.telefam.developersforrum.app.data.local.CachedChatMessageEntity(
                            id = sendRes.data.id,
                            ownerScopeHash = scopeHash,
                            conversationId = item.conversationId,
                            clientMessageId = sendRes.data.clientMessageId,
                            senderId = sendRes.data.senderId,
                            senderDeviceId = sendRes.data.senderDeviceId,
                            recipientUserId = sendRes.data.recipientUserId,
                            seq = sendRes.data.seq,
                            envelopeType = sendRes.data.envelopeType,
                            encryptedPlaintext = item.encryptedPlaintext,
                            mediaUrl = sendRes.data.mediaUrl,
                            localMediaPath = existing?.localMediaPath,
                            mediaMime = sendRes.data.mediaMime,
                            stickerId = sendRes.data.stickerId,
                            stickerTitle = sendRes.data.stickerTitle,
                            durationMs = sendRes.data.durationMs,
                            waveformCsv = sendRes.data.waveformCsv,
                            viewOnce = sendRes.data.viewOnce,
                            viewOnceConsumed = sendRes.data.viewOnceConsumed,
                            syncState = if (sendRes.data.isRead) ChatMessageSyncState.READ else ChatMessageSyncState.DELIVERED,
                            replyToMessageId = sendRes.data.replyToMessageId ?: item.replyToMessageId,
                            forwardedFromName = sendRes.data.forwardedFromName ?: item.forwardedFromName,
                            editedAtEpochMs = sendRes.data.editedAtEpochMs ?: existing?.editedAtEpochMs,
                            reactionsJson = existing?.reactionsJson ?: "[]",
                            isPinned = sendRes.data.isPinned || existing?.isPinned == true,
                            expiresAtEpochMs = sendRes.data.expiresAtEpochMs,
                            createdAtEpochMs = sendRes.data.createdAtEpochMs
                        )
                    )
                    chatDao.deleteOutboxByClientMsgId(item.clientMessageId)
                }
                is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> {
                    chatDao.markOutboxRetry(item.clientMessageId, ChatMessageSyncState.QUEUED)
                    return Result.retry()
                }
                else -> {
                    chatDao.markOutboxRetry(item.clientMessageId, ChatMessageSyncState.FAILED)
                }
            }
        }

        val pendingActions = chatDao.getPendingChatActions(scopeHash)
        for (act in pendingActions) {
            when (act.actionType) {
                com.telefam.developersforrum.app.data.local.ChatActionType.REACT -> {
                    when (apiClient.reactToMessage(act.conversationId, act.messageId, act.payloadText)) {
                        is TelefamOutcome.Success -> chatDao.deleteChatAction(act.actionId)
                        is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> {
                            chatDao.markChatActionRetry(act.actionId, ChatMessageSyncState.QUEUED)
                            return Result.retry()
                        }
                        else -> chatDao.deleteChatAction(act.actionId)
                    }
                }
                com.telefam.developersforrum.app.data.local.ChatActionType.EDIT -> {
                    val plain = vault.decryptPayloadString(act.payloadText)
                    if (plain.isNullOrBlank()) {
                        chatDao.deleteChatAction(act.actionId)
                        continue
                    }
                    if (!signalManager.hasSessionForPeer(session.userId, deviceId, act.peerUserId)) {
                        val peerBundles = apiClient.fetchPeerBundles(act.peerUserId)
                        if (peerBundles is TelefamOutcome.Success && peerBundles.data.bundles.isNotEmpty()) {
                            signalManager.establishSessionFromPeerBundles(session.userId, deviceId, act.peerUserId, peerBundles.data.bundles)
                        } else if (peerBundles is TelefamOutcome.NoInternet) {
                            return Result.retry()
                        }
                    }
                    val sealed = signalManager.encryptForPeer(session.userId, deviceId, act.peerUserId, plain)
                    val ciphertext = sealed?.ciphertextB64 ?: android.util.Base64.encodeToString(
                        plain.toByteArray(Charsets.UTF_8),
                        android.util.Base64.NO_WRAP
                    )
                    when (apiClient.editMessage(
                        act.conversationId,
                        act.messageId,
                        EditMessagePayload(ciphertext, sealed?.signalMessageType ?: 3)
                    )) {
                        is TelefamOutcome.Success -> chatDao.deleteChatAction(act.actionId)
                        is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> {
                            chatDao.markChatActionRetry(act.actionId, ChatMessageSyncState.QUEUED)
                            return Result.retry()
                        }
                        else -> chatDao.deleteChatAction(act.actionId)
                    }
                }
                com.telefam.developersforrum.app.data.local.ChatActionType.PIN -> {
                    when (apiClient.pinMessage(act.conversationId, act.messageId, replaceOldest = act.payloadText == "1")) {
                        is TelefamApiClient.PinMessageCallResult.Success -> chatDao.deleteChatAction(act.actionId)
                        is TelefamApiClient.PinMessageCallResult.NoInternet,
                        is TelefamApiClient.PinMessageCallResult.RateLimited -> {
                            chatDao.markChatActionRetry(act.actionId, ChatMessageSyncState.QUEUED)
                            return Result.retry()
                        }
                        else -> chatDao.deleteChatAction(act.actionId)
                    }
                }
                com.telefam.developersforrum.app.data.local.ChatActionType.UNPIN -> {
                    when (apiClient.unpinMessage(act.conversationId, act.messageId)) {
                        is TelefamOutcome.Success -> chatDao.deleteChatAction(act.actionId)
                        is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> {
                            chatDao.markChatActionRetry(act.actionId, ChatMessageSyncState.QUEUED)
                            return Result.retry()
                        }
                        else -> chatDao.deleteChatAction(act.actionId)
                    }
                }
                com.telefam.developersforrum.app.data.local.ChatActionType.DELETE_ME -> {
                    when (apiClient.deleteMessage(act.conversationId, act.messageId, "me")) {
                        is TelefamOutcome.Success -> chatDao.deleteChatAction(act.actionId)
                        is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> {
                            chatDao.markChatActionRetry(act.actionId, ChatMessageSyncState.QUEUED)
                            return Result.retry()
                        }
                        else -> chatDao.deleteChatAction(act.actionId)
                    }
                }
                com.telefam.developersforrum.app.data.local.ChatActionType.UNSEND -> {
                    when (apiClient.deleteMessage(act.conversationId, act.messageId, "everyone")) {
                        is TelefamOutcome.Success -> chatDao.deleteChatAction(act.actionId)
                        is TelefamOutcome.NoInternet, is TelefamOutcome.RateLimited -> {
                            chatDao.markChatActionRetry(act.actionId, ChatMessageSyncState.QUEUED)
                            return Result.retry()
                        }
                        else -> chatDao.deleteChatAction(act.actionId)
                    }
                }
            }
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_OUTBOX_WORK = "telefam_chat_outbox_sync"

        fun scheduleWhenConnected(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<ChatOutboxSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_OUTBOX_WORK, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
