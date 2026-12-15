package com.telefam.developersforrum.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.core.ProfileFormatters
import com.telefam.developersforrum.app.data.local.CachedPublicProfileEntity
import com.telefam.developersforrum.app.ui.components.TelefamLiveCoverCanvas
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ConnectionKind
import com.telefam.developersforrum.app.ui.viewmodel.PublicProfileTab
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamUserProfileScreen(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler {
        when {
            state.showReportModal -> viewModel.dismissReportModal()
            state.showBlockConfirmDialog -> viewModel.dismissBlockConfirmDialog()
            state.showNicknameDialog -> viewModel.dismissNicknameDialog()
            else -> viewModel.popProfileNavStack()
        }
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val profile = state.activePublicProfile
    val bgUrls = state.activePublicProfileBackgroundUrls.take(5)
    var showOverflowMenu by remember { mutableStateOf(false) }

    LaunchedEffect(state.profileActionToastMessage) {
        val msg = state.profileActionToastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissProfileActionToast()
    }

    var activeBgIndex by remember(bgUrls.size) { mutableIntStateOf(0) }
    LaunchedEffect(bgUrls) {
        if (bgUrls.size > 1) {
            while (true) {
                delay(5000L)
                activeBgIndex = (activeBgIndex + 1) % bgUrls.size
            }
        } else {
            activeBgIndex = 0
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
            )
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isPublicProfileRefreshing,
            onRefresh = { viewModel.refreshActivePublicProfileByPull() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                when {
                    state.isPublicProfileLoading && profile == null -> {
                        PublicProfileSkeleton(
                            onBack = viewModel::popProfileNavStack,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 840.dp)
                                .testTag("public_profile_skeleton")
                        )
                    }

                    profile == null -> {
                        PublicProfileMissingOrOfflineState(
                            error = state.publicProfileError,
                            onBack = viewModel::popProfileNavStack,
                            onRetry = { viewModel.refreshActivePublicProfileByPull() },
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 840.dp)
                                .testTag("public_profile_empty_error")
                        )
                    }

                    else -> {
                        val visibleName = ProfileFormatters.resolveVisibleDisplayName(
                            profile.displayName,
                            profile.customNickname
                        )
                        val isBlockedEither = profile.isBlockedByViewer || profile.hasBlockedViewer || !profile.isAvailable
                        val country = NativeCoreEngine.countryByIso(profile.countryIso)

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 840.dp)
                                .testTag("public_profile_screen_${profile.userId}"),
                            contentPadding = PaddingValues(bottom = 32.dp)
                        ) {
                            // 1. Edge-to-edge Cover (Photos 5s crossfade OR Live Motion Canvas) + Top Back & 3-Dots + Avatar + Name/@handle
                            item {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(216.dp)
                                            .testTag("public_profile_cover")
                                    ) {
                                        if (bgUrls.isNotEmpty() && !isBlockedEither) {
                                            val safeIdx = activeBgIndex.coerceIn(0, bgUrls.lastIndex)
                                            Crossfade(
                                                targetState = bgUrls[safeIdx],
                                                animationSpec = tween(durationMillis = 800),
                                                label = "public_bg_crossfade"
                                            ) { url ->
                                                SubcomposeAsyncImage(
                                                    model = ImageRequest.Builder(context)
                                                        .data(url)
                                                        .crossfade(true)
                                                        .build(),
                                                    contentDescription = visibleName,
                                                    contentScale = ContentScale.Crop,
                                                    loading = { TelefamLiveCoverCanvas() },
                                                    error = { TelefamLiveCoverCanvas() },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        } else {
                                            TelefamLiveCoverCanvas()
                                        }

                                        // Curved bottom cutout matching reference
                                        val bgColor = MaterialTheme.colorScheme.background
                                        Canvas(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(30.dp)
                                                .align(Alignment.BottomCenter)
                                        ) {
                                            val w = size.width
                                            val h = size.height
                                            val curve = Path().apply {
                                                moveTo(0f, h * 0.55f)
                                                quadraticTo(w * 0.45f, -h * 0.1f, w, h * 0.25f)
                                                lineTo(w, h)
                                                lineTo(0f, h)
                                                close()
                                            }
                                            drawPath(curve, color = bgColor)
                                        }

                                        if (bgUrls.size > 1 && !isBlockedEither) {
                                            Row(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(end = 18.dp, bottom = 26.dp),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                bgUrls.indices.forEach { idx ->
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

                                        // Top Back & 3-Dots Action Row
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .windowInsetsPadding(WindowInsets.statusBars)
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color.Black.copy(alpha = 0.52f),
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .minimumInteractiveComponentSize()
                                                    .clip(CircleShape)
                                                    .clickable { viewModel.popProfileNavStack() }
                                                    .testTag("public_profile_back_button")
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Lucide.ChevronLeft,
                                                        contentDescription = stringResource(R.string.contacts_back),
                                                        tint = Color.White,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                }
                                            }

                                            Box {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = Color.Black.copy(alpha = 0.52f),
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .minimumInteractiveComponentSize()
                                                        .clip(CircleShape)
                                                        .clickable { showOverflowMenu = true }
                                                        .testTag("public_profile_menu_button")
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Lucide.EllipsisVertical,
                                                            contentDescription = stringResource(R.string.profile_settings),
                                                            tint = Color.White,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }

                                                DropdownMenu(
                                                    expanded = showOverflowMenu,
                                                    onDismissRequest = { showOverflowMenu = false }
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.profile_menu_copy_link)) },
                                                        leadingIcon = {
                                                            Icon(Lucide.Copy, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            val link = profile.profileLink.ifBlank {
                                                                "https://telefam.app/@${profile.username}"
                                                            }
                                                            clipboard.setText(AnnotatedString(link))
                                                            viewModel.showProfileActionToast(
                                                                context.getString(R.string.profile_link_copied)
                                                            )
                                                        },
                                                        modifier = Modifier.testTag("menu_copy_profile_link")
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.profile_menu_nickname)) },
                                                        leadingIcon = {
                                                            Icon(Lucide.Tag, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            viewModel.openNicknameDialog()
                                                        },
                                                        modifier = Modifier.testTag("menu_set_nickname")
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = if (profile.isBlockedByViewer) {
                                                                    stringResource(R.string.profile_menu_unblock)
                                                                } else {
                                                                    stringResource(R.string.profile_menu_block)
                                                                },
                                                                color = TelefamTheme.extendedColors.brandCrimson
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = if (profile.isBlockedByViewer) Lucide.ShieldCheck else Lucide.Ban,
                                                                contentDescription = null,
                                                                tint = TelefamTheme.extendedColors.brandCrimson,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            if (profile.isBlockedByViewer) {
                                                                viewModel.confirmToggleBlock(block = false)
                                                            } else {
                                                                viewModel.openBlockConfirmDialog()
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("menu_toggle_block")
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.profile_menu_report)) },
                                                        leadingIcon = {
                                                            Icon(Lucide.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        },
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            viewModel.openReportModal()
                                                        },
                                                        modifier = Modifier.testTag("menu_report_user")
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Overlapping Avatar + Name & @username beside it
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 148.dp, start = 16.dp, end = 16.dp),
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        val initial = visibleName.trim().firstOrNull()?.uppercase() ?: "T"
                                        Box(
                                            modifier = Modifier
                                                .size(116.dp)
                                                .shadow(10.dp, CircleShape)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                                .border(4.dp, MaterialTheme.colorScheme.background, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (!profile.avatarUrl.isNullOrBlank() && !isBlockedEither) {
                                                SubcomposeAsyncImage(
                                                    model = ImageRequest.Builder(context)
                                                        .data(profile.avatarUrl)
                                                        .crossfade(true)
                                                        .build(),
                                                    contentDescription = visibleName,
                                                    contentScale = ContentScale.Crop,
                                                    loading = { PublicAvatarInitial(initial) },
                                                    error = { PublicAvatarInitial(initial) },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                PublicAvatarInitial(initial)
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(14.dp))

                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(bottom = 10.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = visibleName,
                                                    style = MaterialTheme.typography.headlineSmall.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 22.sp
                                                    ),
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f, fill = false)
                                                        .testTag("public_profile_display_name")
                                                )
                                                if (!profile.customNickname.isNullOrBlank()) {
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Icon(
                                                        imageVector = Lucide.Tag,
                                                        contentDescription = stringResource(R.string.profile_nickname_title),
                                                        tint = TelefamTheme.extendedColors.brandCrimson,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "@${profile.username}",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                                color = TelefamTheme.extendedColors.mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("public_profile_username")
                                            )
                                        }
                                    }
                                }
                            }

                            // 2. Network / Rate-limit Banner (verified real reachability only)
                            if (state.publicProfileError != TelefamBannerError.NONE) {
                                item {
                                    PublicProfileErrorBanner(
                                        error = state.publicProfileError,
                                        onRetry = { viewModel.refreshActivePublicProfileByPull() },
                                        onDismiss = viewModel::dismissPublicProfileError,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            // 3. Blocked / Unavailable Profile Gate OR Full Profile Body
                            if (isBlockedEither) {
                                item {
                                    BlockedOrUnavailableSection(
                                        profile = profile,
                                        isMutatingBlock = state.isMutatingPublicProfileBlock,
                                        onUnblock = { viewModel.confirmToggleBlock(block = false) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 32.dp)
                                    )
                                }
                            } else {
                                // Bio line
                                if (profile.bio.isNotBlank() || !profile.countryIso.isNullOrBlank()) {
                                    item {
                                        val bioDisplay = buildString {
                                            if (profile.bio.isNotBlank()) append(profile.bio)
                                            if (!profile.countryIso.isNullOrBlank()) {
                                                if (isNotEmpty()) append(" ")
                                                append(country.flagEmoji)
                                            }
                                        }
                                        Text(
                                            text = bioDisplay,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 14.5.sp,
                                                lineHeight = 20.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onBackground,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 10.dp)
                                                .testTag("public_profile_bio")
                                        )
                                    }
                                } else {
                                    item { Spacer(modifier = Modifier.height(10.dp)) }
                                }

                                // 4. Clickable 3-Column Stats Row: Followers | Following | Subscribers
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ProfileStatColumn(
                                            count = profile.followersCount,
                                            label = stringResource(R.string.profile_followers),
                                            onClick = {
                                                viewModel.openConnectionsList(
                                                    targetUserId = profile.userId,
                                                    title = visibleName,
                                                    kind = ConnectionKind.FOLLOWERS
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_stat_followers")
                                        )
                                        VerticalStatDivider()
                                        ProfileStatColumn(
                                            count = profile.followingCount,
                                            label = stringResource(R.string.profile_following),
                                            onClick = {
                                                viewModel.openConnectionsList(
                                                    targetUserId = profile.userId,
                                                    title = visibleName,
                                                    kind = ConnectionKind.FOLLOWING
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_stat_following")
                                        )
                                        VerticalStatDivider()
                                        ProfileStatColumn(
                                            count = profile.subscribersCount,
                                            label = stringResource(R.string.profile_subscribers),
                                            onClick = {
                                                viewModel.openConnectionsList(
                                                    targetUserId = profile.userId,
                                                    title = visibleName,
                                                    kind = ConnectionKind.SUBSCRIBERS
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_stat_subscribers")
                                        )
                                    }
                                }

                                // 5. Action Buttons Row: Follow / Message (Coming Soon) / Subscribe (Coming Soon)
                                item {
                                    val isMutatingFollow = profile.userId in state.mutatingFollowUserIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PublicFollowPill(
                                            profile = profile,
                                            isLoading = isMutatingFollow,
                                            enabled = !isMutatingFollow && !state.isSensitiveActionBlocked,
                                            onClick = viewModel::toggleFollowPublicProfile,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_profile_follow_button")
                                        )

                                        Surface(
                                            shape = RoundedCornerShape(24.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                                            shadowElevation = 2.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 46.dp)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(24.dp))
                                                .clickable(enabled = !state.isSensitiveActionBlocked) {
                                                    viewModel.openDirectChatFromProfile(profile.userId)
                                                }
                                                .testTag("public_profile_message_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = Lucide.MessageCircle,
                                                    contentDescription = stringResource(R.string.profile_message),
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.profile_message),
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.5.sp
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Surface(
                                            shape = RoundedCornerShape(24.dp),
                                            color = TelefamTheme.extendedColors.brandCrimson,
                                            shadowElevation = 3.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 46.dp)
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(24.dp))
                                                .clickable {
                                                    viewModel.openComingSoon(context.getString(R.string.profile_subscribe))
                                                }
                                                .testTag("public_profile_subscribe_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = Lucide.Crown,
                                                    contentDescription = stringResource(R.string.profile_subscribe),
                                                    tint = Color.White,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.profile_subscribe),
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.5.sp
                                                    ),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }

                                // 6. Tabs Row: Posts | Reels | Repost
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        PublicContentTabButton(
                                            label = stringResource(R.string.profile_tab_posts),
                                            icon = Lucide.LayoutGrid,
                                            selected = state.activePublicProfileTab == PublicProfileTab.POSTS,
                                            onClick = { viewModel.selectPublicProfileTab(PublicProfileTab.POSTS) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_tab_posts")
                                        )
                                        PublicContentTabButton(
                                            label = stringResource(R.string.profile_tab_reels),
                                            icon = Lucide.Clapperboard,
                                            selected = state.activePublicProfileTab == PublicProfileTab.REELS,
                                            onClick = { viewModel.selectPublicProfileTab(PublicProfileTab.REELS) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_tab_reels")
                                        )
                                        PublicContentTabButton(
                                            label = stringResource(R.string.profile_tab_repost),
                                            icon = Lucide.Repeat2,
                                            selected = state.activePublicProfileTab == PublicProfileTab.REPOST,
                                            onClick = { viewModel.selectPublicProfileTab(PublicProfileTab.REPOST) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("public_tab_repost")
                                        )
                                    }
                                }

                                // 7. Coming Soon 3D Clapperboard Content Section matching reference
                                item {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.img_posts_coming_soon_3d_1797226678443),
                                            contentDescription = stringResource(R.string.profile_posts_reels_repost),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(164.dp)
                                                .clip(RoundedCornerShape(28.dp))
                                        )
                                        Spacer(modifier = Modifier.height(14.dp))
                                        Text(
                                            text = stringResource(R.string.profile_posts_reels_repost),
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 23.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onBackground,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Surface(
                                            shape = RoundedCornerShape(24.dp),
                                            color = TelefamTheme.extendedColors.brandCrimson,
                                            modifier = Modifier
                                                .clickable {
                                                    val tabTitle = when (state.activePublicProfileTab) {
                                                        PublicProfileTab.POSTS -> context.getString(R.string.profile_tab_posts)
                                                        PublicProfileTab.REELS -> context.getString(R.string.profile_tab_reels)
                                                        PublicProfileTab.REPOST -> context.getString(R.string.profile_tab_repost)
                                                    }
                                                    viewModel.openComingSoon(tabTitle)
                                                }
                                                .testTag("public_profile_coming_soon_pill")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.coming_soon),
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 19.sp
                                                ),
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 28.dp, vertical = 9.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = stringResource(R.string.profile_coming_soon_tagline),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TelefamTheme.extendedColors.mutedText,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Row(
                                            modifier = Modifier.widthIn(max = 220.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            HorizontalDivider(
                                                modifier = Modifier.weight(1f),
                                                color = TelefamTheme.extendedColors.cardBorder
                                            )
                                            Icon(
                                                imageVector = Lucide.Heart,
                                                contentDescription = null,
                                                tint = TelefamTheme.extendedColors.brandCrimson,
                                                modifier = Modifier
                                                    .padding(horizontal = 10.dp)
                                                    .size(16.dp)
                                            )
                                            HorizontalDivider(
                                                modifier = Modifier.weight(1f),
                                                color = TelefamTheme.extendedColors.cardBorder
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
    }

    // Viewer-Only Private Nickname Modal
    if (state.showNicknameDialog && profile != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissNicknameDialog,
            title = {
                Text(
                    text = stringResource(R.string.profile_nickname_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.nicknameDraft,
                        onValueChange = viewModel::updateNicknameDraft,
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.profile_nickname_hint)) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("nickname_input_field")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.saveNickname(clear = false) },
                    enabled = !state.isSavingNickname,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelefamTheme.extendedColors.brandCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("nickname_save_button")
                ) {
                    if (state.isSavingNickname) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text(stringResource(R.string.profile_save))
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!profile.customNickname.isNullOrBlank()) {
                        TextButton(
                            onClick = { viewModel.saveNickname(clear = true) },
                            enabled = !state.isSavingNickname,
                            modifier = Modifier.testTag("nickname_clear_button")
                        ) {
                            Text(
                                text = stringResource(R.string.profile_nickname_clear),
                                color = TelefamTheme.extendedColors.brandCrimson
                            )
                        }
                    }
                    TextButton(
                        onClick = viewModel::dismissNicknameDialog,
                        enabled = !state.isSavingNickname
                    ) {
                        Text(stringResource(R.string.profile_cancel))
                    }
                }
            }
        )
    }

    // Block Confirmation Dialog
    if (state.showBlockConfirmDialog && profile != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissBlockConfirmDialog,
            icon = {
                Icon(
                    imageVector = Lucide.Ban,
                    contentDescription = null,
                    tint = TelefamTheme.extendedColors.brandCrimson
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.profile_block_confirm_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
            },
            text = {
                Text(
                    text = "@${profile.username}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TelefamTheme.extendedColors.mutedText
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmToggleBlock(block = true) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelefamTheme.extendedColors.brandCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("confirm_block_button")
                ) {
                    Text(stringResource(R.string.profile_block_action))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissBlockConfirmDialog) {
                    Text(stringResource(R.string.profile_cancel))
                }
            }
        )
    }

    // Multi-Step Report Sheet (1: Reason -> 2: Details & Block -> 3: Review -> 4: Success)
    if (state.showReportModal && profile != null) {
        PublicProfileReportSheet(
            state = state,
            targetUsername = profile.username,
            viewModel = viewModel
        )
    }
}

@Composable
private fun PublicAvatarInitial(initial: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TelefamTheme.extendedColors.brandCrimson),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = Color.White
        )
    }
}

@Composable
private fun VerticalStatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(34.dp)
            .background(TelefamTheme.extendedColors.cardBorder)
    )
}

@Composable
private fun ProfileStatColumn(
    count: Long,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Text(
            text = ProfileFormatters.formatCompactCount(count),
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = TelefamTheme.extendedColors.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PublicFollowPill(
    profile: CachedPublicProfileEntity,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (label, icon, bg, fg, border) = when {
        profile.isFriend || (profile.iFollow && profile.followsMe) -> FollowPillVisual(
            stringResource(R.string.contacts_friends_btn),
            Lucide.UserCheck,
            TelefamTheme.extendedColors.verifiedBadge,
            Color.White,
            null
        )
        !profile.iFollow && profile.followsMe -> FollowPillVisual(
            stringResource(R.string.contacts_follow_back),
            Lucide.UserPlus,
            TelefamTheme.extendedColors.brandCrimson,
            Color.White,
            null
        )
        profile.iFollow -> FollowPillVisual(
            stringResource(R.string.contacts_following_btn),
            Lucide.UserCheck,
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.onSurface,
            BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
        )
        else -> FollowPillVisual(
            stringResource(R.string.contacts_follow),
            Lucide.UserPlus,
            TelefamTheme.extendedColors.brandCrimson,
            Color.White,
            null
        )
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bg,
        border = border,
        shadowElevation = if (border == null) 3.dp else 1.dp,
        modifier = modifier
            .heightIn(min = 46.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = fg)
            } else {
                Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(17.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class FollowPillVisual(
    val label: String,
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
    val border: BorderStroke?
)

@Composable
private fun PublicContentTabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = if (selected) TelefamTheme.extendedColors.brandCrimson else MaterialTheme.colorScheme.surface,
            border = if (selected) null else BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
            shadowElevation = if (selected) 2.dp else 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 42.dp)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(22.dp))
                .clickable(onClick = onClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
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
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    ),
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) TelefamTheme.extendedColors.brandCrimson else Color.Transparent)
        )
    }
}

@Composable
private fun BlockedOrUnavailableSection(
    profile: CachedPublicProfileEntity,
    isMutatingBlock: Boolean,
    onUnblock: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier.testTag("public_profile_blocked_state")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = TelefamTheme.extendedColors.brandTint,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (profile.isBlockedByViewer) Lucide.Ban else Lucide.ShieldAlert,
                        contentDescription = null,
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = if (profile.isBlockedByViewer) {
                    stringResource(R.string.profile_blocked_by_you)
                } else {
                    stringResource(R.string.profile_unavailable)
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (profile.isBlockedByViewer) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onUnblock,
                    enabled = !isMutatingBlock,
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelefamTheme.extendedColors.brandCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("public_profile_unblock_button")
                ) {
                    if (isMutatingBlock) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(Lucide.ShieldCheck, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.profile_menu_unblock))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PublicProfileReportSheet(
    state: TelefamUiState,
    targetUsername: String,
    viewModel: TelefamViewModel
) {
    val reasonLabels = listOf(
        "SPAM" to stringResource(R.string.report_reason_spam),
        "HARASSMENT" to stringResource(R.string.report_reason_harassment),
        "IMPERSONATION" to stringResource(R.string.report_reason_impersonation),
        "INAPPROPRIATE_CONTENT" to stringResource(R.string.report_reason_inappropriate),
        "SCAM_OR_FRAUD" to stringResource(R.string.report_reason_scam),
        "OTHER" to stringResource(R.string.report_reason_other)
    )

    ModalBottomSheet(
        onDismissRequest = viewModel::dismissReportModal,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("report_modal_step_${state.reportStep}"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.reportStep in 2..3) {
                        IconButton(
                            onClick = viewModel::previousReportStep,
                            enabled = !state.isSubmittingReport,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Lucide.ArrowLeft, contentDescription = stringResource(R.string.contacts_back))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = stringResource(R.string.report_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
                if (state.reportStep in 1..3) {
                    Text(
                        text = "${state.reportStep}/3",
                        style = MaterialTheme.typography.labelLarge,
                        color = TelefamTheme.extendedColors.brandCrimson
                    )
                }
            }

            if (state.reportStep in 1..3) {
                LinearProgressIndicator(
                    progress = { state.reportStep / 3f },
                    color = TelefamTheme.extendedColors.brandCrimson,
                    trackColor = TelefamTheme.extendedColors.cardBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }

            if (state.reportError != TelefamBannerError.NONE) {
                val errRes = when (state.reportError) {
                    TelefamBannerError.NO_INTERNET -> R.string.error_no_internet
                    TelefamBannerError.RATE_LIMITED -> R.string.error_rate_limited
                    else -> R.string.error_generic
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TelefamTheme.extendedColors.brandTint,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (state.reportError == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.ShieldAlert,
                            contentDescription = null,
                            tint = TelefamTheme.extendedColors.brandCrimson,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(errRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = TelefamTheme.extendedColors.brandCrimson
                        )
                    }
                }
            }

            when (state.reportStep) {
                1 -> {
                    Text(
                        text = stringResource(R.string.report_step_reason),
                        style = MaterialTheme.typography.titleSmall,
                        color = TelefamTheme.extendedColors.mutedText
                    )
                    reasonLabels.forEach { (code, label) ->
                        val selected = state.reportReason == code
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) TelefamTheme.extendedColors.brandTint else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (selected) TelefamTheme.extendedColors.brandCrimson else TelefamTheme.extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { viewModel.selectReportReason(code) }
                                .testTag("report_reason_$code")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        tint = TelefamTheme.extendedColors.brandCrimson,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = viewModel::advanceReportStep,
                        enabled = state.reportReason.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TelefamTheme.extendedColors.brandCrimson,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("report_next_step1")
                    ) {
                        Text(stringResource(R.string.report_next))
                    }
                }

                2 -> {
                    Text(
                        text = stringResource(R.string.report_step_details),
                        style = MaterialTheme.typography.titleSmall,
                        color = TelefamTheme.extendedColors.mutedText
                    )
                    OutlinedTextField(
                        value = state.reportDetails,
                        onValueChange = viewModel::updateReportDetails,
                        minLines = 3,
                        maxLines = 5,
                        placeholder = { Text(stringResource(R.string.report_details_hint)) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("report_details_input")
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.toggleReportAlsoBlock(!state.reportAlsoBlock) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.report_also_block),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Switch(
                            checked = state.reportAlsoBlock,
                            onCheckedChange = viewModel::toggleReportAlsoBlock
                        )
                    }
                    Button(
                        onClick = viewModel::advanceReportStep,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TelefamTheme.extendedColors.brandCrimson,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("report_next_step2")
                    ) {
                        Text(stringResource(R.string.report_next))
                    }
                }

                3 -> {
                    val chosenReasonLabel = reasonLabels.firstOrNull { it.first == state.reportReason }?.second ?: state.reportReason
                    Text(
                        text = stringResource(R.string.report_step_review),
                        style = MaterialTheme.typography.titleSmall,
                        color = TelefamTheme.extendedColors.mutedText
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = "@$targetUsername", fontWeight = FontWeight.Bold)
                            Text(text = chosenReasonLabel, color = TelefamTheme.extendedColors.brandCrimson, fontWeight = FontWeight.SemiBold)
                            if (state.reportDetails.isNotBlank()) {
                                Text(text = state.reportDetails, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (state.reportAlsoBlock) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Lucide.Ban, contentDescription = null, tint = TelefamTheme.extendedColors.brandCrimson, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(text = stringResource(R.string.report_also_block), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    Button(
                        onClick = viewModel::submitReport,
                        enabled = !state.isSubmittingReport,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TelefamTheme.extendedColors.brandCrimson,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("report_submit_button")
                    ) {
                        if (state.isSubmittingReport) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Text(stringResource(R.string.report_submit))
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = TelefamTheme.extendedColors.verifiedBadge.copy(alpha = 0.14f),
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = stringResource(R.string.report_submitted),
                                    tint = TelefamTheme.extendedColors.verifiedBadge,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.report_submitted),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        state.reportReferenceId?.takeIf { it.isNotBlank() }?.let { refId ->
                            Text(
                                text = "#${refId.take(10)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TelefamTheme.extendedColors.mutedText
                            )
                        }
                        Button(
                            onClick = viewModel::dismissReportModal,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TelefamTheme.extendedColors.brandCrimson,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("report_done_button")
                        ) {
                            Text(stringResource(R.string.report_done))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicProfileErrorBanner(
    error: TelefamBannerError,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val message = when (error) {
        TelefamBannerError.NO_INTERNET -> stringResource(R.string.error_no_internet)
        TelefamBannerError.RATE_LIMITED -> stringResource(R.string.error_rate_limited)
        else -> stringResource(R.string.error_generic)
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TelefamTheme.extendedColors.brandTint,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.brandCrimson.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (error == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.ShieldAlert,
                contentDescription = message,
                tint = TelefamTheme.extendedColors.brandCrimson,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (error == TelefamBannerError.NO_INTERNET) {
                IconButton(onClick = onRetry, modifier = Modifier.size(34.dp)) {
                    Icon(Lucide.RefreshCw, contentDescription = stringResource(R.string.profile_retry), tint = TelefamTheme.extendedColors.brandCrimson, modifier = Modifier.size(16.dp))
                }
            } else {
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(Lucide.X, contentDescription = stringResource(R.string.profile_cancel), tint = TelefamTheme.extendedColors.brandCrimson, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PublicProfileMissingOrOfflineState(
    error: TelefamBannerError,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Lucide.ArrowLeft, contentDescription = stringResource(R.string.contacts_back))
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape,
                    color = TelefamTheme.extendedColors.brandTint,
                    modifier = Modifier.size(58.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (error == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.UserX,
                            contentDescription = null,
                            tint = TelefamTheme.extendedColors.brandCrimson,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = when (error) {
                        TelefamBannerError.NO_INTERNET -> stringResource(R.string.error_no_internet)
                        TelefamBannerError.RATE_LIMITED -> stringResource(R.string.error_rate_limited)
                        else -> stringResource(R.string.profile_unavailable)
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelefamTheme.extendedColors.brandCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.profile_retry))
                }
            }
        }
    }
}

@Composable
private fun PublicProfileSkeleton(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "profile_skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "profile_skeleton_alpha"
    )
    val shimmer = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(shimmer)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(16.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Lucide.ChevronLeft, contentDescription = stringResource(R.string.contacts_back), tint = Color.White)
                }
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(shimmer)
                )
            }
        }
    }
}
