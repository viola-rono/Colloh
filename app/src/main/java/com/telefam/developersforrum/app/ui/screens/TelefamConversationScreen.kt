package com.telefam.developersforrum.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.ChatConversationItem
import com.telefam.developersforrum.app.data.ChatMessageItem
import com.telefam.developersforrum.app.data.local.ChatMessageSyncState
import com.telefam.developersforrum.app.ui.components.TelefamChatDoodleBackground
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ChatUiState
import com.telefam.developersforrum.app.ui.viewmodel.MessageTranslationUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamChatController
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
fun TelefamConversationScreen(
    chatState: ChatUiState,
    currentUserId: String,
    viewModel: TelefamViewModel,
    controller: TelefamChatController,
    modifier: Modifier = Modifier
) {
    val conv = chatState.activeConversation ?: return
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gifLoader = rememberTelefamGifImageLoader()
    val purple = TelefamTheme.extendedColors.chatPurple
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var showOverflowMenu by remember { mutableStateOf(false) }

    // Screenshot / Screen-Record prevention via FLAG_SECURE
    DisposableEffect(context) {
        val activity = context.findHostActivity()
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    BackHandler {
        when {
            chatState.selectedMessageForMenu != null -> controller.dismissMessageMenu()
            chatState.forwardSourceMessage != null -> controller.dismissForwardSheet()
            chatState.pendingPinReplaceMessageId != null -> controller.dismissPinReplacePrompt()
            chatState.showStickerDrawer -> controller.toggleStickerDrawer()
            chatState.showSharedMediaSheet -> controller.dismissSharedMediaSheet()
            chatState.showSafetyNumberSheet -> controller.dismissSafetyNumberSheet()
            chatState.showDisappearingDialog -> controller.dismissDisappearingDialog()
            chatState.showE2eeBackupSheet -> controller.dismissE2eeBackupSheet()
            chatState.editingMessage != null -> controller.cancelEdit()
            chatState.replyTarget != null -> controller.clearReply()
            else -> controller.closeConversation()
        }
    }

    // Voice recording state
    var isRecording by remember { mutableStateOf(false) }
    var recordCancelled by remember { mutableStateOf(false) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var recordElapsedMs by remember { mutableIntStateOf(0) }
    var recordDragX by remember { mutableFloatStateOf(0f) }
    val rawAmplitudes = remember { mutableStateListOf<Int>() }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeRecordFile by remember { mutableStateOf<File?>(null) }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingPermissionToast by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicPermission = granted
        if (!granted) pendingPermissionToast = true
    }

    LaunchedEffect(pendingPermissionToast) {
        if (pendingPermissionToast) {
            snackbarHostState.showSnackbar(context.getString(R.string.chats_mic_permission))
            pendingPermissionToast = false
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isRecording) {
                recordElapsedMs = (System.currentTimeMillis() - recordStartMs).toInt()
                val amp = runCatching { activeRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                rawAmplitudes.add(amp)
                delay(60L)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                activeRecorder?.stop()
                activeRecorder?.release()
            }
            activeRecorder = null
        }
    }

    fun startVoiceCapture() {
        if (!hasMicPermission) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val tmpFile = File.createTempFile("tf_rec_", ".m4a", context.cacheDir)
        runCatching {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(64000)
                setOutputFile(tmpFile.absolutePath)
                prepare()
                start()
            }
            rawAmplitudes.clear()
            recordDragX = 0f
            recordCancelled = false
            recordStartMs = System.currentTimeMillis()
            recordElapsedMs = 0
            activeRecordFile = tmpFile
            activeRecorder = rec
            isRecording = true
        }.onFailure {
            runCatching { tmpFile.delete() }
            isRecording = false
        }
    }

    fun finishVoiceCapture(cancelled: Boolean) {
        if (!isRecording) return
        isRecording = false
        val elapsed = (System.currentTimeMillis() - recordStartMs).toInt().coerceAtLeast(300)
        val file = activeRecordFile
        runCatching {
            activeRecorder?.stop()
            activeRecorder?.release()
        }
        activeRecorder = null
        activeRecordFile = null
        if (cancelled || file == null || !file.exists() || elapsed < 350 || file.length() <= 0L) {
            runCatching { file?.delete() }
            return
        }
        val intSamples = rawAmplitudes.map { amp ->
            ((amp.coerceIn(0, Short.MAX_VALUE.toInt()) * 100) / Short.MAX_VALUE.toInt()).coerceIn(12, 100)
        }.toIntArray()
        val quantized = NativeCoreEngine.quantizeWaveform(intSamples, 24)
        controller.attachRecordedVoiceDraft(file, elapsed, quantized)
    }

    // Auto-scroll on new messages & reverse pagination on scroll to top
    LaunchedEffect(chatState.messages.size) {
        if (chatState.messages.isNotEmpty() && listState.firstVisibleItemIndex >= chatState.messages.size - 4) {
            listState.animateScrollToItem(chatState.messages.lastIndex)
        }
    }
    val shouldLoadOlder by remember(chatState.messagesHasMore, chatState.isMessagesLoadingMore, chatState.messages.size) {
        derivedStateOf {
            chatState.messagesHasMore &&
                !chatState.isMessagesLoadingMore &&
                chatState.messages.isNotEmpty() &&
                listState.firstVisibleItemIndex <= 2
        }
    }
    LaunchedEffect(shouldLoadOlder) {
        if (shouldLoadOlder) controller.loadOlderMessages()
    }
    LaunchedEffect(chatState.highlightedMessageId) {
        val targetId = chatState.highlightedMessageId ?: return@LaunchedEffect
        val idx = chatState.messages.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            listState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(chatState.chatActionNotice) {
        val notice = chatState.chatActionNotice ?: return@LaunchedEffect
        val msgRes = when (notice) {
            "FORWARDED" -> R.string.chats_forwarded
            "QUEUED", "NO_INTERNET" -> R.string.error_no_internet
            "TRANSLATE_SAME" -> R.string.chats_translate_same_language
            "TRANSLATE_OFFLINE" -> R.string.chats_translate_unavailable_offline
            "TRANSLATE_UNSUPPORTED" -> R.string.chats_translate_unsupported
            else -> R.string.error_generic
        }
        controller.consumeChatActionNotice()
        snackbarHostState.showSnackbar(context.getString(msgRes))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("conversation_screen_${conv.conversationId}")
    ) {
        // Doodle background adapting to Light & Dark themes
        TelefamChatDoodleBackground(modifier = Modifier.fillMaxSize())

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FloatingConversationHeader(
                        conv = conv,
                        peerIsTyping = chatState.peerIsTyping,
                        showOverflowMenu = showOverflowMenu,
                        onToggleMenu = { showOverflowMenu = it },
                        onBack = controller::closeConversation,
                        onCall = { viewModel.openComingSoon(context.getString(R.string.chats_call)) },
                        onSharedMedia = {
                            showOverflowMenu = false
                            controller.openSharedMediaSheet()
                        },
                        onToggleMute = {
                            showOverflowMenu = false
                            controller.toggleMuteActiveChat()
                        },
                        onDisappearing = {
                            showOverflowMenu = false
                            controller.openDisappearingDialog()
                        },
                        onVerifyE2ee = {
                            showOverflowMenu = false
                            controller.openSafetyNumberSheet()
                        },
                        onKeyBackup = {
                            showOverflowMenu = false
                            controller.openE2eeBackupSheet()
                        },
                        onToggleBlock = {
                            showOverflowMenu = false
                            controller.toggleBlockActivePeer()
                        },
                        onReport = {
                            showOverflowMenu = false
                            val peerId = conv.peerUserId
                            controller.closeConversation()
                            viewModel.openUserProfile(peerId)
                            viewModel.openReportModal()
                        }
                    )
                    if (chatState.pinnedMessages.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        PinnedMessagesBanner(
                            pins = chatState.pinnedMessages,
                            activeIndex = chatState.activePinIndex,
                            onCycleAndJump = controller::cyclePinnedBanner,
                            onUnpin = controller::unpinMessage
                        )
                    }
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                ) {
                    AnimatedVisibility(visible = chatState.showStickerDrawer) {
                        TelefamStickerDrawer(
                            state = chatState,
                            gifLoader = gifLoader,
                            onSelectTab = controller::selectStickerTab,
                            onSearchChange = controller::updateStickerSearch,
                            onPickSticker = controller::sendGreetingOrSticker
                        )
                    }

                    if (conv.isBlockedByViewer || conv.hasBlockedViewer) {
                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("chat_blocked_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Lucide.Ban, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.chats_blocked_banner),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    modifier = Modifier.weight(1f)
                                )
                                if (conv.isBlockedByViewer) {
                                    TextButton(onClick = controller::toggleBlockActivePeer) {
                                        Text(stringResource(R.string.chats_unblock), color = purple, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        ComposerReplyOrEditBar(
                            replyTarget = chatState.replyTarget,
                            editingMessage = chatState.editingMessage,
                            peerName = conv.visibleName,
                            currentUserId = currentUserId,
                            onDismiss = {
                                if (chatState.editingMessage != null) controller.cancelEdit()
                                else controller.clearReply()
                            }
                        )
                        if (chatState.voiceDraft != null) {
                            VoiceDraftComposerCapsule(
                                durationMs = chatState.voiceDraft.durationMs,
                                waveform = chatState.voiceDraft.waveform,
                                viewOnce = chatState.voiceDraft.viewOnce,
                                isPlaying = chatState.playingMessageId == "__DRAFT__" && chatState.isPlayingAudio,
                                onTogglePlay = controller::toggleDraftPlayback,
                                onToggleViewOnce = controller::toggleVoiceDraftViewOnce,
                                onDiscard = controller::discardVoiceDraft,
                                onSend = controller::sendVoiceDraft
                            )
                        } else if (isRecording) {
                            RecordingActiveCapsule(
                                elapsedMs = recordElapsedMs,
                                cancelled = recordCancelled
                            )
                        } else {
                            StandardCapsuleComposer(
                                text = chatState.composerText,
                                showStickerDrawer = chatState.showStickerDrawer,
                                onTextChange = controller::updateComposerText,
                                onToggleGifDrawer = controller::toggleStickerDrawer,
                                onGiftClick = { viewModel.openComingSoon(context.getString(R.string.chats_gift)) },
                                onAttachClick = { viewModel.openComingSoon(context.getString(R.string.chats_attachment)) },
                                onSendText = controller::sendComposerText,
                                onStartVoiceRecord = { startVoiceCapture() },
                                onVoiceDragX = { dx ->
                                    recordDragX += dx
                                    recordCancelled = recordDragX < -120f
                                },
                                onFinishVoiceRecord = { finishVoiceCapture(recordCancelled) },
                                onTapMicHint = {
                                    if (!hasMicPermission) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when {
                    chatState.isMessagesLoading && chatState.messages.isEmpty() -> {
                        MessagesSkeletonColumn()
                    }
                    chatState.messages.isEmpty() -> {
                        EmptyGreetingStickerCard(
                            greetingItem = chatState.greetingSticker,
                            gifLoader = gifLoader,
                            onTapGreeting = {
                                val greeting = chatState.greetingSticker
                                if (greeting != null) {
                                    controller.sendGreetingOrSticker(greeting)
                                } else {
                                    controller.toggleStickerDrawer()
                                }
                            },
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    else -> {
                        val messageLookup = remember(chatState.messages) {
                            chatState.messages.associateBy { it.id }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("conversation_messages_list"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (chatState.isMessagesLoadingMore) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = purple, strokeWidth = 2.dp)
                                    }
                                }
                            }
                            items(
                                items = chatState.messages,
                                key = { it.id }
                            ) { msg ->
                                val isMine = msg.senderId == currentUserId
                                val isVaporizing = msg.id in chatState.vaporizingMessageIds
                                val isHighlighted = msg.id == chatState.highlightedMessageId
                                val replyOriginal = msg.replyToMessageId?.let { messageLookup[it] }
                                val translationUi = chatState.translationsByMessageId[msg.id]

                                VaporizeMessageWrapper(
                                    messageId = msg.id,
                                    isVaporizing = isVaporizing,
                                    isMine = isMine
                                ) {
                                    MessageBubbleRow(
                                        msg = msg,
                                        isMine = isMine,
                                        currentUserId = currentUserId,
                                        peerName = conv.visibleName,
                                        isPlaying = chatState.playingMessageId == msg.id && chatState.isPlayingAudio,
                                        isHighlighted = isHighlighted,
                                        replyOriginal = replyOriginal,
                                        translationState = translationUi,
                                        gifLoader = gifLoader,
                                        onLongPress = { controller.openMessageMenu(msg) },
                                        onClickReplyRef = controller::jumpToMessage,
                                        onClickReaction = { emoji -> controller.reactToMessage(msg.id, emoji) },
                                        onToggleOriginalTranslation = { controller.toggleShowOriginalTranslation(msg.id) },
                                        onPlayVoice = {
                                            controller.toggleVoiceMessagePlayback(msg) { err ->
                                                val errText = when (err) {
                                                    TelefamBannerError.NO_INTERNET -> context.getString(R.string.error_no_internet)
                                                    TelefamBannerError.RATE_LIMITED -> context.getString(R.string.error_rate_limited)
                                                    else -> context.getString(R.string.error_generic)
                                                }
                                                coroutineScope.launch { snackbarHostState.showSnackbar(errText) }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    chatState.selectedMessageForMenu?.let { selected ->
        TelefamMessageActionOverlay(
            message = selected,
            isMine = selected.senderId == currentUserId,
            currentUserId = currentUserId,
            showExtendedEmojis = chatState.showExtendedEmojiPicker,
            showDeleteSubmenu = chatState.showDeleteScopeSubmenu,
            translationState = chatState.translationsByMessageId[selected.id],
            onDismiss = controller::dismissMessageMenu,
            onReact = { emoji -> controller.reactToMessage(selected.id, emoji) },
            onToggleExtendedEmojis = controller::toggleExtendedEmojiPicker,
            onReply = { controller.startReply(selected) },
            onCopy = {
                clipboardManager.setText(AnnotatedString(selected.plaintext))
                controller.dismissMessageMenu()
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.chats_copied))
                }
            },
            onForward = {
                if (uiState.cachedContacts.isEmpty()) {
                    viewModel.loadContacts(force = false, isPullToRefresh = false)
                }
                controller.openForwardSheet(selected)
            },
            onTogglePin = {
                if (selected.isPinned) controller.unpinMessage(selected.id)
                else controller.requestPin(selected.id)
            },
            onEdit = { controller.startEdit(selected) },
            onTranslate = { controller.translateMessage(selected) },
            onToggleOriginalTranslation = {
                controller.dismissMessageMenu()
                controller.toggleShowOriginalTranslation(selected.id)
            },
            onOpenDeleteSubmenu = controller::openDeleteScopeMenu,
            onDeleteForMe = { controller.deleteForMe(selected.id) },
            onUnsendForEveryone = { controller.unsendForEveryone(selected.id) }
        )
    }
    if (chatState.pendingPinReplaceMessageId != null) {
        TelefamReplacePinDialog(
            onConfirmReplace = controller::confirmReplaceOldestPin,
            onDismiss = controller::dismissPinReplacePrompt
        )
    }
    if (chatState.forwardSourceMessage != null) {
        val myName = uiState.session?.displayName ?: "Telefam"
        TelefamForwardMessageSheet(
            conversations = chatState.conversations,
            contacts = uiState.cachedContacts,
            onSelectConversation = { target -> controller.forwardToConversation(target, myName) },
            onSelectContact = { contact -> controller.forwardToContact(contact.id, myName) },
            onDismiss = controller::dismissForwardSheet
        )
    }
    if (chatState.showSafetyNumberSheet) {
        TelefamSafetyNumberDialog(
            peerName = conv.visibleName,
            blocks = chatState.safetyNumberBlocks,
            onDismiss = controller::dismissSafetyNumberSheet
        )
    }
    if (chatState.showDisappearingDialog) {
        TelefamDisappearingDialog(
            currentTtlSec = conv.disappearingTtlSec,
            onSelectTtl = controller::setDisappearingTtl,
            onDismiss = controller::dismissDisappearingDialog
        )
    }
    if (chatState.showSharedMediaSheet) {
        TelefamSharedMediaSheet(
            state = chatState,
            gifLoader = gifLoader,
            onDismiss = controller::dismissSharedMediaSheet
        )
    }
    if (chatState.showE2eeBackupSheet) {
        TelefamE2eeBackupSheet(
            state = chatState,
            controller = controller,
            onDismiss = controller::dismissE2eeBackupSheet
        )
    }
}

@Composable
private fun FloatingConversationHeader(
    conv: ChatConversationItem,
    peerIsTyping: Boolean,
    showOverflowMenu: Boolean,
    onToggleMenu: (Boolean) -> Unit,
    onBack: () -> Unit,
    onCall: () -> Unit,
    onSharedMedia: () -> Unit,
    onToggleMute: () -> Unit,
    onDisappearing: () -> Unit,
    onVerifyE2ee: () -> Unit,
    onKeyBackup: () -> Unit,
    onToggleBlock: () -> Unit,
    onReport: () -> Unit
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple
    val pillBg = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
    val initial = conv.visibleName.trim().firstOrNull()?.uppercase() ?: "T"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = pillBg,
            border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder),
            modifier = Modifier
                .size(44.dp)
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(onClick = onBack)
                .testTag("conv_back_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Lucide.ChevronLeft, contentDescription = stringResource(R.string.contacts_back), modifier = Modifier.size(22.dp))
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = pillBg,
            border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(36.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(TelefamTheme.extendedColors.chatPurpleTint),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!conv.peerAvatarUrl.isNullOrBlank()) {
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context).data(conv.peerAvatarUrl).crossfade(true).build(),
                                contentDescription = conv.visibleName,
                                contentScale = ContentScale.Crop,
                                loading = { Text(initial, color = purple, fontWeight = FontWeight.Bold) },
                                error = { Text(initial, color = purple, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(initial, color = purple, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (conv.peerIsOnline) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(TelefamTheme.extendedColors.onlineGreen)
                                .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = conv.visibleName.uppercase(),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val statusText = when {
                            peerIsTyping -> stringResource(R.string.chats_typing)
                            conv.peerIsOnline -> stringResource(R.string.chats_online)
                            conv.peerLastSeenEpochMs > 0L -> stringResource(R.string.chats_last_seen_recently)
                            else -> stringResource(R.string.chats_last_seen_long_ago)
                        }
                        val statusColor = when {
                            peerIsTyping -> purple
                            conv.peerIsOnline -> TelefamTheme.extendedColors.onlineGreen
                            else -> TelefamTheme.extendedColors.mutedText
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Lucide.Lock, contentDescription = null, tint = purple, modifier = Modifier.size(10.dp))
                    }
                }
            }
        }

        Box {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = pillBg,
                border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onCall, modifier = Modifier.size(40.dp).testTag("conv_call_button")) {
                        Icon(Lucide.Phone, contentDescription = stringResource(R.string.chats_call), modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = { onToggleMenu(true) }, modifier = Modifier.size(40.dp).testTag("conv_menu_button")) {
                        Icon(Lucide.EllipsisVertical, contentDescription = null, tint = purple, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Purple themed 3-dots menu
            DropdownMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { onToggleMenu(false) },
                containerColor = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, purple.copy(alpha = 0.35f))
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chats_menu_shared)) },
                    leadingIcon = { Icon(Lucide.FolderOpen, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp)) },
                    onClick = onSharedMedia
                )
                DropdownMenuItem(
                    text = {
                        Text(stringResource(if (conv.isMuted) R.string.chats_menu_unmute else R.string.chats_menu_mute))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (conv.isMuted) Lucide.Bell else Lucide.BellOff,
                            contentDescription = null,
                            tint = purple,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = onToggleMute
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chats_menu_disappearing)) },
                    leadingIcon = { Icon(Lucide.Timer, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp)) },
                    onClick = onDisappearing
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chats_menu_verify_e2ee)) },
                    leadingIcon = { Icon(Lucide.ShieldCheck, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp)) },
                    onClick = onVerifyE2ee
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chats_menu_backup)) },
                    leadingIcon = { Icon(Lucide.KeyRound, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp)) },
                    onClick = onKeyBackup
                )
                HorizontalDivider(color = TelefamTheme.extendedColors.cardBorder)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(if (conv.isBlockedByViewer) R.string.profile_menu_unblock else R.string.profile_menu_block),
                            color = TelefamTheme.extendedColors.brandCrimson
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (conv.isBlockedByViewer) Lucide.ShieldCheck else Lucide.Ban,
                            contentDescription = null,
                            tint = TelefamTheme.extendedColors.brandCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = onToggleBlock
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profile_menu_report)) },
                    leadingIcon = { Icon(Lucide.Flag, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp)) },
                    onClick = onReport
                )
            }
        }
    }
}

@Composable
private fun EmptyGreetingStickerCard(
    greetingItem: com.telefam.developersforrum.app.data.StickerCatalogUiItem?,
    gifLoader: ImageLoader,
    onTapGreeting: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .padding(horizontal = 36.dp)
            .widthIn(max = 260.dp)
            .testTag("chat_empty_greeting_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.chats_no_messages_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.chats_no_messages_action),
                style = MaterialTheme.typography.bodySmall,
                color = TelefamTheme.extendedColors.mutedText,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))

            val modelData: Any? = remember(greetingItem?.localFilePath, greetingItem?.remoteUrl) {
                val f = greetingItem?.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                f ?: greetingItem?.remoteUrl
            }
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onTapGreeting)
                    .testTag("chat_greeting_sticker_button"),
                contentAlignment = Alignment.Center
            ) {
                if (modelData != null) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context).data(modelData).build(),
                        imageLoader = gifLoader,
                        contentDescription = greetingItem?.title ?: "Greeting",
                        contentScale = ContentScale.Fit,
                        loading = {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp), color = purple, strokeWidth = 2.dp)
                        },
                        error = {
                            Icon(Lucide.Smile, contentDescription = "Greeting", tint = purple, modifier = Modifier.size(56.dp))
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(
                        shape = CircleShape,
                        color = TelefamTheme.extendedColors.chatPurpleTint,
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Lucide.Smile, contentDescription = "Greeting", tint = purple, modifier = Modifier.size(40.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun MessageBubbleRow(
    msg: ChatMessageItem,
    isMine: Boolean,
    currentUserId: String,
    peerName: String,
    isPlaying: Boolean,
    isHighlighted: Boolean,
    replyOriginal: ChatMessageItem?,
    translationState: MessageTranslationUiState?,
    gifLoader: ImageLoader,
    onLongPress: () -> Unit,
    onClickReplyRef: (String) -> Unit,
    onClickReaction: (String) -> Unit,
    onToggleOriginalTranslation: () -> Unit,
    onPlayVoice: () -> Unit
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple
    val isMediaSticker = msg.envelopeType == "STICKER" || msg.envelopeType == "GIF" || msg.envelopeType == "CLIP"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
        ) {
            if (isMediaSticker) {
                val modelData: Any? = remember(msg.localMediaPath, msg.mediaUrl) {
                    val f = msg.localMediaPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                    f ?: msg.mediaUrl
                }
                Column(
                    horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .then(if (isHighlighted) Modifier.border(1.5.dp, purple, RoundedCornerShape(14.dp)) else Modifier)
                        .combinedClickable(onClick = {}, onLongClick = onLongPress)
                        .testTag("msg_bubble_${msg.id}")
                ) {
                    if (msg.forwardedFromName != null) {
                        ForwardedLabelChip(
                            forwardedFromName = msg.forwardedFromName,
                            textColor = purple,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                    if (modelData != null) {
                        SubcomposeAsyncImage(
                            model = ImageRequest.Builder(context).data(modelData).build(),
                            imageLoader = gifLoader,
                            contentDescription = msg.stickerTitle ?: msg.envelopeType,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(144.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (msg.isPinned) {
                                Icon(Lucide.Pin, contentDescription = null, tint = purple, modifier = Modifier.size(10.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                            }
                            Text(
                                text = formatChatTimestamp(msg.createdAtEpochMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = TelefamTheme.extendedColors.mutedText
                            )
                            if (isMine) {
                                Spacer(modifier = Modifier.width(3.dp))
                                SyncTickIcon(msg.syncState, tint = purple)
                            }
                        }
                    }
                }
            } else {
                val bubbleShape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (isMine) 18.dp else 5.dp,
                    bottomEnd = if (isMine) 5.dp else 18.dp
                )
                val bubbleColor = if (isMine) purple else TelefamTheme.extendedColors.chatBubbleReceived
                val textColor = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface
                val metaColor = if (isMine) Color.White.copy(alpha = 0.78f) else TelefamTheme.extendedColors.mutedText

                Surface(
                    shape = bubbleShape,
                    color = bubbleColor,
                    border = if (isHighlighted) BorderStroke(1.8.dp, if (isMine) Color.White else purple) else null,
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .widthIn(min = 84.dp, max = 296.dp)
                        .clip(bubbleShape)
                        .combinedClickable(
                            onClick = {
                                if (msg.envelopeType == "VOICE" && !msg.viewOnceConsumed && !(msg.viewOnce && isMine)) {
                                    onPlayVoice()
                                }
                            },
                            onLongClick = onLongPress
                        )
                        .testTag("msg_bubble_${msg.id}")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        if (msg.forwardedFromName != null) {
                            ForwardedLabelChip(
                                forwardedFromName = msg.forwardedFromName,
                                textColor = if (isMine) Color.White.copy(alpha = 0.85f) else purple,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                        if (msg.replyToMessageId != null) {
                            val replyAuthor = when {
                                replyOriginal == null -> peerName
                                replyOriginal.senderId == currentUserId -> stringResource(R.string.chats_reply_prefix)
                                else -> peerName
                            }
                            val replySnippet = when {
                                replyOriginal == null -> msg.replyToMessageId.take(8)
                                replyOriginal.envelopeType == "VOICE" -> stringResource(R.string.chats_voice_sender_locked)
                                replyOriginal.envelopeType != "TEXT" -> replyOriginal.stickerTitle ?: replyOriginal.envelopeType
                                else -> replyOriginal.plaintext
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isMine) Color.White.copy(alpha = 0.16f) else purple.copy(alpha = 0.10f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = replyOriginal != null) {
                                        replyOriginal?.let { onClickReplyRef(it.id) }
                                    }
                                    .testTag("msg_reply_quote_${msg.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.5.dp)
                                            .height(24.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (isMine) Color.White else purple)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = replyAuthor,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (isMine) Color.White else purple,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = replySnippet,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textColor.copy(alpha = 0.85f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (msg.envelopeType == "VOICE") {
                            VoiceMessageBubbleContent(
                                msg = msg,
                                isMine = isMine,
                                isPlaying = isPlaying,
                                fgColor = textColor,
                                accent = if (isMine) Color.White else purple,
                                onPlay = onPlayVoice,
                                onLongPress = onLongPress
                            )
                        } else {
                            val translatedBody = translationState?.translatedText
                            val showingTranslation = translatedBody != null && !translationState.showOriginal
                            val visibleBody = if (showingTranslation) translatedBody else msg.plaintext
                            Text(
                                text = visibleBody,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                                color = textColor
                            )
                            if (translationState?.isLoading == true) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        color = metaColor,
                                        strokeWidth = 1.5.dp
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = stringResource(R.string.chats_action_translate),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = metaColor
                                    )
                                }
                            } else if (translationState?.translatedText != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(onClick = onToggleOriginalTranslation)
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                        .testTag("msg_translation_toggle_${msg.id}")
                                ) {
                                    Icon(Lucide.Languages, contentDescription = null, tint = metaColor, modifier = Modifier.size(12.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(
                                            if (translationState.showOriginal) R.string.chats_action_translate
                                            else R.string.chats_translated_badge
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                        color = metaColor
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(
                            modifier = Modifier.align(Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (msg.isPinned) {
                                Icon(Lucide.Pin, contentDescription = null, tint = metaColor, modifier = Modifier.size(10.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            if (msg.editedAtEpochMs != null) {
                                Text(
                                    text = stringResource(R.string.chats_edited),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = metaColor
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = formatChatTimestamp(msg.createdAtEpochMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = metaColor
                            )
                            if (isMine) {
                                Spacer(modifier = Modifier.width(4.dp))
                                SyncTickIcon(msg.syncState, tint = metaColor)
                            }
                        }
                    }
                }
            }

            if (msg.reactions.isNotEmpty()) {
                val grouped = remember(msg.reactions) {
                    msg.reactions.groupBy { it.emoji }
                }
                TelefamWrapFlowRow(
                    horizontalGap = 4.dp,
                    verticalGap = 4.dp,
                    modifier = Modifier.padding(top = 3.dp)
                ) {
                    grouped.forEach { (emoji, list) ->
                        val iReacted = list.any { it.userId == currentUserId }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (iReacted) purple.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            border = BorderStroke(
                                0.8.dp,
                                if (iReacted) purple else TelefamTheme.extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onClickReaction(emoji) }
                                .testTag("msg_reaction_chip_${msg.id}_$emoji")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(text = emoji, fontSize = 13.sp)
                                if (list.size > 1) {
                                    Text(
                                        text = "${list.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
                                        color = if (iReacted) purple else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ForwardedLabelChip(
    forwardedFromName: String,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Lucide.Forward, contentDescription = null, tint = textColor, modifier = Modifier.size(11.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.chats_forwarded_from, forwardedFromName),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VoiceMessageBubbleContent(
    msg: ChatMessageItem,
    isMine: Boolean,
    isPlaying: Boolean,
    fgColor: Color,
    accent: Color,
    onPlay: () -> Unit,
    onLongPress: () -> Unit
) {
    val canPlay = !msg.viewOnceConsumed && !(msg.viewOnce && isMine)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .combinedClickable(enabled = true, onClick = { if (canPlay) onPlay() }, onLongClick = onLongPress)
            .padding(vertical = 2.dp)
            .testTag("voice_bubble_${msg.id}")
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            val icon = when {
                msg.viewOnceConsumed -> Lucide.CircleCheck
                msg.viewOnce && isMine -> Lucide.Lock
                isPlaying -> Lucide.Pause
                else -> Lucide.Play
            }
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp))
        }
        Spacer(modifier = Modifier.width(8.dp))

        if (msg.viewOnceConsumed) {
            Text(
                text = stringResource(R.string.chats_voice_opened),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = fgColor.copy(alpha = 0.8f)
            )
        } else if (msg.viewOnce && isMine) {
            Text(
                text = stringResource(R.string.chats_voice_sender_locked),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = fgColor
            )
        } else {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                WaveformBarsCanvas(
                    bars = msg.waveform.ifEmpty { List(18) { 28 } },
                    barColor = accent,
                    modifier = Modifier.width(126.dp).height(22.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatDurationMs(msg.durationMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = fgColor.copy(alpha = 0.8f)
                )
            }
        }

        if (msg.viewOnce) {
            Spacer(modifier = Modifier.width(8.dp))
            ViewOnceSmallBadge(tint = accent, consumed = msg.viewOnceConsumed)
        }
    }
}

@Composable
private fun ViewOnceSmallBadge(tint: Color, consumed: Boolean) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(CircleShape)
            .border(1.5.dp, tint.copy(alpha = if (consumed) 0.4f else 1f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "1",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = tint.copy(alpha = if (consumed) 0.4f else 1f)
        )
    }
}

@Composable
private fun WaveformBarsCanvas(
    bars: List<Int>,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = bars.size.coerceAtLeast(1)
        val step = size.width / count
        val barW = (step * 0.56f).coerceAtLeast(2f)
        bars.forEachIndexed { i, raw ->
            val ratio = (raw.coerceIn(10, 100)) / 100f
            val h = size.height * ratio
            val x = i * step + (step - barW) / 2f
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun SyncTickIcon(syncState: String, tint: Color) {
    val icon = when (syncState) {
        ChatMessageSyncState.QUEUED -> Lucide.Clock
        ChatMessageSyncState.READ -> Lucide.CheckCheck
        ChatMessageSyncState.FAILED -> Lucide.TriangleAlert
        else -> Lucide.Check
    }
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
}

@Composable
private fun StandardCapsuleComposer(
    text: String,
    showStickerDrawer: Boolean,
    onTextChange: (String) -> Unit,
    onToggleGifDrawer: () -> Unit,
    onGiftClick: () -> Unit,
    onAttachClick: () -> Unit,
    onSendText: () -> Unit,
    onStartVoiceRecord: () -> Unit,
    onVoiceDragX: (Float) -> Unit,
    onFinishVoiceRecord: () -> Unit,
    onTapMicHint: () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    val isTyping = text.isNotEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 34.dp, height = 28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showStickerDrawer) purple else Color.Transparent)
                        .border(1.5.dp, if (showStickerDrawer) purple else TelefamTheme.extendedColors.mutedText, RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleGifDrawer)
                        .testTag("composer_gif_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "GIF",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (showStickerDrawer) Color.White else TelefamTheme.extendedColors.mutedText
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.chats_message_hint),
                            color = TelefamTheme.extendedColors.mutedText,
                            fontSize = 15.5.sp
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.5.sp
                        ),
                        cursorBrush = SolidColor(purple),
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("composer_message_input")
                    )
                }

                if (!isTyping) {
                    IconButton(onClick = onGiftClick, modifier = Modifier.size(34.dp).testTag("composer_gift_button")) {
                        Icon(
                            Lucide.Gift,
                            contentDescription = stringResource(R.string.chats_gift),
                            tint = TelefamTheme.extendedColors.mutedText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onAttachClick, modifier = Modifier.size(34.dp).testTag("composer_attach_button")) {
                        Icon(
                            Lucide.Paperclip,
                            contentDescription = stringResource(R.string.chats_attachment),
                            tint = TelefamTheme.extendedColors.mutedText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (isTyping) {
            Surface(
                shape = CircleShape,
                color = purple,
                modifier = Modifier
                    .size(46.dp)
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = onSendText)
                    .testTag("composer_send_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Lucide.Send, contentDescription = stringResource(R.string.chats_send), tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        } else {
            Surface(
                shape = CircleShape,
                color = purple,
                modifier = Modifier
                    .size(46.dp)
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = onTapMicHint)
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { onStartVoiceRecord() },
                            onDrag = { _, dragAmount -> onVoiceDragX(dragAmount.x) },
                            onDragEnd = { onFinishVoiceRecord() },
                            onDragCancel = { onFinishVoiceRecord() }
                        )
                    }
                    .testTag("composer_mic_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Lucide.Mic, contentDescription = stringResource(R.string.chats_voice_hold_record), tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun RecordingActiveCapsule(elapsedMs: Int, cancelled: Boolean) {
    val purple = TelefamTheme.extendedColors.chatPurple
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, if (cancelled) TelefamTheme.extendedColors.brandCrimson else purple),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(TelefamTheme.extendedColors.brandCrimson)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = formatDurationMs(elapsedMs),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(Lucide.ChevronLeft, contentDescription = null, tint = TelefamTheme.extendedColors.mutedText, modifier = Modifier.size(16.dp))
            Text(
                text = stringResource(R.string.chats_voice_slide_cancel),
                style = MaterialTheme.typography.labelLarge,
                color = if (cancelled) TelefamTheme.extendedColors.brandCrimson else TelefamTheme.extendedColors.mutedText
            )
        }
    }
}

@Composable
private fun VoiceDraftComposerCapsule(
    durationMs: Int,
    waveform: List<Int>,
    viewOnce: Boolean,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onToggleViewOnce: () -> Unit,
    onDiscard: () -> Unit,
    onSend: () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, purple.copy(alpha = 0.35f)),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDiscard, modifier = Modifier.size(34.dp).testTag("voice_draft_discard")) {
                    Icon(Lucide.Trash2, contentDescription = stringResource(R.string.chats_delete), tint = TelefamTheme.extendedColors.brandCrimson, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onTogglePlay, modifier = Modifier.size(34.dp).testTag("voice_draft_play")) {
                    Icon(if (isPlaying) Lucide.Pause else Lucide.Play, contentDescription = null, tint = purple, modifier = Modifier.size(18.dp))
                }
                WaveformBarsCanvas(
                    bars = waveform.ifEmpty { List(20) { 35 } },
                    barColor = purple,
                    modifier = Modifier.weight(1f).height(24.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = formatDurationMs(durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = TelefamTheme.extendedColors.mutedText
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (viewOnce) purple else Color.Transparent)
                        .border(1.5.dp, purple, CircleShape)
                        .clickable(onClick = onToggleViewOnce)
                        .testTag("voice_draft_view_once"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "1",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (viewOnce) Color.White else purple
                    )
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = purple,
            modifier = Modifier
                .size(46.dp)
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(onClick = onSend)
                .testTag("voice_draft_send")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Lucide.Send, contentDescription = stringResource(R.string.chats_send), tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun MessagesSkeletonColumn() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        listOf(false, true, false, true, true).forEach { mine ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
            ) {
                Box(
                    modifier = Modifier
                        .width(if (mine) 180.dp else 210.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                )
            }
        }
    }
}

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.US, "%d:%02d", min, sec)
}
