package com.telefam.developersforrum.app.ui.viewmodel

import android.content.Context
import android.media.MediaPlayer
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.ChatConversationItem
import com.telefam.developersforrum.app.data.ChatMessageItem
import com.telefam.developersforrum.app.data.MessageTranslator
import com.telefam.developersforrum.app.data.MlKitOnDeviceTranslator
import com.telefam.developersforrum.app.data.OnDeviceTranslationResult
import com.telefam.developersforrum.app.data.PinnedMessageItem
import com.telefam.developersforrum.app.data.StickerCatalogUiItem
import com.telefam.developersforrum.app.data.TelefamApiClient
import com.telefam.developersforrum.app.data.TelefamChatRepository
import com.telefam.developersforrum.app.data.TelefamOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class ChatsFilterTab { ALL, GROUPS, CHANNELS }
enum class StickerTab { GIFS, STICKERS, CLIPS }

data class VoiceDraftState(
    val file: File,
    val durationMs: Int,
    val waveform: List<Int>,
    val viewOnce: Boolean = false
)

data class MessageTranslationUiState(
    val isLoading: Boolean = false,
    val translatedText: String? = null,
    val sourceLangTag: String? = null,
    val targetLangTag: String? = null,
    val showOriginal: Boolean = false,
    val statusNotice: String? = null
)

data class ChatUiState(
    val activeConversationId: String? = null,
    val activeConversation: ChatConversationItem? = null,
    val conversations: List<ChatConversationItem> = emptyList(),
    val totalUnreadCount: Int = 0,
    val chatsSearchQuery: String = "",
    val showChatsSearchBar: Boolean = false,
    val chatsFilterTab: ChatsFilterTab = ChatsFilterTab.ALL,
    val isChatsInitialLoading: Boolean = false,
    val isChatsRefreshing: Boolean = false,
    val isChatsLoadingMore: Boolean = false,
    val chatsHasMore: Boolean = false,
    val chatsNextBeforeEpochMs: Long = 0L,
    val chatsBannerError: TelefamBannerError = TelefamBannerError.NONE,
    val messages: List<ChatMessageItem> = emptyList(),
    val pinnedMessages: List<PinnedMessageItem> = emptyList(),
    val activePinIndex: Int = 0,
    val isMessagesLoading: Boolean = false,
    val isMessagesLoadingMore: Boolean = false,
    val messagesHasMore: Boolean = false,
    val messagesNextBeforeSeq: Long = 0L,
    val messagesBannerError: TelefamBannerError = TelefamBannerError.NONE,
    val peerIsTyping: Boolean = false,
    val composerText: String = "",
    val showStickerDrawer: Boolean = false,
    val stickerTab: StickerTab = StickerTab.GIFS,
    val stickerSearchQuery: String = "",
    val stickers: List<StickerCatalogUiItem> = emptyList(),
    val isStickersLoading: Boolean = false,
    val stickerUpstreamAvailable: Boolean = true,
    val greetingSticker: StickerCatalogUiItem? = null,
    val voiceDraft: VoiceDraftState? = null,
    val playingMessageId: String? = null,
    val isPlayingAudio: Boolean = false,
    val showSharedMediaSheet: Boolean = false,
    val sharedMediaItems: List<ChatMessageItem> = emptyList(),
    val isSharedMediaLoading: Boolean = false,
    val showSafetyNumberSheet: Boolean = false,
    val safetyNumberBlocks: List<String> = emptyList(),
    val showDisappearingDialog: Boolean = false,
    val showE2eeBackupSheet: Boolean = false,
    val hasPinBackup: Boolean = false,
    val serverBackupExists: Boolean? = null,
    val isBackupBusy: Boolean = false,
    val backupToast: String? = null,
    val exportedPairingCode: String? = null,
    val wsConnected: Boolean = false,
    val selectedMessageForMenu: ChatMessageItem? = null,
    val showExtendedEmojiPicker: Boolean = false,
    val showDeleteScopeSubmenu: Boolean = false,
    val replyTarget: ChatMessageItem? = null,
    val editingMessage: ChatMessageItem? = null,
    val forwardSourceMessage: ChatMessageItem? = null,
    val pendingPinReplaceMessageId: String? = null,
    val translationsByMessageId: Map<String, MessageTranslationUiState> = emptyMap(),
    val vaporizingMessageIds: Set<String> = emptySet(),
    val highlightedMessageId: String? = null,
    val chatActionNotice: String? = null
)

class TelefamChatController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val chatRepo: TelefamChatRepository,
    private val currentUserIdProvider: () -> String?,
    private val isSensitiveBlockedProvider: () -> Boolean,
    private val translator: MessageTranslator = MlKitOnDeviceTranslator(appContext)
) {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var unreadJob: Job? = null
    private var conversationsJob: Job? = null
    private var messagesJob: Job? = null
    private var pinnedJob: Job? = null
    private var typingJob: Job? = null
    private var wsStatusJob: Job? = null
    private var vaporizeJob: Job? = null
    private var highlightJob: Job? = null
    private var chatsSearchJob: Job? = null
    private var stickerSearchJob: Job? = null

    private var mediaPlayer: MediaPlayer? = null
    private var activeViewOnceTempFile: File? = null
    private var activeViewOnceMsgId: String? = null
    private var activeViewOnceConvId: String? = null

    fun startSession() {
        val scopeHash = chatRepo.currentScopeHash() ?: return
        if (scopeHash.isBlank()) return

        observeUnreadCount()
        observeConversationsList("")
        observeTypingAndWs()
        chatRepo.startChatRealtime()

        scope.launch {
            chatRepo.ensureE2eeReadyAndPublishBundle()
            val hasPin = chatRepo.hasLocalPinBackup()
            _state.update { it.copy(hasPinBackup = hasPin) }
            refreshChats(isPullToRefresh = false)
            val greeting = chatRepo.getOrFetchGreetingSticker()
            _state.update { it.copy(greetingSticker = greeting) }
        }
    }

    fun resetOnSignOut() {
        stopPlaybackInternal(consumeIfViewOnce = true)
        unreadJob?.cancel()
        conversationsJob?.cancel()
        messagesJob?.cancel()
        pinnedJob?.cancel()
        typingJob?.cancel()
        wsStatusJob?.cancel()
        vaporizeJob?.cancel()
        highlightJob?.cancel()
        chatsSearchJob?.cancel()
        stickerSearchJob?.cancel()
        _state.value.voiceDraft?.file?.delete()
        chatRepo.stopChatRealtime()
        _state.value = ChatUiState()
    }

    private fun observeUnreadCount() {
        unreadJob?.cancel()
        unreadJob = scope.launch {
            chatRepo.observeTotalUnread().collect { total ->
                _state.update { it.copy(totalUnreadCount = total) }
            }
        }
    }

    private fun observeConversationsList(query: String) {
        conversationsJob?.cancel()
        conversationsJob = scope.launch {
            chatRepo.observeConversations(query).collect { list ->
                val activeId = _state.value.activeConversationId
                val activeUpdated = activeId?.let { id -> list.firstOrNull { it.conversationId == id } }
                _state.update { st ->
                    st.copy(
                        conversations = list,
                        activeConversation = activeUpdated ?: st.activeConversation
                    )
                }
            }
        }
    }

    private fun observeTypingAndWs() {
        typingJob?.cancel()
        typingJob = scope.launch {
            chatRepo.typingByConversation.collect { map ->
                val activeId = _state.value.activeConversationId
                val typing = activeId != null && map[activeId] == true
                _state.update { it.copy(peerIsTyping = typing) }
            }
        }
        wsStatusJob?.cancel()
        wsStatusJob = scope.launch {
            chatRepo.wsConnected.collect { connected ->
                _state.update { it.copy(wsConnected = connected) }
            }
        }
        vaporizeJob?.cancel()
        vaporizeJob = scope.launch {
            chatRepo.vaporizingMessageIds.collect { ids ->
                _state.update { it.copy(vaporizingMessageIds = ids) }
            }
        }
    }

    fun toggleChatsSearchBar() {
        val nextShow = !_state.value.showChatsSearchBar
        _state.update {
            it.copy(
                showChatsSearchBar = nextShow,
                chatsSearchQuery = if (!nextShow) "" else it.chatsSearchQuery
            )
        }
        if (!nextShow) {
            observeConversationsList("")
            refreshChats(isPullToRefresh = false)
        }
    }

    fun updateChatsSearchQuery(query: String) {
        val clean = query.take(48)
        _state.update { it.copy(chatsSearchQuery = clean) }
        observeConversationsList(clean)
        chatsSearchJob?.cancel()
        chatsSearchJob = scope.launch {
            delay(280L)
            refreshChats(isPullToRefresh = false)
        }
    }

    fun selectChatsFilter(tab: ChatsFilterTab) {
        _state.update { it.copy(chatsFilterTab = tab) }
    }

    fun refreshChats(isPullToRefresh: Boolean) {
        val st = _state.value
        scope.launch {
            val hasVisibleCache = st.conversations.isNotEmpty()
            _state.update {
                it.copy(
                    isChatsInitialLoading = !isPullToRefresh && !hasVisibleCache,
                    isChatsRefreshing = isPullToRefresh,
                    chatsBannerError = TelefamBannerError.NONE
                )
            }
            when (val res = chatRepo.refreshChats(query = st.chatsSearchQuery, beforeEpochMs = 0L, limit = 25)) {
                is TelefamOutcome.Success -> {
                    _state.update {
                        it.copy(
                            isChatsInitialLoading = false,
                            isChatsRefreshing = false,
                            chatsHasMore = res.data.hasMore,
                            chatsNextBeforeEpochMs = res.data.nextBeforeEpochMs,
                            chatsBannerError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _state.update {
                        it.copy(
                            isChatsInitialLoading = false,
                            isChatsRefreshing = false,
                            chatsBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _state.update {
                        it.copy(
                            isChatsInitialLoading = false,
                            isChatsRefreshing = false,
                            chatsBannerError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _state.update {
                        it.copy(
                            isChatsInitialLoading = false,
                            isChatsRefreshing = false,
                            chatsBannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun loadMoreChats() {
        val st = _state.value
        if (st.isChatsLoadingMore || !st.chatsHasMore || st.chatsNextBeforeEpochMs <= 0L) return
        scope.launch {
            _state.update { it.copy(isChatsLoadingMore = true) }
            when (val res = chatRepo.refreshChats(st.chatsSearchQuery, st.chatsNextBeforeEpochMs, 25)) {
                is TelefamOutcome.Success -> _state.update {
                    it.copy(
                        isChatsLoadingMore = false,
                        chatsHasMore = res.data.hasMore,
                        chatsNextBeforeEpochMs = res.data.nextBeforeEpochMs
                    )
                }
                else -> _state.update { it.copy(isChatsLoadingMore = false) }
            }
        }
    }

    fun openConversation(item: ChatConversationItem) {
        openConversationInternal(item)
    }

    fun openDirectChatWithUser(targetUserId: String, onError: (TelefamBannerError) -> Unit = {}) {
        if (isSensitiveBlockedProvider()) return
        scope.launch {
            when (val res = chatRepo.openDirectChat(targetUserId)) {
                is TelefamOutcome.Success -> openConversationInternal(res.data)
                TelefamOutcome.NoInternet -> onError(TelefamBannerError.NO_INTERNET)
                is TelefamOutcome.RateLimited -> onError(TelefamBannerError.RATE_LIMITED)
                else -> onError(TelefamBannerError.GENERIC_ERROR)
            }
        }
    }

    private fun openConversationInternal(item: ChatConversationItem) {
        stopPlaybackInternal(consumeIfViewOnce = true)
        _state.update {
            it.copy(
                activeConversationId = item.conversationId,
                activeConversation = item,
                messages = emptyList(),
                pinnedMessages = emptyList(),
                activePinIndex = 0,
                isMessagesLoading = true,
                messagesBannerError = TelefamBannerError.NONE,
                showStickerDrawer = false,
                composerText = "",
                peerIsTyping = false,
                selectedMessageForMenu = null,
                showExtendedEmojiPicker = false,
                showDeleteScopeSubmenu = false,
                replyTarget = null,
                editingMessage = null,
                forwardSourceMessage = null,
                pendingPinReplaceMessageId = null,
                translationsByMessageId = emptyMap(),
                highlightedMessageId = null
            )
        }
        pinnedJob?.cancel()
        pinnedJob = scope.launch {
            chatRepo.observePinnedMessages(item.conversationId).collect { pins ->
                _state.update { st ->
                    val nextIdx = if (pins.isEmpty()) 0 else st.activePinIndex.coerceIn(0, pins.lastIndex)
                    st.copy(pinnedMessages = pins, activePinIndex = nextIdx)
                }
            }
        }
        messagesJob?.cancel()
        messagesJob = scope.launch {
            chatRepo.observeMessages(item.conversationId).collect { list ->
                _state.update { st ->
                    st.copy(
                        messages = list,
                        isMessagesLoading = false
                    )
                }
                val maxSeq = list.maxOfOrNull { it.seq } ?: 0L
                val myId = currentUserIdProvider()
                val hasUnreadIncoming = list.any { it.senderId != myId && it.seq > 0L }
                if (maxSeq > 0L && (item.unreadCount > 0 || hasUnreadIncoming)) {
                    scope.launch { chatRepo.markConversationRead(item.conversationId, maxSeq) }
                }
            }
        }
        scope.launch {
            if (_state.value.greetingSticker == null) {
                val greeting = chatRepo.getOrFetchGreetingSticker()
                _state.update { it.copy(greetingSticker = greeting) }
            }
            when (val res = chatRepo.loadMessages(item.conversationId, beforeSeq = 0L, limit = 30)) {
                is TelefamOutcome.Success -> {
                    _state.update {
                        it.copy(
                            isMessagesLoading = false,
                            messagesHasMore = res.data.hasMore,
                            messagesNextBeforeSeq = res.data.nextBeforeSeq,
                            messagesBannerError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _state.update {
                        it.copy(isMessagesLoading = false, messagesBannerError = TelefamBannerError.NO_INTERNET)
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _state.update {
                        it.copy(isMessagesLoading = false, messagesBannerError = TelefamBannerError.RATE_LIMITED)
                    }
                }
                else -> {
                    _state.update {
                        it.copy(isMessagesLoading = false, messagesBannerError = TelefamBannerError.GENERIC_ERROR)
                    }
                }
            }
        }
    }

    fun closeConversation() {
        val convId = _state.value.activeConversationId
        if (convId != null) {
            chatRepo.sendTypingIndicator(convId, false)
        }
        stopPlaybackInternal(consumeIfViewOnce = true)
        messagesJob?.cancel()
        pinnedJob?.cancel()
        highlightJob?.cancel()
        _state.value.voiceDraft?.file?.delete()
        _state.update {
            it.copy(
                activeConversationId = null,
                activeConversation = null,
                messages = emptyList(),
                pinnedMessages = emptyList(),
                activePinIndex = 0,
                showStickerDrawer = false,
                voiceDraft = null,
                composerText = "",
                peerIsTyping = false,
                showSharedMediaSheet = false,
                showSafetyNumberSheet = false,
                showDisappearingDialog = false,
                selectedMessageForMenu = null,
                showExtendedEmojiPicker = false,
                showDeleteScopeSubmenu = false,
                replyTarget = null,
                editingMessage = null,
                forwardSourceMessage = null,
                pendingPinReplaceMessageId = null,
                translationsByMessageId = emptyMap(),
                highlightedMessageId = null,
                chatActionNotice = null
            )
        }
    }

    fun loadOlderMessages() {
        val st = _state.value
        val convId = st.activeConversationId ?: return
        if (st.isMessagesLoadingMore || !st.messagesHasMore || st.messagesNextBeforeSeq <= 0L) return
        scope.launch {
            _state.update { it.copy(isMessagesLoadingMore = true) }
            when (val res = chatRepo.loadMessages(convId, st.messagesNextBeforeSeq, 30)) {
                is TelefamOutcome.Success -> _state.update {
                    it.copy(
                        isMessagesLoadingMore = false,
                        messagesHasMore = res.data.hasMore,
                        messagesNextBeforeSeq = res.data.nextBeforeSeq
                    )
                }
                else -> _state.update { it.copy(isMessagesLoadingMore = false) }
            }
        }
    }

    fun updateComposerText(text: String) {
        val bounded = text.take(4000)
        _state.update { it.copy(composerText = bounded) }
        val convId = _state.value.activeConversationId ?: return
        chatRepo.sendTypingIndicator(convId, bounded.isNotEmpty())
    }

    fun sendComposerText() {
        val st = _state.value
        val conv = st.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        val clean = NativeCoreEngine.sanitizeChatMessage(st.composerText).orEmpty()
        if (clean.isBlank()) return
        val editTarget = st.editingMessage
        val replyToId = st.replyTarget?.id
        _state.update {
            it.copy(
                composerText = "",
                editingMessage = null,
                replyTarget = null
            )
        }
        chatRepo.sendTypingIndicator(conv.conversationId, false)
        scope.launch {
            if (editTarget != null) {
                chatRepo.editMessage(
                    conversationId = conv.conversationId,
                    peerUserId = conv.peerUserId,
                    messageId = editTarget.id,
                    newRawText = clean
                )
            } else {
                chatRepo.sendTextOrStickerMessage(
                    conversationId = conv.conversationId,
                    peerUserId = conv.peerUserId,
                    envelopeType = "TEXT",
                    rawText = clean,
                    replyToMessageId = replyToId
                )
            }
        }
    }

    fun sendGreetingOrSticker(item: StickerCatalogUiItem) {
        val st = _state.value
        val conv = st.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        val type = when (item.tab.uppercase()) {
            "GIFS" -> "GIF"
            "CLIPS" -> "CLIP"
            else -> "STICKER"
        }
        val replyToId = st.replyTarget?.id
        _state.update { it.copy(showStickerDrawer = false, replyTarget = null) }
        scope.launch {
            chatRepo.sendTextOrStickerMessage(
                conversationId = conv.conversationId,
                peerUserId = conv.peerUserId,
                envelopeType = type,
                rawText = item.title,
                stickerItem = item,
                replyToMessageId = replyToId
            )
        }
    }

    fun toggleStickerDrawer() {
        val next = !_state.value.showStickerDrawer
        _state.update { it.copy(showStickerDrawer = next) }
        if (next) {
            loadStickersForCurrentTab()
        }
    }

    fun selectStickerTab(tab: StickerTab) {
        _state.update { it.copy(stickerTab = tab) }
        loadStickersForCurrentTab()
    }

    fun updateStickerSearch(query: String) {
        val clean = query.take(40)
        _state.update { it.copy(stickerSearchQuery = clean) }
        stickerSearchJob?.cancel()
        stickerSearchJob = scope.launch {
            delay(250L)
            loadStickersForCurrentTab()
        }
    }

    private fun loadStickersForCurrentTab() {
        val st = _state.value
        scope.launch {
            _state.update { it.copy(isStickersLoading = true) }
            val (items, available) = chatRepo.loadStickerTab(st.stickerTab.name, st.stickerSearchQuery)
            _state.update {
                it.copy(
                    isStickersLoading = false,
                    stickers = items,
                    stickerUpstreamAvailable = available
                )
            }
        }
    }

    fun attachRecordedVoiceDraft(file: File, durationMs: Int, waveform: List<Int>) {
        _state.value.voiceDraft?.file?.delete()
        _state.update {
            it.copy(
                voiceDraft = VoiceDraftState(file = file, durationMs = durationMs.coerceAtLeast(300), waveform = waveform),
                showStickerDrawer = false
            )
        }
    }

    fun toggleVoiceDraftViewOnce() {
        _state.update { st ->
            val draft = st.voiceDraft ?: return@update st
            st.copy(voiceDraft = draft.copy(viewOnce = !draft.viewOnce))
        }
    }

    fun discardVoiceDraft() {
        stopPlaybackInternal(consumeIfViewOnce = false)
        _state.value.voiceDraft?.file?.delete()
        _state.update { it.copy(voiceDraft = null) }
    }

    fun sendVoiceDraft() {
        val st = _state.value
        val conv = st.activeConversation ?: return
        val draft = st.voiceDraft ?: return
        if (isSensitiveBlockedProvider()) return
        stopPlaybackInternal(consumeIfViewOnce = false)
        val replyToId = st.replyTarget?.id
        _state.update { it.copy(voiceDraft = null, replyTarget = null) }
        scope.launch {
            chatRepo.sendVoiceMessage(
                conversationId = conv.conversationId,
                peerUserId = conv.peerUserId,
                audioFile = draft.file,
                durationMs = draft.durationMs,
                waveform = draft.waveform,
                viewOnce = draft.viewOnce,
                replyToMessageId = replyToId
            )
            runCatching { draft.file.delete() }
        }
    }

    fun toggleDraftPlayback() {
        val draft = _state.value.voiceDraft ?: return
        if (_state.value.playingMessageId == "__DRAFT__" && _state.value.isPlayingAudio) {
            stopPlaybackInternal(consumeIfViewOnce = false)
            return
        }
        startAudioFilePlayback("__DRAFT__", null, draft.file, isViewOnce = false)
    }

    fun toggleVoiceMessagePlayback(msg: ChatMessageItem, onError: (TelefamBannerError) -> Unit = {}) {
        val myId = currentUserIdProvider()
        if (msg.viewOnce && (msg.senderId == myId || msg.viewOnceConsumed)) {
            return
        }
        if (_state.value.playingMessageId == msg.id && _state.value.isPlayingAudio) {
            stopPlaybackInternal(consumeIfViewOnce = true)
            return
        }
        scope.launch {
            when (val res = chatRepo.prepareVoiceFileForPlayback(msg)) {
                is TelefamOutcome.Success -> {
                    startAudioFilePlayback(msg.id, msg.conversationId, res.data, isViewOnce = msg.viewOnce)
                }
                TelefamOutcome.NoInternet -> onError(TelefamBannerError.NO_INTERNET)
                is TelefamOutcome.RateLimited -> onError(TelefamBannerError.RATE_LIMITED)
                else -> onError(TelefamBannerError.GENERIC_ERROR)
            }
        }
    }

    private fun startAudioFilePlayback(messageId: String, convId: String?, file: File, isViewOnce: Boolean) {
        stopPlaybackInternal(consumeIfViewOnce = true)
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener {
                    stopPlaybackInternal(consumeIfViewOnce = true)
                }
                start()
            }
            mediaPlayer = mp
            if (isViewOnce) {
                activeViewOnceMsgId = messageId
                activeViewOnceConvId = convId
                activeViewOnceTempFile = file
            }
            _state.update { it.copy(playingMessageId = messageId, isPlayingAudio = true) }
        }.onFailure {
            if (isViewOnce) runCatching { file.delete() }
            _state.update { it.copy(playingMessageId = null, isPlayingAudio = false) }
        }
    }

    private fun stopPlaybackInternal(consumeIfViewOnce: Boolean) {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        val voMsg = activeViewOnceMsgId
        val voConv = activeViewOnceConvId
        val voFile = activeViewOnceTempFile
        activeViewOnceMsgId = null
        activeViewOnceConvId = null
        activeViewOnceTempFile = null
        _state.update { it.copy(playingMessageId = null, isPlayingAudio = false) }

        if (consumeIfViewOnce && voMsg != null && voConv != null) {
            scope.launch {
                chatRepo.consumeViewOnceAfterPlayback(voConv, voMsg, voFile)
            }
        }
    }

    fun toggleMuteActiveChat() {
        val conv = _state.value.activeConversation ?: return
        scope.launch {
            chatRepo.updateChatSettings(conv.conversationId, isMuted = !conv.isMuted)
        }
    }

    fun openDisappearingDialog() {
        _state.update { it.copy(showDisappearingDialog = true) }
    }

    fun dismissDisappearingDialog() {
        _state.update { it.copy(showDisappearingDialog = false) }
    }

    fun setDisappearingTtl(ttlSec: Long) {
        val conv = _state.value.activeConversation ?: return
        _state.update { it.copy(showDisappearingDialog = false) }
        scope.launch {
            chatRepo.updateChatSettings(conv.conversationId, disappearingTtlSec = ttlSec)
        }
    }

    fun openSharedMediaSheet() {
        val conv = _state.value.activeConversation ?: return
        _state.update { it.copy(showSharedMediaSheet = true, isSharedMediaLoading = true) }
        scope.launch {
            val items = chatRepo.fetchSharedMedia(conv.conversationId)
            _state.update { it.copy(sharedMediaItems = items, isSharedMediaLoading = false) }
        }
    }

    fun dismissSharedMediaSheet() {
        _state.update { it.copy(showSharedMediaSheet = false) }
    }

    fun openSafetyNumberSheet() {
        val conv = _state.value.activeConversation ?: return
        val code = chatRepo.computeSafetyNumberForPeer(conv.peerUserId, conv.peerIdentityKeyB64)
        val blocks = code?.chunked(5) ?: List(12) { "00000" }
        _state.update { it.copy(showSafetyNumberSheet = true, safetyNumberBlocks = blocks) }
    }

    fun dismissSafetyNumberSheet() {
        _state.update { it.copy(showSafetyNumberSheet = false) }
    }

    fun toggleBlockActivePeer() {
        val conv = _state.value.activeConversation ?: return
        val targetBlock = !conv.isBlockedByViewer
        scope.launch {
            chatRepo.setBlockFromChat(conv.peerUserId, targetBlock)
        }
    }

    fun openE2eeBackupSheet() {
        _state.update {
            it.copy(
                showE2eeBackupSheet = true,
                backupToast = null,
                exportedPairingCode = null
            )
        }
        scope.launch {
            val res = chatRepo.checkServerBackupExists()
            if (res is TelefamOutcome.Success) {
                _state.update { it.copy(serverBackupExists = res.data) }
            }
        }
    }

    fun dismissE2eeBackupSheet() {
        _state.update { it.copy(showE2eeBackupSheet = false, backupToast = null) }
    }

    fun savePinBackup(pin: String) {
        if (pin.trim().length < 6) {
            _state.update { it.copy(backupToast = "6+ digit PIN required") }
            return
        }
        scope.launch {
            _state.update { it.copy(isBackupBusy = true, backupToast = null) }
            when (chatRepo.setupPinKeyBackup(pin)) {
                is TelefamOutcome.Success -> _state.update {
                    it.copy(isBackupBusy = false, hasPinBackup = true, serverBackupExists = true, backupToast = "Saved")
                }
                TelefamOutcome.NoInternet -> _state.update {
                    it.copy(isBackupBusy = false, backupToast = "No internet, try again")
                }
                else -> _state.update {
                    it.copy(isBackupBusy = false, backupToast = "Error has occurred, try again")
                }
            }
        }
    }

    fun recoverPinBackup(pin: String) {
        scope.launch {
            _state.update { it.copy(isBackupBusy = true, backupToast = null) }
            when (chatRepo.recoverPinKeyBackup(pin)) {
                is TelefamOutcome.Success -> _state.update {
                    it.copy(isBackupBusy = false, hasPinBackup = true, backupToast = "Restored")
                }
                TelefamOutcome.NoInternet -> _state.update {
                    it.copy(isBackupBusy = false, backupToast = "No internet, try again")
                }
                is TelefamOutcome.RateLimited -> _state.update {
                    it.copy(isBackupBusy = false, backupToast = "Error has occurred, try again later")
                }
                else -> _state.update {
                    it.copy(isBackupBusy = false, backupToast = "Error has occurred, try again")
                }
            }
        }
    }

    fun exportDeviceCode(secret: String) {
        val code = chatRepo.exportLinkedDeviceCode(secret)
        _state.update {
            it.copy(
                exportedPairingCode = code,
                backupToast = if (code == null) "6+ char secret required" else "Ready"
            )
        }
    }

    fun importDeviceCode(code: String, secret: String) {
        scope.launch {
            _state.update { it.copy(isBackupBusy = true, backupToast = null) }
            val ok = chatRepo.importLinkedDeviceCode(code, secret)
            _state.update {
                it.copy(
                    isBackupBusy = false,
                    backupToast = if (ok) "Linked" else "Error has occurred, try again"
                )
            }
        }
    }

    fun openMessageMenu(msg: ChatMessageItem) {
        _state.update {
            it.copy(
                selectedMessageForMenu = msg,
                showExtendedEmojiPicker = false,
                showDeleteScopeSubmenu = false
            )
        }
    }

    fun dismissMessageMenu() {
        _state.update {
            it.copy(
                selectedMessageForMenu = null,
                showExtendedEmojiPicker = false,
                showDeleteScopeSubmenu = false
            )
        }
    }

    fun toggleExtendedEmojiPicker() {
        _state.update { it.copy(showExtendedEmojiPicker = !it.showExtendedEmojiPicker) }
    }

    fun reactToMessage(messageId: String, emoji: String) {
        val conv = _state.value.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        dismissMessageMenu()
        scope.launch {
            chatRepo.reactToMessage(conv.conversationId, conv.peerUserId, messageId, emoji)
        }
    }

    fun startReply(msg: ChatMessageItem) {
        dismissMessageMenu()
        _state.update {
            it.copy(
                replyTarget = msg,
                editingMessage = null
            )
        }
    }

    fun clearReply() {
        _state.update { it.copy(replyTarget = null) }
    }

    fun startEdit(msg: ChatMessageItem) {
        val myId = currentUserIdProvider()
        if (msg.senderId != myId || msg.envelopeType != "TEXT") return
        dismissMessageMenu()
        _state.update {
            it.copy(
                editingMessage = msg,
                replyTarget = null,
                composerText = msg.plaintext,
                showStickerDrawer = false
            )
        }
    }

    fun cancelEdit() {
        _state.update {
            it.copy(
                editingMessage = null,
                composerText = ""
            )
        }
    }

    fun requestPin(messageId: String) {
        val conv = _state.value.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        dismissMessageMenu()
        scope.launch {
            when (chatRepo.pinMessage(conv.conversationId, conv.peerUserId, messageId, replaceOldest = false)) {
                TelefamApiClient.PinMessageCallResult.MaxPinsReached -> {
                    _state.update { it.copy(pendingPinReplaceMessageId = messageId) }
                }
                else -> Unit
            }
        }
    }

    fun confirmReplaceOldestPin() {
        val conv = _state.value.activeConversation ?: return
        val msgId = _state.value.pendingPinReplaceMessageId ?: return
        _state.update { it.copy(pendingPinReplaceMessageId = null) }
        scope.launch {
            chatRepo.pinMessage(conv.conversationId, conv.peerUserId, msgId, replaceOldest = true)
        }
    }

    fun dismissPinReplacePrompt() {
        _state.update { it.copy(pendingPinReplaceMessageId = null) }
    }

    fun unpinMessage(messageId: String) {
        val conv = _state.value.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        dismissMessageMenu()
        scope.launch {
            chatRepo.unpinMessage(conv.conversationId, conv.peerUserId, messageId)
        }
    }

    fun cyclePinnedBanner() {
        val pins = _state.value.pinnedMessages
        if (pins.isEmpty()) return
        val next = (_state.value.activePinIndex + 1) % pins.size
        _state.update { it.copy(activePinIndex = next) }
        jumpToMessage(pins[next].messageId)
    }

    fun jumpToMessage(messageId: String) {
        highlightJob?.cancel()
        _state.update { it.copy(highlightedMessageId = messageId) }
        highlightJob = scope.launch {
            delay(1_800L)
            _state.update { st ->
                if (st.highlightedMessageId == messageId) st.copy(highlightedMessageId = null) else st
            }
        }
    }

    fun openDeleteScopeMenu() {
        _state.update { it.copy(showDeleteScopeSubmenu = !it.showDeleteScopeSubmenu) }
    }

    fun deleteForMe(messageId: String) {
        val conv = _state.value.activeConversation ?: return
        dismissMessageMenu()
        scope.launch {
            chatRepo.deleteMessageForMe(conv.conversationId, conv.peerUserId, messageId)
        }
    }

    fun unsendForEveryone(messageId: String) {
        val conv = _state.value.activeConversation ?: return
        dismissMessageMenu()
        scope.launch {
            chatRepo.unsendMessageForEveryone(conv.conversationId, conv.peerUserId, messageId)
        }
    }

    fun translateMessage(msg: ChatMessageItem) {
        if (msg.envelopeType != "TEXT" || msg.plaintext.isBlank()) return
        dismissMessageMenu()
        _state.update { st ->
            st.copy(
                translationsByMessageId = st.translationsByMessageId + (
                    msg.id to MessageTranslationUiState(isLoading = true)
                    )
            )
        }
        scope.launch {
            val outcome = translator.translateToDeviceLocale(msg.plaintext)
            _state.update { st ->
                var notice: String? = st.chatActionNotice
                val uiState = when (outcome) {
                    is OnDeviceTranslationResult.Translated -> MessageTranslationUiState(
                        isLoading = false,
                        translatedText = outcome.translatedText,
                        sourceLangTag = outcome.sourceLanguageTag,
                        targetLangTag = outcome.targetLanguageTag,
                        showOriginal = false
                    )
                    is OnDeviceTranslationResult.AlreadyTargetLanguage -> {
                        notice = "TRANSLATE_SAME"
                        MessageTranslationUiState(isLoading = false, statusNotice = "SAME_LANGUAGE")
                    }
                    OnDeviceTranslationResult.ModelUnavailableOffline -> {
                        notice = "TRANSLATE_OFFLINE"
                        MessageTranslationUiState(isLoading = false, statusNotice = "OFFLINE_MODEL")
                    }
                    is OnDeviceTranslationResult.UnsupportedLanguage -> {
                        notice = "TRANSLATE_UNSUPPORTED"
                        MessageTranslationUiState(isLoading = false, statusNotice = "UNSUPPORTED")
                    }
                    OnDeviceTranslationResult.Failed -> {
                        notice = "ERROR"
                        MessageTranslationUiState(isLoading = false, statusNotice = "FAILED")
                    }
                }
                st.copy(
                    translationsByMessageId = st.translationsByMessageId + (msg.id to uiState),
                    chatActionNotice = notice
                )
            }
        }
    }

    fun toggleShowOriginalTranslation(messageId: String) {
        _state.update { st ->
            val current = st.translationsByMessageId[messageId] ?: return@update st
            st.copy(
                translationsByMessageId = st.translationsByMessageId + (
                    messageId to current.copy(showOriginal = !current.showOriginal)
                    )
            )
        }
    }

    fun openForwardSheet(msg: ChatMessageItem) {
        if (msg.viewOnce) return
        dismissMessageMenu()
        _state.update { it.copy(forwardSourceMessage = msg) }
    }

    fun dismissForwardSheet() {
        _state.update { it.copy(forwardSourceMessage = null) }
    }

    fun forwardToConversation(target: ChatConversationItem, myDisplayName: String) {
        val source = _state.value.forwardSourceMessage ?: return
        val conv = _state.value.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        val authorName = if (source.senderId == currentUserIdProvider()) myDisplayName else conv.visibleName
        _state.update { it.copy(forwardSourceMessage = null) }
        scope.launch {
            val res = chatRepo.forwardMessageToChat(
                targetConversationId = target.conversationId,
                targetPeerUserId = target.peerUserId,
                sourceMessage = source,
                originalAuthorName = authorName
            )
            _state.update {
                it.copy(
                    chatActionNotice = when (res) {
                        is TelefamOutcome.Success -> "FORWARDED"
                        TelefamOutcome.NoInternet -> "QUEUED"
                        else -> "ERROR"
                    }
                )
            }
        }
    }

    fun forwardToContact(targetUserId: String, myDisplayName: String) {
        val source = _state.value.forwardSourceMessage ?: return
        val conv = _state.value.activeConversation ?: return
        if (isSensitiveBlockedProvider()) return
        val authorName = if (source.senderId == currentUserIdProvider()) myDisplayName else conv.visibleName
        _state.update { it.copy(forwardSourceMessage = null) }
        scope.launch {
            val res = chatRepo.forwardMessageToUser(
                targetUserId = targetUserId,
                sourceMessage = source,
                originalAuthorName = authorName
            )
            _state.update {
                it.copy(
                    chatActionNotice = when (res) {
                        is TelefamOutcome.Success -> "FORWARDED"
                        TelefamOutcome.NoInternet -> "NO_INTERNET"
                        else -> "ERROR"
                    }
                )
            }
        }
    }

    fun consumeChatActionNotice() {
        _state.update { it.copy(chatActionNotice = null) }
    }

    fun dismissChatsError() {
        _state.update { it.copy(chatsBannerError = TelefamBannerError.NONE) }
    }
}
