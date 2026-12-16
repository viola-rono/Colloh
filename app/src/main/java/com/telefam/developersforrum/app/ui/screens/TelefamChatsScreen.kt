package com.telefam.developersforrum.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.telefam.developersforrum.app.data.ChatConversationItem
import com.telefam.developersforrum.app.ui.components.TelefamLogoEmblem
import com.telefam.developersforrum.app.ui.components.TelefamWordmark
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ChatUiState
import com.telefam.developersforrum.app.ui.viewmodel.ChatsFilterTab
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamChatController
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamChatsScreen(
    chatState: ChatUiState,
    currentUserId: String,
    viewModel: TelefamViewModel,
    controller: TelefamChatController,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val purple = TelefamTheme.extendedColors.chatPurple

    // Lazy pagination trigger near bottom
    val shouldLoadMore by remember(chatState.conversations.size, chatState.chatsHasMore, chatState.isChatsLoadingMore) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            chatState.chatsHasMore &&
                !chatState.isChatsLoadingMore &&
                chatState.conversations.isNotEmpty() &&
                lastVisible >= chatState.conversations.size - 4
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            controller.loadMoreChats()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("chats_screen")
    ) {
        // Header matching Reference Image 1
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.statusBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelefamLogoEmblem(size = 38.dp, cornerRadius = 11.dp)
            Spacer(modifier = Modifier.width(10.dp))
            TelefamWordmark(fontSize = 24.sp, modifier = Modifier.weight(1f))

            ChatHeaderIconCircle(
                icon = Lucide.KeyRound,
                contentDescription = stringResource(R.string.chats_menu_backup),
                tint = purple,
                onClick = controller::openE2eeBackupSheet,
                modifier = Modifier.testTag("chats_backup_button")
            )
            Spacer(modifier = Modifier.width(8.dp))
            ChatHeaderIconCircle(
                icon = Lucide.Search,
                contentDescription = stringResource(R.string.chats_search_hint),
                tint = MaterialTheme.colorScheme.onSurface,
                onClick = controller::toggleChatsSearchBar,
                modifier = Modifier.testTag("chats_search_button")
            )
            Spacer(modifier = Modifier.width(8.dp))
            ChatHeaderIconCircle(
                icon = Lucide.Settings,
                contentDescription = stringResource(R.string.profile_settings),
                tint = MaterialTheme.colorScheme.onSurface,
                onClick = { viewModel.openComingSoon("Settings") },
                modifier = Modifier.testTag("chats_settings_button")
            )
        }

        Text(
            text = stringResource(R.string.chats_title),
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        AnimatedVisibility(visible = chatState.showChatsSearchBar) {
            OutlinedTextField(
                value = chatState.chatsSearchQuery,
                onValueChange = controller::updateChatsSearchQuery,
                placeholder = { Text(stringResource(R.string.chats_search_hint)) },
                leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (chatState.chatsSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { controller.updateChatsSearchQuery("") }) {
                            Icon(Lucide.X, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = purple,
                    cursorColor = purple
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("chats_search_input")
            )
        }

        // Filter Capsules: All (Purple), Groups (Coming Soon), Channels (Coming Soon)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                ChatsFilterPill(
                    label = stringResource(R.string.chats_all),
                    icon = Lucide.MessageCircle,
                    selected = chatState.chatsFilterTab == ChatsFilterTab.ALL,
                    onClick = { controller.selectChatsFilter(ChatsFilterTab.ALL) },
                    modifier = Modifier.testTag("chats_tab_all")
                )
            }
            item {
                ChatsFilterPill(
                    label = stringResource(R.string.chats_groups),
                    icon = Lucide.Users,
                    selected = false,
                    onClick = { viewModel.openComingSoon("Groups") },
                    modifier = Modifier.testTag("chats_tab_groups")
                )
            }
            item {
                ChatsFilterPill(
                    label = stringResource(R.string.chats_channels),
                    icon = Lucide.Megaphone,
                    selected = false,
                    onClick = { viewModel.openComingSoon("Channels") },
                    modifier = Modifier.testTag("chats_tab_channels")
                )
            }
        }

        if (chatState.chatsBannerError != TelefamBannerError.NONE) {
            ChatsErrorBanner(
                error = chatState.chatsBannerError,
                onRetry = { controller.refreshChats(isPullToRefresh = false) },
                onDismiss = controller::dismissChatsError,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        PullToRefreshBox(
            isRefreshing = chatState.isChatsRefreshing,
            onRefresh = { controller.refreshChats(isPullToRefresh = true) },
            modifier = Modifier.fillMaxSize()
        ) {
            when {
                chatState.isChatsInitialLoading && chatState.conversations.isEmpty() -> {
                    ChatsSkeletonList(modifier = Modifier.testTag("chats_skeleton"))
                }
                chatState.conversations.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = CircleShape,
                                color = TelefamTheme.extendedColors.chatPurpleTint,
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Lucide.MessageCircle,
                                        contentDescription = null,
                                        tint = purple,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.chats_empty),
                                style = MaterialTheme.typography.titleMedium,
                                color = TelefamTheme.extendedColors.mutedText
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(
                            items = chatState.conversations,
                            key = { it.conversationId }
                        ) { conv ->
                            SlimConversationRow(
                                item = conv,
                                currentUserId = currentUserId,
                                onClick = { controller.openConversation(conv) },
                                modifier = Modifier.testTag("chat_row_${conv.conversationId}")
                            )
                        }
                        if (chatState.isChatsLoadingMore) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        color = purple,
                                        strokeWidth = 2.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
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
private fun ChatHeaderIconCircle(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .size(42.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun ChatsFilterPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (selected) purple else MaterialTheme.colorScheme.surfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SlimConversationRow(
    item: ChatConversationItem,
    currentUserId: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple
    val initial = item.visibleName.trim().firstOrNull()?.uppercase() ?: "T"
    val isFromMe = item.lastMessageSenderId == currentUserId

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(52.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(TelefamTheme.extendedColors.chatPurpleTint),
                    contentAlignment = Alignment.Center
                ) {
                    if (!item.peerAvatarUrl.isNullOrBlank()) {
                        SubcomposeAsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(item.peerAvatarUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = item.visibleName,
                            contentScale = ContentScale.Crop,
                            loading = {
                                Text(initial, color = purple, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            },
                            error = {
                                Text(initial, color = purple, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(initial, color = purple, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                }
                if (item.peerIsOnline) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(TelefamTheme.extendedColors.onlineGreen)
                            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.visibleName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.isMuted) {
                        Icon(
                            imageVector = Lucide.BellOff,
                            contentDescription = null,
                            tint = TelefamTheme.extendedColors.mutedText,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .size(13.dp)
                        )
                    }
                    if (item.lastMessageAtEpochMs > 0L) {
                        Text(
                            text = formatChatTimestamp(item.lastMessageAtEpochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.unreadCount > 0) purple else TelefamTheme.extendedColors.mutedText
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isFromMe) {
                        val statusIcon = when {
                            item.lastMessageQueued -> Lucide.Clock
                            item.lastMessageRead -> Lucide.CheckCheck
                            else -> Lucide.Check
                        }
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = if (item.lastMessageRead) purple else TelefamTheme.extendedColors.mutedText,
                            modifier = Modifier
                                .padding(end = 5.dp)
                                .size(14.dp)
                        )
                    } else if (item.lastMessageViewOnce) {
                        Icon(
                            imageVector = Lucide.CircleDot,
                            contentDescription = null,
                            tint = purple,
                            modifier = Modifier
                                .padding(end = 5.dp)
                                .size(13.dp)
                        )
                    }

                    Text(
                        text = item.lastSnippet.ifBlank { "@${item.peerUsername}" },
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        color = TelefamTheme.extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (item.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                                .clip(CircleShape)
                                .background(purple)
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                ),
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 80.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = TelefamTheme.extendedColors.cardBorder.copy(alpha = 0.65f)
        )
    }
}

@Composable
private fun ChatsSkeletonList(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "chats_skel")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(tween(820, easing = LinearEasing), RepeatMode.Reverse),
        label = "chats_skel_alpha"
    )
    val shimmer = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)

    Column(modifier = modifier.fillMaxSize()) {
        repeat(7) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(shimmer)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(shimmer)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmer)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatsErrorBanner(
    error: TelefamBannerError,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val msg = when (error) {
        TelefamBannerError.NO_INTERNET -> stringResource(R.string.error_no_internet)
        TelefamBannerError.RATE_LIMITED -> stringResource(R.string.error_rate_limited)
        else -> stringResource(R.string.error_generic)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = TelefamTheme.extendedColors.chatPurpleTint,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.chatPurple.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (error == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.TriangleAlert,
                contentDescription = null,
                tint = TelefamTheme.extendedColors.chatPurple,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.profile_retry), color = TelefamTheme.extendedColors.chatPurple)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Lucide.X, contentDescription = null, modifier = Modifier.size(15.dp))
            }
        }
    }
}

fun formatChatTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val nowCal = Calendar.getInstance()
    val msgCal = Calendar.getInstance().apply { timeInMillis = epochMs }
    val sameDay = nowCal.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR) &&
        nowCal.get(Calendar.DAY_OF_YEAR) == msgCal.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "h:mm a" else "MMM d"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMs))
}
