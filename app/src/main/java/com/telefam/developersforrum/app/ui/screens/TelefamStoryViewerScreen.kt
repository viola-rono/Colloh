package com.telefam.developersforrum.app.ui.screens

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.security.VaultSessionState
import com.telefam.developersforrum.app.ui.theme.TelefamPalette
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.theme.parseHexColorOr
import com.telefam.developersforrum.app.ui.theme.storyFontFamilyForKey
import com.telefam.developersforrum.app.ui.viewmodel.StoryUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamStoryController
import kotlinx.coroutines.delay
import java.io.File

@OptIn(UnstableApi::class)
@Composable
fun TelefamStoryViewerScreen(
    storyState: StoryUiState,
    session: VaultSessionState?,
    contacts: List<CachedContactEntity>,
    controller: TelefamStoryController,
    onBlockAuthor: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val vw = storyState.viewer
    val tray = vw.activeTray ?: return
    val story = vw.activeStory ?: return
    val slide = vw.activeSlide ?: return
    val isOwner = story.ownerId == session?.userId
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val gifLoader = rememberTelefamGifImageLoader()
    val friends = remember(contacts) { contacts.filter { it.isFriend } }
    val snackbarHostState = remember { SnackbarHostState() }

    var showMenu by remember { mutableStateOf(false) }
    var slideProgress by remember(tray.userId, slide.id) { mutableFloatStateOf(0f) }
    var isVideoBuffering by remember(slide.id) { mutableStateOf(slide.mediaKind == "VIDEO") }
    var isMusicMuted by remember { mutableStateOf(false) }

    BackHandler {
        when {
            vw.showViewersSheet -> controller.dismissViewersSheet()
            vw.showPrivacyEditSheet -> controller.dismissEditPrivacySheet()
            vw.reportStoryTarget != null -> controller.dismissStoryReportModal()
            else -> controller.closeViewer()
        }
    }

    LaunchedEffect(vw.viewerNotice) {
        val notice = vw.viewerNotice ?: return@LaunchedEffect
        val msg = when (notice) {
            "REPORTED" -> context.getString(R.string.report_submitted)
            else -> context.getString(R.string.error_generic)
        }
        controller.consumeViewerNotice()
        snackbarHostState.showSnackbar(msg)
    }

    // Play attached music preview when slide has music
    DisposableEffect(slide.id, slide.music?.trackId, isMusicMuted) {
        val music = slide.music
        if (music == null || music.previewUrl.isBlank() || isMusicMuted) {
            onDispose { }
        } else {
            val mp = MediaPlayer()
            runCatching {
                mp.setDataSource(music.previewUrl)
                mp.setOnPreparedListener {
                    if (music.startOffsetMs > 0) runCatching { it.seekTo(music.startOffsetMs) }
                    it.start()
                }
                mp.setOnErrorListener { _, _, _ -> true }
                mp.prepareAsync()
            }
            onDispose {
                runCatching {
                    mp.stop()
                    mp.release()
                }
            }
        }
    }

    // Auto-advance timer for PHOTO / TEXT slides (pauses on long-press or sheet open)
    LaunchedEffect(tray.userId, slide.id, vw.isLongPressPaused, isVideoBuffering) {
        if (slide.mediaKind == "VIDEO") return@LaunchedEffect
        val totalMs = slide.durationMs.coerceIn(3_000L, 15_000L)
        val stepMs = 40L
        while (slideProgress < 1f) {
            delay(stepMs)
            if (!vw.isLongPressPaused) {
                slideProgress = (slideProgress + stepMs / totalMs.toFloat()).coerceAtMost(1f)
            }
        }
        controller.nextSlideOrUser()
    }

    // Cached photo model resolution
    var cachedPhotoModel by remember(slide.id) { mutableStateOf<Any?>(slide.mediaUrl) }
    LaunchedEffect(slide.id, slide.mediaUrl) {
        if (slide.mediaKind == "PHOTO") {
            cachedPhotoModel = controller.mediaCache.resolvePlayablePhotoModel(slide.id, slide.mediaUrl)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF07070A))
            .testTag("story_viewer_screen")
    ) {
        // 1. Adaptive-Ratio Media Stage + Tap/Long-press Gesture Layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(tray.userId, slide.id) {
                    detectTapGestures(
                        onLongPress = { controller.setViewerPaused(true) },
                        onPress = {
                            tryAwaitRelease()
                            controller.setViewerPaused(false)
                        },
                        onTap = { offset ->
                            if (offset.x < size.width * 0.30f) controller.previousSlideOrUser()
                            else controller.nextSlideOrUser()
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            when (slide.mediaKind) {
                "VIDEO" -> {
                    AdaptiveStoryVideoPlayer(
                        slideUrl = slide.hlsUrl ?: slide.mediaUrl.orEmpty(),
                        controller = controller,
                        isPaused = vw.isLongPressPaused,
                        trimStartMs = slide.trimStartMs,
                        trimEndMs = slide.trimEndMs,
                        onBufferingChanged = { isVideoBuffering = it },
                        onProgressChanged = { pct -> slideProgress = pct },
                        onEnded = { controller.nextSlideOrUser() },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                "TEXT" -> {
                    val preset = TelefamPalette.StoryBgPresets[
                        slide.bgPresetIndex.coerceIn(0, TelefamPalette.StoryBgPresets.lastIndex)
                    ]
                    val tc = slide.textCard
                    val textColor = parseHexColorOr(tc?.textColorHex, Color.White)
                    val highlightBg = tc?.highlightColorHex?.let {
                        parseHexColorOr(it, Color.Transparent)
                    } ?: Color.Transparent
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(listOf(preset.first, preset.second))),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = highlightBg,
                            modifier = Modifier.padding(horizontal = 28.dp)
                        ) {
                            Text(
                                text = tc?.text.orEmpty(),
                                color = textColor,
                                fontFamily = storyFontFamilyForKey(tc?.fontKey),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    }
                }

                else -> {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(cachedPhotoModel)
                            .crossfade(true)
                            .build(),
                        contentDescription = story.ownerDisplayName,
                        contentScale = ContentScale.Fit,
                        loading = {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Cover text + transparent autoplaying sticker overlays
            StoryOverlayCanvasLayer(
                texts = slide.overlays.texts,
                stickers = slide.overlays.stickers,
                gifLoader = gifLoader,
                interactive = false
            )
        }

        // Top subtle legibility scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                    )
                )
        )

        // Bottom subtle legibility scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                    )
                )
        )

        // 2. Top Progress Bars + Author Header (respects statusBars + displayCutout!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .windowInsetsPadding(
                    WindowInsets.statusBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            val totalSlides = vw.flattenedSlides.size.coerceAtLeast(1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (i in 0 until totalSlides) {
                    val fill = when {
                        i < vw.currentSlideIndex -> 1f
                        i == vw.currentSlideIndex -> slideProgress.coerceIn(0f, 1f)
                        else -> 0f
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(2.8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.34f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fill)
                                .background(Color.White)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(40.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!story.ownerAvatarUrl.isNullOrBlank()) {
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context).data(story.ownerAvatarUrl).crossfade(true).build(),
                                contentDescription = story.ownerDisplayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = story.ownerDisplayName.firstOrNull()?.uppercase() ?: "T",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (story.ownerIsOnline) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(TelefamTheme.extendedColors.onlineGreen)
                                .border(1.5.dp, Color.Black, CircleShape)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = story.ownerDisplayName,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (story.isAiContent || slide.aiProvenanceDetected) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.22f)
                            ) {
                                Text(
                                    text = stringResource(R.string.story_ai_badge),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = formatStoryRelativeTime(story.createdAtEpochMs),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        val privacyIcon = when (story.privacy) {
                            "FRIENDS" -> Lucide.Users
                            "CUSTOM" -> Lucide.Lock
                            else -> Lucide.Globe
                        }
                        Icon(
                            imageVector = privacyIcon,
                            contentDescription = story.privacy,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(12.dp)
                        )
                        if (!story.locationName.isNullOrBlank()) {
                            Text(
                                text = "• ${story.locationName}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = {
                            controller.setViewerPaused(true)
                            showMenu = true
                        },
                        modifier = Modifier.testTag("story_viewer_menu_btn")
                    ) {
                        Icon(Lucide.EllipsisVertical, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = {
                            showMenu = false
                            controller.setViewerPaused(false)
                        }
                    ) {
                        if (isOwner) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.story_edit_privacy)) },
                                leadingIcon = { Icon(Lucide.Lock, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    controller.openEditPrivacyForActiveStory()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.story_delete), color = crimson) },
                                leadingIcon = { Icon(Lucide.Trash2, contentDescription = null, tint = crimson, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    controller.deleteActiveStory()
                                }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.profile_menu_report)) },
                                leadingIcon = { Icon(Lucide.Flag, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    controller.openStoryReportModal()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.story_mute_user)) },
                                leadingIcon = { Icon(Lucide.BellOff, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    controller.muteActiveStoryAuthor()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.profile_menu_block), color = crimson) },
                                leadingIcon = { Icon(Lucide.Ban, contentDescription = null, tint = crimson, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onBlockAuthor(story.ownerId)
                                    controller.nextUserTray()
                                }
                            )
                        }
                    }
                }

                IconButton(
                    onClick = controller::closeViewer,
                    modifier = Modifier.testTag("story_viewer_close_btn")
                ) {
                    Icon(Lucide.X, contentDescription = stringResource(R.string.profile_cancel), tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
        }

        // 3. Bottom Chrome: Captions + Music/CTA Pills + Reply/Heart or Owner Views/Next
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!vw.activeCaptionsText.isNullOrBlank()) {
                val captionLine = remember(vw.activeCaptionsText) {
                    vw.activeCaptionsText.lineSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && it != "WEBVTT" && !it.contains("-->") && it.toIntOrNull() == null }
                        .take(2)
                        .joinToString(" ")
                }
                if (captionLine.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.65f),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = captionLine,
                            color = Color.White,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Music Pill + Link CTA Pill matching Reference Image 1
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                slide.music?.let { music ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Black.copy(alpha = 0.65f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { isMusicMuted = !isMusicMuted }
                            .testTag("story_viewer_music_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isMusicMuted) Lucide.VolumeX else Lucide.Music,
                                contentDescription = music.title,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = music.title,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 160.dp)
                            )
                            Icon(Lucide.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(14.dp))
                        }
                    }
                }

                if (!story.linkUrl.isNullOrBlank()) {
                    val safeLink = NativeCoreEngine.sanitizeStoryLinkUrl(story.linkUrl)
                    if (safeLink != null) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeLink)))
                                    }
                                }
                                .testTag("story_viewer_link_cta")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Lucide.ExternalLink, contentDescription = null, tint = Color(0xFF101014), modifier = Modifier.size(13.dp))
                                Text(
                                    text = story.linkLabel?.takeIf { it.isNotBlank() } ?: stringResource(R.string.story_link_button),
                                    color = Color(0xFF101014),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (isOwner) {
                // Owner Bottom Bar: No Reply box! Views/Likes button + Next Story/User icon
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.Black.copy(alpha = 0.6f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable { controller.openViewersSheet() }
                            .testTag("story_owner_views_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Lucide.Eye, contentDescription = stringResource(R.string.story_views), tint = Color.White, modifier = Modifier.size(17.dp))
                                Text("${story.viewsCount}", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Lucide.Heart, contentDescription = stringResource(R.string.story_likes), tint = crimson, modifier = Modifier.size(17.dp))
                                Text("${story.likesCount}", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.6f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { controller.nextUserTray() }
                            .testTag("story_viewer_next_user_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Lucide.ChevronRight, contentDescription = stringResource(R.string.story_next_user), tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            } else {
                // Viewer Bottom Bar matching Reference Image 1: Reply pill + Heart morphing to Send + Sent badge
                val viewerAvatarModel: Any? = remember(session?.localAvatarPath, session?.avatarUrl) {
                    session?.localAvatarPath?.let(::File)?.takeIf { it.exists() } ?: session?.avatarUrl
                }
                val isTyping = vw.replyText.isNotBlank()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = Color.Black.copy(alpha = 0.56f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (viewerAvatarModel != null) {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(context).data(viewerAvatarModel).crossfade(true).build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        text = session?.displayName?.firstOrNull()?.uppercase() ?: "T",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (vw.replyText.isEmpty()) {
                                    Text(
                                        text = if (vw.replySentSuccess) stringResource(R.string.story_sent)
                                        else stringResource(R.string.story_reply_hint, story.ownerDisplayName),
                                        color = if (vw.replySentSuccess) TelefamTheme.extendedColors.onlineGreen else Color.White.copy(alpha = 0.72f),
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = vw.replyText,
                                    onValueChange = controller::updateViewerReplyText,
                                    textStyle = TextStyle(color = Color.White, fontSize = 14.5.sp),
                                    cursorBrush = SolidColor(Color.White),
                                    maxLines = 2,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("story_viewer_reply_input")
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (isTyping) crimson else Color.Black.copy(alpha = 0.56f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !vw.isSendingReply) {
                                if (isTyping) controller.sendViewerReply()
                                else controller.toggleLikeActiveStory()
                            }
                            .testTag(if (isTyping) "story_viewer_send_btn" else "story_viewer_like_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                vw.isSendingReply -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                isTyping -> Icon(Lucide.Send, contentDescription = stringResource(R.string.chats_send), tint = Color.White, modifier = Modifier.size(20.dp))
                                vw.replySentSuccess -> Icon(Lucide.Check, contentDescription = stringResource(R.string.story_sent), tint = TelefamTheme.extendedColors.onlineGreen, modifier = Modifier.size(20.dp))
                                else -> Icon(
                                    imageVector = Lucide.Heart,
                                    contentDescription = stringResource(R.string.story_likes),
                                    tint = if (story.isLikedByMe) crimson else Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp)
        )
    }

    if (vw.showViewersSheet) {
        StoryViewersSheet(
            viewsCount = vw.viewersStoryViewsCount,
            likesCount = vw.viewersStoryLikesCount,
            isLoading = vw.isLoadingViewers,
            viewers = vw.viewers,
            onDismiss = controller::dismissViewersSheet
        )
    }
    vw.editingPrivacyStory?.let { target ->
        if (vw.showPrivacyEditSheet) {
            StoryEditPrivacySheet(
                story = target,
                friends = friends,
                onSave = { privacy, customIds -> controller.saveEditedPrivacy(target.id, privacy, customIds) },
                onDismiss = controller::dismissEditPrivacySheet
            )
        }
    }
    if (vw.reportStoryTarget != null) {
        StoryReportDialog(
            viewerState = vw,
            onSelectReason = { controller.updateStoryReportField(reason = it) },
            onUpdateDetails = { controller.updateStoryReportField(details = it) },
            onToggleBlock = { controller.updateStoryReportField(alsoBlock = it) },
            onStepChange = { controller.updateStoryReportField(step = it) },
            onSubmit = controller::submitStoryReport,
            onDismiss = controller::dismissStoryReportModal
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AdaptiveStoryVideoPlayer(
    slideUrl: String,
    controller: TelefamStoryController,
    isPaused: Boolean,
    trimStartMs: Long,
    trimEndMs: Long,
    onBufferingChanged: (Boolean) -> Unit,
    onProgressChanged: (Float) -> Unit,
    onEnded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(slideUrl) {
        val dataSourceFactory = controller.mediaCache.buildExoDataSourceFactory()
        val trackSelector = DefaultTrackSelector(context, AdaptiveTrackSelection.Factory())
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                if (slideUrl.isNotBlank()) {
                    setMediaItem(MediaItem.fromUri(slideUrl))
                    prepare()
                    if (trimStartMs > 0L) seekTo(trimStartMs)
                }
                playWhenReady = !isPaused
            }
    }

    LaunchedEffect(isPaused) {
        player.playWhenReady = !isPaused
    }

    LaunchedEffect(player, slideUrl, trimStartMs, trimEndMs) {
        while (true) {
            delay(80L)
            val dur = (if (trimEndMs > trimStartMs) trimEndMs - trimStartMs else player.duration).coerceAtLeast(1_000L)
            val pos = (player.currentPosition - trimStartMs).coerceAtLeast(0L)
            onProgressChanged((pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f))
            if (trimEndMs > trimStartMs && player.currentPosition >= trimEndMs) {
                onEnded()
                break
            }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                onBufferingChanged(playbackState == Player.STATE_BUFFERING)
                if (playbackState == Player.STATE_ENDED) {
                    onEnded()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                this.player = player
            }
        },
        modifier = modifier
    )
}

private fun formatStoryRelativeTime(createdAtEpochMs: Long): String {
    if (createdAtEpochMs <= 0L) return "now"
    val diffSec = ((System.currentTimeMillis() - createdAtEpochMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        else -> "${diffSec / 3600L}h ago"
    }
}
