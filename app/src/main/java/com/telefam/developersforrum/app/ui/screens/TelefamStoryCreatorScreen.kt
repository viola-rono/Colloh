package com.telefam.developersforrum.app.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.ui.theme.StoryFontOptions
import com.telefam.developersforrum.app.ui.theme.TelefamPalette
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.theme.parseHexColorOr
import com.telefam.developersforrum.app.ui.theme.storyFontFamilyForKey
import com.telefam.developersforrum.app.ui.viewmodel.StoryCreatorMode
import com.telefam.developersforrum.app.ui.viewmodel.StoryUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamStoryController
import kotlinx.coroutines.delay

@Composable
fun TelefamStoryCreatorScreen(
    storyState: StoryUiState,
    contacts: List<CachedContactEntity>,
    controller: TelefamStoryController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val creator = storyState.creator
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val gifLoader = rememberTelefamGifImageLoader()
    val friends = remember(contacts) { contacts.filter { it.isFriend } }
    val snackbarHostState = remember { SnackbarHostState() }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) controller.addPickedPhotos(uris)
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) controller.setPickedVideo(uri)
    }

    BackHandler {
        when {
            creator.showTextOverlayEditor -> controller.dismissTextOverlayEditor()
            creator.showStickerPickerSheet -> controller.dismissStickerPicker()
            creator.showMusicPickerSheet -> controller.dismissMusicPicker()
            creator.showPrivacySettingsSheet -> controller.dismissPrivacySettings()
            creator.showLinkSheet -> controller.dismissLinkSheet()
            creator.showLocationDialog -> controller.dismissLocationDialog()
            else -> controller.closeCreator()
        }
    }

    LaunchedEffect(creator.creatorNotice) {
        val notice = creator.creatorNotice ?: return@LaunchedEffect
        val resId = when (notice) {
            "LIMIT_10" -> R.string.story_limit_10
            "VIDEO_AUTO_TRIMMED" -> R.string.story_video_auto_trimmed
            "VIDEO_INVALID_OR_TOO_LARGE" -> R.string.story_video_invalid
            "TEXT_REQUIRED" -> R.string.story_text_required
            else -> R.string.error_generic
        }
        controller.consumeCreatorNotice()
        snackbarHostState.showSnackbar(context.getString(resId))
    }

    val canSubmit = when (creator.mode) {
        StoryCreatorMode.PHOTOS -> creator.photoSlides.isNotEmpty()
        StoryCreatorMode.VIDEOS -> creator.videoSlide != null
        StoryCreatorMode.TEXT -> creator.textCard.text.isNotBlank()
        StoryCreatorMode.CAMERA -> false
    } && !creator.isStagingMedia && !creator.isSubmitting

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("story_creator_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { _ ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .navigationBarsPadding()
            ) {
                // Top Header with status-bar + display-cutout safe padding
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.statusBars.union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = controller::closeCreator,
                        modifier = Modifier.testTag("story_creator_close_btn")
                    ) {
                        Icon(
                            Lucide.X,
                            contentDescription = stringResource(R.string.profile_cancel),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.story_create_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = controller::openPrivacySettings,
                        modifier = Modifier.testTag("story_creator_settings_btn")
                    ) {
                        Icon(
                            Lucide.Settings,
                            contentDescription = stringResource(R.string.story_settings_title),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                // 4 Mode Pills matching reference
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CreatorModePill(
                        label = stringResource(R.string.story_mode_photos),
                        icon = Lucide.Image,
                        selected = creator.mode == StoryCreatorMode.PHOTOS,
                        onClick = { controller.selectCreatorMode(StoryCreatorMode.PHOTOS) },
                        modifier = Modifier.weight(1f).testTag("story_mode_photos")
                    )
                    CreatorModePill(
                        label = stringResource(R.string.story_mode_videos),
                        icon = Lucide.Play,
                        selected = creator.mode == StoryCreatorMode.VIDEOS,
                        onClick = { controller.selectCreatorMode(StoryCreatorMode.VIDEOS) },
                        modifier = Modifier.weight(1f).testTag("story_mode_videos")
                    )
                    CreatorModePill(
                        label = stringResource(R.string.story_mode_text),
                        icon = Lucide.Type,
                        selected = creator.mode == StoryCreatorMode.TEXT,
                        onClick = { controller.selectCreatorMode(StoryCreatorMode.TEXT) },
                        modifier = Modifier.weight(1f).testTag("story_mode_text")
                    )
                    CreatorModePill(
                        label = stringResource(R.string.story_mode_camera),
                        icon = Lucide.Camera,
                        selected = creator.mode == StoryCreatorMode.CAMERA,
                        onClick = { controller.selectCreatorMode(StoryCreatorMode.CAMERA) },
                        modifier = Modifier.weight(1f).testTag("story_mode_camera")
                    )
                }

                // Scrollable studio body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Main Media Stage
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 320.dp, max = 380.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF0E0E13))
                    ) {
                        when (creator.mode) {
                            StoryCreatorMode.PHOTOS -> {
                                val activeSlide = creator.photoSlides.getOrNull(creator.activePhotoIndex)
                                if (activeSlide == null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clickable {
                                                multiPhotoPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            }
                                            .testTag("story_pick_photos_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Surface(
                                                shape = CircleShape,
                                                color = crimson,
                                                modifier = Modifier.size(56.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Lucide.ImagePlus, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = stringResource(R.string.story_pick_photos),
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                } else {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(activeSlide.media.localFile)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    StoryOverlayCanvasLayer(
                                        texts = activeSlide.texts,
                                        stickers = activeSlide.stickers,
                                        gifLoader = gifLoader,
                                        interactive = true,
                                        onTapText = { controller.openTextOverlayEditor(it.id) },
                                        onTransformText = controller::updateTextOverlayTransform,
                                        onRemoveText = controller::removeTextOverlay,
                                        onTransformSticker = controller::updateStickerOverlayTransform,
                                        onRemoveSticker = controller::removeStickerOverlay
                                    )
                                    StageFloatingToolsRow(
                                        hasLink = creator.linkUrl.isNotBlank(),
                                        onCoverText = { controller.openTextOverlayEditor(null) },
                                        onStickers = controller::openStickerPicker,
                                        onLink = controller::openLinkSheet,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                    )
                                }
                            }

                            StoryCreatorMode.VIDEOS -> {
                                val video = creator.videoSlide
                                if (video == null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clickable {
                                                videoPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                                )
                                            }
                                            .testTag("story_pick_video_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Surface(
                                                shape = CircleShape,
                                                color = crimson,
                                                modifier = Modifier.size(56.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Lucide.Video, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = stringResource(R.string.story_pick_video),
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                } else {
                                    CreatorVideoPreviewPlayer(
                                        file = video.localFile,
                                        trimStartMs = creator.videoTrimStartMs,
                                        trimEndMs = creator.videoTrimEndMs,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    StoryOverlayCanvasLayer(
                                        texts = creator.videoTexts,
                                        stickers = creator.videoStickers,
                                        gifLoader = gifLoader,
                                        interactive = true,
                                        onTapText = { controller.openTextOverlayEditor(it.id) },
                                        onTransformText = controller::updateTextOverlayTransform,
                                        onRemoveText = controller::removeTextOverlay,
                                        onTransformSticker = controller::updateStickerOverlayTransform,
                                        onRemoveSticker = controller::removeStickerOverlay
                                    )
                                    Row(
                                        modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.6f),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .clickable { controller.clearPickedVideo() }
                                                .testTag("story_clear_video_btn")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(Lucide.X, contentDescription = stringResource(R.string.story_delete), tint = Color.White, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                    StageFloatingToolsRow(
                                        hasLink = creator.linkUrl.isNotBlank(),
                                        onCoverText = { controller.openTextOverlayEditor(null) },
                                        onStickers = controller::openStickerPicker,
                                        onLink = controller::openLinkSheet,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                    )
                                }
                            }

                            StoryCreatorMode.TEXT -> {
                                val preset = TelefamPalette.StoryBgPresets[
                                    creator.textCard.bgPresetIndex.coerceIn(0, TelefamPalette.StoryBgPresets.lastIndex)
                                ]
                                val textColor = parseHexColorOr(creator.textCard.textColorHex, Color.White)
                                val highlightBg = creator.textCard.highlightColorHex?.let {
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
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (creator.textCard.text.isEmpty()) {
                                                Text(
                                                    text = stringResource(R.string.story_text_hint),
                                                    color = textColor.copy(alpha = 0.65f),
                                                    fontFamily = storyFontFamilyForKey(creator.textCard.fontKey),
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                            BasicTextField(
                                                value = creator.textCard.text,
                                                onValueChange = controller::updateTextModeContent,
                                                textStyle = TextStyle(
                                                    color = textColor,
                                                    fontFamily = storyFontFamilyForKey(creator.textCard.fontKey),
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center
                                                ),
                                                cursorBrush = SolidColor(textColor),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("story_text_mode_input")
                                            )
                                        }
                                    }
                                    StoryOverlayCanvasLayer(
                                        texts = emptyList(),
                                        stickers = creator.textStickers,
                                        gifLoader = gifLoader,
                                        interactive = true,
                                        onTransformSticker = controller::updateStickerOverlayTransform,
                                        onRemoveSticker = controller::removeStickerOverlay
                                    )
                                    Row(
                                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StageToolCircle(
                                            icon = Lucide.Sticker,
                                            contentDesc = stringResource(R.string.story_stickers),
                                            active = false,
                                            onClick = controller::openStickerPicker,
                                            modifier = Modifier.testTag("story_text_sticker_btn")
                                        )
                                        StageToolCircle(
                                            icon = Lucide.Link,
                                            contentDesc = stringResource(R.string.story_link_button),
                                            active = creator.linkUrl.isNotBlank(),
                                            onClick = controller::openLinkSheet,
                                            modifier = Modifier.testTag("story_text_link_btn")
                                        )
                                    }
                                }
                            }

                            StoryCreatorMode.CAMERA -> {
                                StoryCameraCaptureStage(
                                    onCaptured = controller::attachCameraCapture,
                                    onFallbackPickMedia = {
                                        multiPhotoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                            }
                        }

                        if (creator.isStagingMedia) {
                            Box(
                                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = crimson)
                            }
                        }
                    }

                    // Mode-specific controls strip below stage
                    when (creator.mode) {
                        StoryCreatorMode.PHOTOS -> {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                itemsIndexed(creator.photoSlides, key = { _, item -> item.media.slideId }) { index, slide ->
                                    val selected = index == creator.activePhotoIndex
                                    Box(
                                        modifier = Modifier
                                            .size(width = 58.dp, height = 68.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(
                                                width = if (selected) 2.2.dp else 1.dp,
                                                color = if (selected) crimson else TelefamTheme.extendedColors.cardBorder,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .clickable { controller.selectPhotoSlide(index) }
                                            .testTag("story_photo_thumb_$index")
                                    ) {
                                        SubcomposeAsyncImage(
                                            model = ImageRequest.Builder(context).data(slide.media.localFile).build(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(2.dp)
                                                .minimumInteractiveComponentSize()
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.7f))
                                                .clickable { controller.removePhotoSlide(index) }
                                                .testTag("story_remove_photo_$index"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Lucide.X, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                }
                                if (creator.photoSlides.size < 10) {
                                    item {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                                            modifier = Modifier
                                                .size(width = 58.dp, height = 68.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable {
                                                    multiPhotoPicker.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                }
                                                .testTag("story_add_more_photos")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(Lucide.Plus, contentDescription = stringResource(R.string.story_pick_photos), modifier = Modifier.size(22.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        StoryCreatorMode.VIDEOS -> {
                            creator.videoSlide?.let { vid ->
                                StoryVideoFrameTrimmer(
                                    videoFile = vid.localFile,
                                    durationMs = vid.durationMs,
                                    trimStartMs = creator.videoTrimStartMs,
                                    trimEndMs = creator.videoTrimEndMs,
                                    onRangeChange = controller::updateVideoTrimRange
                                )
                            }
                        }

                        StoryCreatorMode.TEXT -> {
                            // 10 backgrounds, 6 fonts, colors
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(TelefamPalette.StoryBgPresets) { idx, pair ->
                                    val selected = creator.textCard.bgPresetIndex == idx
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Brush.linearGradient(listOf(pair.first, pair.second)))
                                            .border(if (selected) 2.5.dp else 1.dp, if (selected) Color.White else Color.Gray.copy(alpha = 0.4f), CircleShape)
                                            .clickable { controller.updateTextModeStyle(bgPresetIndex = idx) }
                                            .testTag("story_bg_preset_$idx")
                                    )
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(StoryFontOptions.size) { idx ->
                                    val opt = StoryFontOptions[idx]
                                    val selected = creator.textCard.fontKey == opt.key
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) crimson else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { controller.updateTextModeStyle(fontKey = opt.key) }
                                            .testTag("story_text_font_${opt.key}")
                                    ) {
                                        Text(
                                            text = opt.label,
                                            fontFamily = opt.fontFamily,
                                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(TelefamPalette.StoryColorSwatches.size) { idx ->
                                    val hex = TelefamPalette.StoryColorSwatches[idx]
                                    val selected = creator.textCard.textColorHex.equals(hex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColorOr(hex, Color.White))
                                            .border(if (selected) 2.5.dp else 1.dp, if (selected) crimson else Color.Gray, CircleShape)
                                            .clickable { controller.updateTextModeStyle(textColorHex = hex) }
                                    )
                                }
                            }
                        }

                        StoryCreatorMode.CAMERA -> Unit
                    }

                    // Bottom Metadata Action Rows matching Reference Image 2
                    val privacyLabel = when (creator.privacy) {
                        "FRIENDS" -> stringResource(R.string.story_privacy_friends)
                        "CUSTOM" -> "${stringResource(R.string.story_privacy_custom)} (${creator.customAudienceIds.size})"
                        else -> stringResource(R.string.story_privacy_public)
                    }

                    CreatorOptionRow(
                        icon = Lucide.Music,
                        title = creator.selectedMusic?.let { "${it.title} • ${it.artistName}" }
                            ?: stringResource(R.string.story_add_music),
                        subtitle = null,
                        onClick = controller::openMusicPicker,
                        trailingRemove = creator.selectedMusic != null,
                        onRemove = { controller.selectMusicTrack(null) },
                        modifier = Modifier.testTag("story_row_music")
                    )

                    if (creator.selectedMusic != null) {
                        Slider(
                            value = creator.selectedMusic.startOffsetMs.toFloat(),
                            onValueChange = { controller.updateMusicOffsetMs(it.toInt()) },
                            valueRange = 0f..20_000f,
                            colors = SliderDefaults.colors(thumbColor = crimson, activeTrackColor = crimson),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                        )
                    }

                    CreatorOptionRow(
                        icon = Lucide.Users,
                        title = stringResource(R.string.story_share_to),
                        subtitle = "${stringResource(R.string.story_your_story)} • $privacyLabel",
                        onClick = controller::openPrivacySettings,
                        modifier = Modifier.testTag("story_row_privacy")
                    )

                    CreatorOptionRow(
                        icon = Lucide.MapPin,
                        title = creator.locationName.ifBlank { stringResource(R.string.story_add_location) },
                        subtitle = null,
                        onClick = controller::openLocationDialog,
                        trailingRemove = creator.locationName.isNotBlank(),
                        onRemove = { controller.saveCreatorLocation("") },
                        modifier = Modifier.testTag("story_row_location")
                    )
                }

                // Primary Share Story CTA
                Button(
                    onClick = controller::submitStory,
                    enabled = canSubmit,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = crimson,
                        disabledContainerColor = crimson.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .height(50.dp)
                        .testTag("story_share_button")
                ) {
                    Text(
                        text = stringResource(R.string.story_share_button),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }

    if (creator.showTextOverlayEditor) {
        val existing = when (creator.mode) {
            StoryCreatorMode.PHOTOS -> creator.photoSlides.getOrNull(creator.activePhotoIndex)?.texts
                ?.firstOrNull { it.id == creator.editingTextOverlayId }
            StoryCreatorMode.VIDEOS -> creator.videoTexts.firstOrNull { it.id == creator.editingTextOverlayId }
            else -> null
        }
        StoryTextOverlayEditorSheet(
            initial = existing,
            onSave = controller::saveTextOverlay,
            onDismiss = controller::dismissTextOverlayEditor
        )
    }
    if (creator.showStickerPickerSheet) {
        StoryStickerPickerSheet(
            stickers = storyState.storyStickers,
            isLoading = storyState.isLoadingStickers,
            gifLoader = gifLoader,
            onSearch = controller::searchStickers,
            onPick = controller::addStickerOverlay,
            onDismiss = controller::dismissStickerPicker
        )
    }
    if (creator.showMusicPickerSheet) {
        StoryMusicPickerSheet(
            uiState = storyState,
            onQueryChange = controller::updateMusicSearchQuery,
            onTogglePreview = controller::toggleMusicPreview,
            onSelectTrack = controller::selectMusicTrack,
            onDismiss = controller::dismissMusicPicker
        )
    }
    if (creator.showPrivacySettingsSheet) {
        StoryCreatorSettingsSheet(
            creator = creator,
            friends = friends,
            onSelectPrivacy = controller::setCreatorPrivacy,
            onToggleCustomFriend = controller::toggleCustomAudienceFriend,
            onSelectExpiry = controller::setCreatorExpiryHours,
            onToggleAiContent = controller::toggleCreatorAiContent,
            onOpenLinkSheet = controller::openLinkSheet,
            onDismiss = controller::dismissPrivacySettings
        )
    }
    if (creator.showLinkSheet) {
        StoryLinkDialog(
            initialUrl = creator.linkUrl,
            initialLabel = creator.linkLabel,
            onSave = controller::saveCreatorLink,
            onDismiss = controller::dismissLinkSheet
        )
    }
    if (creator.showLocationDialog) {
        StoryLocationDialog(
            initialLocation = creator.locationName,
            onSave = controller::saveCreatorLocation,
            onDismiss = controller::dismissLocationDialog
        )
    }
}

@Composable
private fun CreatorModePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (selected) 1.6.dp else 1.dp,
            color = if (selected) crimson else TelefamTheme.extendedColors.cardBorder
        ),
        modifier = modifier
            .height(62.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) crimson else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StageFloatingToolsRow(
    hasLink: Boolean,
    onCoverText: () -> Unit,
    onStickers: () -> Unit,
    onLink: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StageToolCircle(
            icon = Lucide.Link,
            contentDesc = stringResource(R.string.story_link_button),
            active = hasLink,
            onClick = onLink,
            modifier = Modifier.testTag("story_link_btn")
        )
        StageToolCircle(
            icon = Lucide.Sticker,
            contentDesc = stringResource(R.string.story_stickers),
            active = false,
            onClick = onStickers,
            modifier = Modifier.testTag("story_sticker_btn")
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.Black.copy(alpha = 0.62f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onCoverText)
                .testTag("story_cover_text_btn")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Lucide.Sparkles, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text("Aa", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Icon(Lucide.Pencil, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
private fun StageToolCircle(
    icon: ImageVector,
    contentDesc: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    Surface(
        shape = CircleShape,
        color = if (active) crimson else Color.Black.copy(alpha = 0.62f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDesc, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun CreatorOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    trailingRemove: Boolean = false,
    onRemove: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TelefamTheme.extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailingRemove) {
                IconButton(onClick = onRemove) {
                    Icon(Lucide.X, contentDescription = stringResource(R.string.story_delete), modifier = Modifier.size(16.dp))
                }
            } else {
                Icon(Lucide.ChevronRight, contentDescription = null, tint = TelefamTheme.extendedColors.mutedText, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun CreatorVideoPreviewPlayer(
    file: java.io.File,
    trimStartMs: Long,
    trimEndMs: Long,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(trimStartMs, trimEndMs) {
        player.seekTo(trimStartMs)
        while (true) {
            delay(150L)
            if (player.currentPosition >= trimEndMs) {
                player.seekTo(trimStartMs)
            }
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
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
