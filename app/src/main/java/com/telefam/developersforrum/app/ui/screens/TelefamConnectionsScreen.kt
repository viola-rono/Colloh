package com.telefam.developersforrum.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.ProfileFormatters
import com.telefam.developersforrum.app.data.local.CachedConnectionEntity
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ConnectionKind
import com.telefam.developersforrum.app.ui.viewmodel.ProfileStackRoute
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamConnectionsScreen(
    route: ProfileStackRoute.ConnectionsList,
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler {
        viewModel.popProfileNavStack()
    }

    val items = state.displayedConnections
    val listState = rememberLazyListState()
    val ownerUserId = state.session?.userId

    val shouldLoadMore by remember(items.size, state.connectionsHasMore, state.isConnectionsLoadingMore) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.connectionsHasMore &&
                !state.isConnectionsLoadingMore &&
                items.isNotEmpty() &&
                lastVisible >= items.size - 4
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            viewModel.loadNextConnectionsPage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp)
                    .testTag("connections_screen_${route.targetUserId}")
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { viewModel.popProfileNavStack() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("connections_back_button")
                    ) {
                        Icon(
                            imageVector = Lucide.ArrowLeft,
                            contentDescription = stringResource(R.string.contacts_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = route.title.ifBlank { stringResource(R.string.nav_profile) },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Kind Tabs: Followers | Following | Subscribers
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConnectionKindChip(
                        label = stringResource(R.string.profile_followers),
                        selected = state.connectionsKind == ConnectionKind.FOLLOWERS,
                        onClick = { viewModel.selectConnectionsKind(ConnectionKind.FOLLOWERS) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("connections_tab_followers")
                    )
                    ConnectionKindChip(
                        label = stringResource(R.string.profile_following),
                        selected = state.connectionsKind == ConnectionKind.FOLLOWING,
                        onClick = { viewModel.selectConnectionsKind(ConnectionKind.FOLLOWING) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("connections_tab_following")
                    )
                    ConnectionKindChip(
                        label = stringResource(R.string.profile_subscribers),
                        selected = state.connectionsKind == ConnectionKind.SUBSCRIBERS,
                        onClick = { viewModel.selectConnectionsKind(ConnectionKind.SUBSCRIBERS) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("connections_tab_subscribers")
                    )
                }

                // Search Bar
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(46.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Lucide.Search,
                            contentDescription = stringResource(R.string.connections_search_hint),
                            tint = TelefamTheme.extendedColors.mutedText,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (state.connectionsSearchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.connections_search_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TelefamTheme.extendedColors.mutedText
                                )
                            }
                            BasicTextField(
                                value = state.connectionsSearchQuery,
                                onValueChange = viewModel::updateConnectionsSearchQuery,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(TelefamTheme.extendedColors.brandCrimson),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("connections_search_input")
                            )
                        }
                        if (state.connectionsSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { viewModel.updateConnectionsSearchQuery("") },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Lucide.X,
                                    contentDescription = stringResource(R.string.profile_cancel),
                                    tint = TelefamTheme.extendedColors.mutedText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                if (state.connectionsError != TelefamBannerError.NONE && items.isNotEmpty()) {
                    ConnectionsStatusBanner(
                        error = state.connectionsError,
                        onRetry = viewModel::refreshConnectionsByPull,
                        onDismiss = viewModel::dismissConnectionsError,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                PullToRefreshBox(
                    isRefreshing = state.isConnectionsRefreshing,
                    onRefresh = { viewModel.refreshConnectionsByPull() },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when {
                        state.isConnectionsLoading && items.isEmpty() -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(6) { ConnectionSkeletonRow() }
                            }
                        }

                        items.isEmpty() && state.connectionsError == TelefamBannerError.NO_INTERNET -> {
                            ConnectionsEmptyState(
                                icon = Lucide.WifiOff,
                                message = stringResource(R.string.error_no_internet),
                                onRetry = viewModel::refreshConnectionsByPull
                            )
                        }

                        items.isEmpty() -> {
                            ConnectionsEmptyState(
                                icon = Lucide.Users,
                                message = if (state.connectionsError == TelefamBannerError.RATE_LIMITED) {
                                    stringResource(R.string.error_rate_limited)
                                } else {
                                    stringResource(R.string.connections_empty)
                                },
                                onRetry = viewModel::refreshConnectionsByPull
                            )
                        }

                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("connections_list"),
                                contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(items, key = { it.peerUserId }) { item ->
                                    ConnectionUserRow(
                                        item = item,
                                        isOwnerSelf = item.peerUserId == ownerUserId,
                                        isMutating = item.peerUserId in state.mutatingFollowUserIds,
                                        actionDisabled = state.isSensitiveActionBlocked,
                                        onOpenProfile = { viewModel.openUserProfile(item.peerUserId) },
                                        onToggleFollow = { viewModel.toggleFollowConnectionItem(item) }
                                    )
                                }
                                if (state.isConnectionsLoadingMore) {
                                    item(key = "connections_loading_more") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(22.dp),
                                                strokeWidth = 2.5.dp,
                                                color = TelefamTheme.extendedColors.brandCrimson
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
}

@Composable
private fun ConnectionKindChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) TelefamTheme.extendedColors.brandCrimson else MaterialTheme.colorScheme.surfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .heightIn(min = 40.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 13.sp
                ),
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ConnectionUserRow(
    item: CachedConnectionEntity,
    isOwnerSelf: Boolean,
    isMutating: Boolean,
    actionDisabled: Boolean,
    onOpenProfile: () -> Unit,
    onToggleFollow: () -> Unit
) {
    val context = LocalContext.current
    val visibleName = ProfileFormatters.resolveVisibleDisplayName(item.displayName, item.customNickname)
    val initial = visibleName.trim().firstOrNull()?.uppercase() ?: "T"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenProfile)
            .padding(vertical = 4.dp)
            .testTag("connection_row_${item.peerUserId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!item.avatarUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.avatarUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = visibleName,
                contentScale = ContentScale.Crop,
                loading = { ConnectionInitialAvatar(initial) },
                error = { ConnectionInitialAvatar(initial) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
            )
        } else {
            ConnectionInitialAvatar(initial)
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = visibleName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!item.customNickname.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Icon(
                        imageVector = Lucide.Tag,
                        contentDescription = stringResource(R.string.profile_nickname_title),
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "@${item.username}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = TelefamTheme.extendedColors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!isOwnerSelf) {
            Spacer(modifier = Modifier.width(10.dp))
            val (btnLabel, btnIcon, bg, fg, border) = when {
                item.isFriend || (item.iFollow && item.followsMe) -> ConnectionFollowVisual(
                    stringResource(R.string.contacts_friends_btn),
                    Lucide.UserCheck,
                    TelefamTheme.extendedColors.verifiedBadge,
                    Color.White,
                    null
                )
                !item.iFollow && item.followsMe -> ConnectionFollowVisual(
                    stringResource(R.string.contacts_follow_back),
                    Lucide.UserPlus,
                    TelefamTheme.extendedColors.brandCrimson,
                    Color.White,
                    null
                )
                item.iFollow -> ConnectionFollowVisual(
                    stringResource(R.string.contacts_following_btn),
                    Lucide.UserCheck,
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurface,
                    BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
                )
                else -> ConnectionFollowVisual(
                    stringResource(R.string.contacts_follow),
                    Lucide.UserPlus,
                    TelefamTheme.extendedColors.brandCrimson,
                    Color.White,
                    null
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = bg,
                border = border,
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !actionDisabled && !isMutating, onClick = onToggleFollow)
                    .testTag("connection_follow_btn_${item.peerUserId}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isMutating) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = fg)
                    } else {
                        Icon(imageVector = btnIcon, contentDescription = btnLabel, tint = fg, modifier = Modifier.size(15.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = btnLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                        color = fg,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private data class ConnectionFollowVisual(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val bg: Color,
    val fg: Color,
    val border: BorderStroke?
)

@Composable
private fun ConnectionInitialAvatar(initial: String) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(TelefamTheme.extendedColors.brandCrimson),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
            color = Color.White
        )
    }
}

@Composable
private fun ConnectionSkeletonRow() {
    val transition = rememberInfiniteTransition(label = "conn_skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "conn_alpha"
    )
    val shimmer = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(shimmer))
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Box(modifier = Modifier.fillMaxWidth(0.55f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(shimmer))
            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.fillMaxWidth(0.35f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(shimmer))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Box(modifier = Modifier.width(90.dp).height(36.dp).clip(RoundedCornerShape(10.dp)).background(shimmer))
    }
}

@Composable
private fun ConnectionsStatusBanner(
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
private fun ConnectionsEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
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
                        imageVector = icon,
                        contentDescription = message,
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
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
