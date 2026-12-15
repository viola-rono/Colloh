package com.telefam.developersforrum.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.core.ProfileFormatters
import com.telefam.developersforrum.app.data.local.PendingUploadEntity
import com.telefam.developersforrum.app.data.local.UploadSyncStatus
import com.telefam.developersforrum.app.ui.components.TelefamLiveCoverCanvas
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ConnectionKind
import com.telefam.developersforrum.app.ui.viewmodel.ProfileContentTab
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamOwnerProfileScreen(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val session = state.session
    val country = NativeCoreEngine.countryByIso(session?.countryIso)

    // Combine local cached + synced remote cover backgrounds (up to 5)
    val backgroundSources: List<Any> = remember(session?.localBackgroundPaths, session?.backgroundPhotos) {
        val merged = mutableListOf<Any>()
        val locals = session?.localBackgroundPaths.orEmpty()
        val remotes = session?.backgroundPhotos.orEmpty()
        val count = maxOf(locals.size, remotes.size).coerceAtMost(5)
        for (i in 0 until count) {
            val localFile = locals.getOrNull(i)?.let { File(it) }?.takeIf { it.exists() }
            if (localFile != null) {
                merged.add(localFile)
            } else {
                remotes.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { merged.add(it) }
            }
        }
        merged
    }

    var activeBgIndex by remember(backgroundSources.size) { mutableIntStateOf(0) }
    LaunchedEffect(backgroundSources) {
        if (backgroundSources.size > 1) {
            while (true) {
                delay(5000L)
                activeBgIndex = (activeBgIndex + 1) % backgroundSources.size
            }
        } else {
            activeBgIndex = 0
        }
    }

    val avatarModel: Any? = remember(session?.localAvatarPath, session?.avatarUrl) {
        val local = session?.localAvatarPath?.let { File(it) }?.takeIf { it.exists() }
        local ?: session?.avatarUrl?.takeIf { it.isNotBlank() }
    }

    var pendingBgSlot by remember { mutableIntStateOf(0) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.pickImageForCrop(uri, isAvatar = true, slotIndex = 0)
        }
    }

    val backgroundPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.pickImageForCrop(uri, isAvatar = false, slotIndex = pendingBgSlot)
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isSyncingOfflineProfile,
        onRefresh = { viewModel.syncProfileSilently() },
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("owner_profile_screen"),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // 1. Cover Banner + Top Crimson Wave + Overlapping Avatar + Edit/Settings Pill Row
            item {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Cover Banner (5s crossfade up to 5 photos, or Live Motion Canvas when empty)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .testTag("profile_cover_banner")
                    ) {
                        if (backgroundSources.isNotEmpty()) {
                            val safeIdx = activeBgIndex.coerceIn(0, backgroundSources.lastIndex)
                            Crossfade(
                                targetState = backgroundSources[safeIdx],
                                animationSpec = tween(durationMillis = 800),
                                label = "bg_crossfade"
                            ) { model ->
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(model)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = stringResource(R.string.profile_backgrounds_title),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            TelefamLiveCoverCanvas()
                        }

                    // Top crimson curved wave accent matching reference
                    val crimson = TelefamTheme.extendedColors.brandCrimson
                    val crimsonDeep = TelefamTheme.extendedColors.brandCrimsonDeep
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .align(Alignment.TopCenter)
                    ) {
                        val w = size.width
                        val h = size.height
                        val backWave = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(w, 0f)
                            lineTo(w, h * 0.42f)
                            cubicTo(w * 0.72f, h * 0.85f, w * 0.35f, h * 0.10f, 0f, h * 0.72f)
                            close()
                        }
                        drawPath(backWave, color = crimson.copy(alpha = 0.65f))

                        val frontWave = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(w, 0f)
                            lineTo(w, h * 0.25f)
                            cubicTo(w * 0.68f, h * 0.68f, w * 0.30f, h * 0.05f, 0f, h * 0.56f)
                            close()
                        }
                        drawPath(
                            frontWave,
                            brush = Brush.horizontalGradient(listOf(crimsonDeep, crimson))
                        )
                    }

                    // Curved bottom edge mask into surface background
                    val bgColor = MaterialTheme.colorScheme.background
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .align(Alignment.BottomCenter)
                    ) {
                        val w = size.width
                        val h = size.height
                        val curve = Path().apply {
                            moveTo(0f, 0f)
                            quadraticTo(w * 0.5f, h * 1.15f, w, h * 0.32f)
                            lineTo(w, h)
                            lineTo(0f, h)
                            close()
                        }
                        drawPath(curve, color = bgColor)
                    }

                    // Subtle slide dots when multiple cover photos active
                    if (backgroundSources.size > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            backgroundSources.indices.forEach { idx ->
                                Box(
                                    modifier = Modifier
                                        .size(if (idx == activeBgIndex) 8.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (idx == activeBgIndex) Color.White
                                            else Color.White.copy(alpha = 0.45f)
                                        )
                                )
                            }
                        }
                    }

                    // Top-right Sign Out icon button (clean, zero clutter)
                    IconButton(
                        onClick = viewModel::signOut,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(end = 8.dp, top = 4.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f))
                            .testTag("profile_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Lucide.LogOut,
                            contentDescription = stringResource(R.string.profile_sign_out),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Bottom-right "Change Background" pill button
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 26.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { viewModel.openBackgroundSheet() }
                            .testTag("change_background_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.Camera,
                                contentDescription = stringResource(R.string.profile_change_background),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.profile_change_background),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 13.sp
                                ),
                                color = Color.White,
                                maxLines = 2
                            )
                        }
                    }
                }

                // Overlapping Profile Avatar + Edit/Settings Pill Buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 152.dp, start = 16.dp, end = 16.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Box(modifier = Modifier.size(106.dp)) {
                        Box(
                            modifier = Modifier
                                .size(102.dp)
                                .shadow(8.dp, CircleShape)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(4.dp, MaterialTheme.colorScheme.background, CircleShape)
                                .clickable {
                                    avatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("owner_avatar_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (avatarModel != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(avatarModel)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = stringResource(R.string.nav_profile),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Lucide.User,
                                    contentDescription = stringResource(R.string.nav_profile),
                                    tint = TelefamTheme.extendedColors.brandCrimson,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }

                        // Camera badge on bottom-right of avatar
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .size(34.dp)
                                .align(Alignment.BottomEnd)
                                .clip(CircleShape)
                                .clickable {
                                    avatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("avatar_camera_badge")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Lucide.Camera,
                                    contentDescription = stringResource(R.string.profile_crop_title),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::openEditProfile,
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .testTag("edit_profile_button")
                        ) {
                            Icon(Lucide.Pencil, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.profile_edit_profile),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                            )
                        }

                        OutlinedButton(
                            onClick = { viewModel.openComingSoon(context.getString(R.string.profile_settings)) },
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .testTag("profile_settings_button")
                        ) {
                            Icon(Lucide.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.profile_settings),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Upload Progress / Offline Retry Banner
        if (state.pendingUploads.isNotEmpty() || state.profileBannerError != TelefamBannerError.NONE) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.pendingUploads.forEach { job ->
                        UploadProgressCard(
                            job = job,
                            onRetry = viewModel::retryUpload,
                            onDismiss = { viewModel.dismissUploadError(job.id) }
                        )
                    }
                    if (state.profileBannerError != TelefamBannerError.NONE && state.pendingUploads.isEmpty()) {
                        val msgRes = if (state.profileBannerError == TelefamBannerError.NO_INTERNET) {
                            R.string.error_no_internet
                        } else {
                            R.string.error_generic
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = TelefamTheme.extendedColors.brandTint,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (state.profileBannerError == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.ShieldAlert,
                                    contentDescription = null,
                                    tint = TelefamTheme.extendedColors.brandCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(msgRes),
                                    color = TelefamTheme.extendedColors.brandCrimson,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Display Name (NO verification badge) + @username + Quote Bio + Flag
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = session?.displayName?.ifBlank { "Telefam User" } ?: "Telefam User",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.testTag("profile_display_name")
                )

                Text(
                    text = "@${session?.username?.ifBlank { "tele283838" } ?: "tele283838"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TelefamTheme.extendedColors.mutedText,
                    modifier = Modifier.testTag("profile_username")
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = "\u201C",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = 28.sp,
                            lineHeight = 28.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    val bioText = session?.bio?.takeIf { it.isNotBlank() } ?: ""
                    Text(
                        text = if (bioText.isNotBlank()) "$bioText ${country.flagEmoji}" else country.flagEmoji,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            lineHeight = 20.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .padding(top = 3.dp)
                            .testTag("profile_bio_text")
                    )
                }
            }
        }

        // 4. Real Clickable Followers / Following + Share Profile Pill Button
        item {
            val ownerId = session?.userId.orEmpty()
            val ownerTitle = session?.displayName?.ifBlank { "Telefam User" } ?: "Telefam User"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = ownerId.isNotBlank()) {
                                viewModel.openConnectionsList(
                                    targetUserId = ownerId,
                                    title = ownerTitle,
                                    kind = ConnectionKind.FOLLOWERS
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("owner_followers_button")
                    ) {
                        Text(
                            text = ProfileFormatters.formatCompactCount(session?.followersCount ?: 0L),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.profile_followers),
                            style = MaterialTheme.typography.labelSmall,
                            color = TelefamTheme.extendedColors.mutedText
                        )
                    }

                    Box(
                        modifier = Modifier
                            .padding(horizontal = 10.dp)
                            .width(1.dp)
                            .height(28.dp)
                            .background(TelefamTheme.extendedColors.cardBorder)
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = ownerId.isNotBlank()) {
                                viewModel.openConnectionsList(
                                    targetUserId = ownerId,
                                    title = ownerTitle,
                                    kind = ConnectionKind.FOLLOWING
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("owner_following_button")
                    ) {
                        Text(
                            text = ProfileFormatters.formatCompactCount(session?.followingCount ?: 0L),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.profile_following),
                            style = MaterialTheme.typography.labelSmall,
                            color = TelefamTheme.extendedColors.mutedText
                        )
                    }
                }

                Button(
                    onClick = {
                        val handle = "@${session?.username ?: "tele283838"}"
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "https://telefam.app/$handle")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.profile_share)))
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TelefamTheme.extendedColors.brandCrimson),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("share_profile_button")
                ) {
                    Icon(Lucide.Share2, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.profile_share),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
            }
        }

        // 5. Sub-tabs Row (Posts, Reposts, Locked, Saved)
        item {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    ProfileTabPill(
                        label = stringResource(R.string.profile_tab_posts),
                        icon = Lucide.LayoutGrid,
                        selected = state.activeProfileTab == ProfileContentTab.POSTS,
                        onClick = { viewModel.selectProfileTab(ProfileContentTab.POSTS) },
                        modifier = Modifier.testTag("profile_tab_posts")
                    )
                }
                item {
                    ProfileTabPill(
                        label = stringResource(R.string.profile_tab_reposts),
                        icon = Lucide.Repeat2,
                        selected = state.activeProfileTab == ProfileContentTab.REPOSTS,
                        onClick = { viewModel.selectProfileTab(ProfileContentTab.REPOSTS) },
                        modifier = Modifier.testTag("profile_tab_reposts")
                    )
                }
                item {
                    ProfileTabPill(
                        label = stringResource(R.string.profile_tab_locked),
                        icon = Lucide.Lock,
                        selected = state.activeProfileTab == ProfileContentTab.LOCKED,
                        onClick = { viewModel.selectProfileTab(ProfileContentTab.LOCKED) },
                        modifier = Modifier.testTag("profile_tab_locked")
                    )
                }
                item {
                    ProfileTabPill(
                        label = stringResource(R.string.profile_tab_saved),
                        icon = Lucide.Bookmark,
                        selected = state.activeProfileTab == ProfileContentTab.SAVED,
                        onClick = { viewModel.selectProfileTab(ProfileContentTab.SAVED) },
                        modifier = Modifier.testTag("profile_tab_saved")
                    )
                }
            }
        }

        // 6. 3-Column Coming Soon Posts Grid
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabTitle = when (state.activeProfileTab) {
                    ProfileContentTab.POSTS -> stringResource(R.string.profile_tab_posts)
                    ProfileContentTab.REPOSTS -> stringResource(R.string.profile_tab_reposts)
                    ProfileContentTab.LOCKED -> stringResource(R.string.profile_tab_locked)
                    ProfileContentTab.SAVED -> stringResource(R.string.profile_tab_saved)
                }
                repeat(2) { rowIdx ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        repeat(3) { colIdx ->
                            val isVideoSlot = (rowIdx + colIdx) % 2 == 0
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(0.95f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { viewModel.openComingSoon(tabTitle) }
                                    .testTag("profile_grid_coming_soon_${rowIdx}_${colIdx}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isVideoSlot) Lucide.Play else Lucide.Image,
                                        contentDescription = null,
                                        tint = TelefamTheme.extendedColors.mutedText,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .align(Alignment.TopEnd)
                                    )
                                    Column(
                                        modifier = Modifier.align(Alignment.Center),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Lock,
                                            contentDescription = stringResource(R.string.coming_soon),
                                            tint = TelefamTheme.extendedColors.brandCrimson,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        ComingSoonBadge(compact = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    } // PullToRefreshBox

    // Background Manager Bottom Sheet (Up to 5 crossfading photos)
    if (state.showBackgroundManagerSheet) {
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissBackgroundSheet,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${stringResource(R.string.profile_backgrounds_title)} (${backgroundSources.size}/5)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (backgroundSources.size < 5) {
                        Button(
                            onClick = {
                                pendingBgSlot = backgroundSources.size
                                viewModel.dismissBackgroundSheet()
                                backgroundPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TelefamTheme.extendedColors.brandCrimson),
                            modifier = Modifier.testTag("add_background_photo_button")
                        ) {
                            Icon(Lucide.Plus, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.profile_add_photo), color = Color.White)
                        }
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(backgroundSources) { idx, model ->
                        Box(
                            modifier = Modifier
                                .size(width = 160.dp, height = 96.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, TelefamTheme.extendedColors.cardBorder, RoundedCornerShape(14.dp))
                                .clickable {
                                    pendingBgSlot = idx
                                    viewModel.dismissBackgroundSheet()
                                    backgroundPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                        ) {
                            AsyncImage(
                                model = model,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            IconButton(
                                onClick = { viewModel.removeBackgroundPhoto(idx) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .testTag("remove_bg_slot_$idx")
                            ) {
                                Icon(
                                    imageVector = Lucide.Trash2,
                                    contentDescription = stringResource(R.string.profile_cancel),
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.showEditProfileSheet) {
        TelefamEditProfileSheet(
            state = state,
            onDismiss = viewModel::dismissEditProfile,
            onSave = viewModel::saveProfileEdit,
            onOpenVerifyPhone = {
                viewModel.dismissEditProfile()
                viewModel.openPhoneStepUpModal()
            }
        )
    }

    state.cropDraft?.let { draft ->
        TelefamImageCropModal(
            draft = draft,
            onDismiss = viewModel::dismissCropDraft,
            onConfirm = viewModel::confirmCroppedUpload
        )
    }
}

@Composable
private fun ProfileTabPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) TelefamTheme.extendedColors.brandCrimson else MaterialTheme.colorScheme.surface,
        border = if (selected) null else BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UploadProgressCard(
    job: PendingUploadEntity,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val isFailed = job.status == UploadSyncStatus.FAILED
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (isFailed) TelefamTheme.extendedColors.brandCrimson else TelefamTheme.extendedColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("upload_progress_card_${job.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (isFailed) Lucide.ShieldAlert else Lucide.Upload,
                    contentDescription = null,
                    tint = TelefamTheme.extendedColors.brandCrimson,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        isFailed -> job.lastErrorMessage ?: stringResource(R.string.error_generic)
                        job.status == UploadSyncStatus.UPLOADING -> "${stringResource(R.string.profile_uploading)} ${job.progressPercent}%"
                        else -> stringResource(R.string.profile_queued_offline)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (isFailed) {
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("retry_upload_button")
                    ) {
                        Text(
                            text = stringResource(R.string.profile_retry),
                            color = TelefamTheme.extendedColors.brandCrimson
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Lucide.X, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                }
            }
            if (!isFailed) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (job.progressPercent / 100f).coerceIn(0.05f, 1f) },
                    color = TelefamTheme.extendedColors.brandCrimson,
                    trackColor = TelefamTheme.extendedColors.cardBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }
        }
    }
}
