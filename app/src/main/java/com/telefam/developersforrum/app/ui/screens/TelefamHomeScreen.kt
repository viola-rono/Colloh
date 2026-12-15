package com.telefam.developersforrum.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.ui.components.TelefamLogoEmblem
import com.telefam.developersforrum.app.ui.components.TelefamWordmark
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.HomeTab
import com.telefam.developersforrum.app.ui.viewmodel.ProfileStackRoute
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import java.io.File

private data class LockedStorySlot(val id: String, val label: String)
private data class LockedPostSlot(val id: String)

private val lockedStories = listOf(
    LockedStorySlot("s1", "My Story"),
    LockedStorySlot("s2", "Dev Hub"),
    LockedStorySlot("s3", "Mobile"),
    LockedStorySlot("s4", "Security")
)

private val lockedFeedSlots = listOf(
    LockedPostSlot("p1"),
    LockedPostSlot("p2"),
    LockedPostSlot("p3")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamHomeScreen(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    if (state.activeTab != HomeTab.HOME) {
        BackHandler { viewModel.selectTab(HomeTab.HOME) }
    }

    val session = state.session
    val navAvatarModel: Any? = remember(session?.localAvatarPath, session?.avatarUrl) {
        val local = session?.localAvatarPath?.let { File(it) }?.takeIf { it.exists() }
        local ?: session?.avatarUrl?.takeIf { it.isNotBlank() }
    }

    val chatState by viewModel.chatState.collectAsStateWithLifecycle()

    if (chatState.activeConversationId != null && chatState.activeConversation != null) {
        TelefamConversationScreen(
            chatState = chatState,
            currentUserId = session?.userId.orEmpty(),
            viewModel = viewModel,
            controller = viewModel.chatController,
            modifier = modifier
        )
        ComingSoonModalIfActive(
            title = state.activeComingSoonTitle,
            onDismiss = viewModel::dismissComingSoon
        )
        return
    }

    val topProfileRoute = state.profileNavStack.lastOrNull()
    if (topProfileRoute != null) {
        when (topProfileRoute) {
            is ProfileStackRoute.PublicProfile -> {
                TelefamUserProfileScreen(
                    state = state,
                    viewModel = viewModel,
                    modifier = modifier
                )
            }
            is ProfileStackRoute.ConnectionsList -> {
                TelefamConnectionsScreen(
                    route = topProfileRoute,
                    state = state,
                    viewModel = viewModel,
                    modifier = modifier
                )
            }
        }
        ComingSoonModalIfActive(
            title = state.activeComingSoonTitle,
            onDismiss = viewModel::dismissComingSoon
        )
        return
    }

    if (state.showContactsScreen) {
        TelefamContactsScreen(
            state = state,
            viewModel = viewModel,
            modifier = modifier
        )
        ComingSoonModalIfActive(
            title = state.activeComingSoonTitle,
            onDismiss = viewModel::dismissComingSoon
        )
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (state.activeTab == HomeTab.PROFILE) {
                WindowInsets(0.dp)
            } else {
                WindowInsets.safeDrawing
            },
            topBar = {
                if (state.activeTab != HomeTab.PROFILE && state.activeTab != HomeTab.CHATS) {
                    TelefamHomeTopBar(
                        onSearchClick = { viewModel.openComingSoon("Search") },
                        onNotificationsClick = { viewModel.openComingSoon("Notifications") },
                        onContactsClick = { viewModel.openContacts() }
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    TelefamBottomBar(
                        activeTab = state.activeTab,
                        avatarModel = navAvatarModel,
                        chatsUnreadCount = chatState.totalUnreadCount,
                        onSelectTab = viewModel::selectTab
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    TelefamNavRail(
                        activeTab = state.activeTab,
                        avatarModel = navAvatarModel,
                        chatsUnreadCount = chatState.totalUnreadCount,
                        onSelectTab = viewModel::selectTab
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                    ) {
                        if (state.isSensitiveActionBlocked) {
                            IntegrityWarningBanner(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }

                        when (state.activeTab) {
                            HomeTab.HOME -> HomeLockedFeed(
                                onOpenComingSoon = viewModel::openComingSoon
                            )
                            HomeTab.REELS -> LockedTabPlaceholder(
                                icon = Lucide.Clapperboard,
                                title = stringResource(R.string.nav_reels),
                                modifier = Modifier.testTag("reels_coming_soon")
                            )
                            HomeTab.POST -> LockedTabPlaceholder(
                                icon = Lucide.Plus,
                                title = stringResource(R.string.nav_post),
                                modifier = Modifier.testTag("post_coming_soon")
                            )
                            HomeTab.CHATS -> TelefamChatsScreen(
                                chatState = chatState,
                                currentUserId = session?.userId.orEmpty(),
                                viewModel = viewModel,
                                controller = viewModel.chatController
                            )
                            HomeTab.PROFILE -> TelefamOwnerProfileScreen(
                                state = state,
                                viewModel = viewModel
                            )
                        }
                    }
                }
            }
        }
    }

    ComingSoonModalIfActive(
        title = state.activeComingSoonTitle,
        onDismiss = viewModel::dismissComingSoon
    )

    if (state.showPhoneStepUpModal) {
        TelefamPhoneStepUpModal(
            state = state,
            viewModel = viewModel,
            onDismiss = viewModel::dismissPhoneStepUpModal
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComingSoonModalIfActive(
    title: String?,
    onDismiss: () -> Unit
) {
    title ?: return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = TelefamTheme.extendedColors.brandTint,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Lucide.Lock,
                        contentDescription = stringResource(R.string.coming_soon),
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            ComingSoonBadge()
        }
    }
}

@Composable
private fun TelefamHomeTopBar(
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    onContactsClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TelefamLogoEmblem(size = 40.dp, cornerRadius = 11.dp)
        Spacer(modifier = Modifier.width(10.dp))
        TelefamWordmark(fontSize = 24.sp, modifier = Modifier.weight(1f))

        TopBarActionCircle(
            icon = Lucide.Search,
            contentDescription = "Search",
            onClick = onSearchClick,
            modifier = Modifier.testTag("top_search_button")
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box {
            TopBarActionCircle(
                icon = Lucide.Bell,
                contentDescription = "Notifications",
                onClick = onNotificationsClick,
                modifier = Modifier.testTag("top_notifications_button")
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(TelefamTheme.extendedColors.brandCrimson),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Lucide.Lock,
                    contentDescription = stringResource(R.string.coming_soon),
                    tint = Color.White,
                    modifier = Modifier.size(9.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        TopBarActionCircle(
            icon = Lucide.Users,
            contentDescription = "Contacts",
            onClick = onContactsClick,
            modifier = Modifier.testTag("top_contacts_button")
        )
    }
}

@Composable
private fun TopBarActionCircle(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .size(44.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun HomeLockedFeed(
    onOpenComingSoon: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                        modifier = Modifier
                            .size(width = 96.dp, height = 152.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onOpenComingSoon("Stories") }
                            .testTag("add_story_locked_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            ComingSoonBadge(compact = true)
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(TelefamTheme.extendedColors.brandCrimson),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Lucide.Plus,
                                    contentDescription = stringResource(R.string.home_add_story),
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.home_add_story),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                items(lockedStories, key = { it.id }) { story ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                        modifier = Modifier
                            .size(width = 96.dp, height = 152.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onOpenComingSoon("Stories") }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, TelefamTheme.extendedColors.brandCrimson, CircleShape)
                                    .background(MaterialTheme.colorScheme.surface),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Lucide.Lock,
                                    contentDescription = stringResource(R.string.coming_soon),
                                    tint = TelefamTheme.extendedColors.mutedText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            ComingSoonBadge(compact = true)
                            Text(
                                text = story.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        items(lockedFeedSlots, key = { it.id }) { post ->
            LockedPostCard(
                onClick = { onOpenComingSoon("Posts") },
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .testTag("locked_post_card_${post.id}")
            )
        }
    }
}

@Composable
private fun LockedPostCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Lucide.User,
                        contentDescription = null,
                        tint = TelefamTheme.extendedColors.mutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.surface)
                )
                Spacer(modifier = Modifier.width(12.dp))
                ComingSoonBadge()
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Lucide.EllipsisVertical,
                    contentDescription = null,
                    tint = TelefamTheme.extendedColors.mutedText,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Lucide.Lock,
                        contentDescription = stringResource(R.string.coming_soon),
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ComingSoonBadge()
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lucide.Heart, contentDescription = null, tint = TelefamTheme.extendedColors.mutedText, modifier = Modifier.size(20.dp))
                Icon(Lucide.MessageCircle, contentDescription = null, tint = TelefamTheme.extendedColors.mutedText, modifier = Modifier.size(20.dp))
                Icon(Lucide.Share2, contentDescription = null, tint = TelefamTheme.extendedColors.mutedText, modifier = Modifier.size(20.dp))
                Icon(Lucide.Bookmark, contentDescription = null, tint = TelefamTheme.extendedColors.mutedText, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun LockedTabPlaceholder(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
            modifier = Modifier.padding(24.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(TelefamTheme.extendedColors.brandTint),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                ComingSoonBadge()
            }
        }
    }
}

@Composable
fun ComingSoonBadge(compact: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = TelefamTheme.extendedColors.brandTint,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.brandCrimson.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 10.dp,
                vertical = if (compact) 3.dp else 5.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Lucide.Lock,
                contentDescription = null,
                tint = TelefamTheme.extendedColors.brandCrimson,
                modifier = Modifier.size(if (compact) 10.dp else 12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.coming_soon),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TelefamTheme.extendedColors.brandCrimson
            )
        }
    }
}

@Composable
private fun ProfileNavAvatarIcon(
    avatarModel: Any?,
    selected: Boolean,
    tint: Color
) {
    val context = LocalContext.current
    if (avatarModel != null) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) TelefamTheme.extendedColors.brandCrimson else tint.copy(alpha = 0.7f),
                    shape = CircleShape
                )
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(avatarModel).crossfade(true).build(),
                contentDescription = stringResource(R.string.nav_profile),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        Icon(
            imageVector = Lucide.User,
            contentDescription = stringResource(R.string.nav_profile),
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun TelefamBottomBar(
    activeTab: HomeTab,
    avatarModel: Any?,
    chatsUnreadCount: Int,
    onSelectTab: (HomeTab) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, TelefamTheme.extendedColors.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavItem(
                icon = Lucide.House,
                label = stringResource(R.string.nav_home),
                selected = activeTab == HomeTab.HOME,
                showLockDot = false,
                onClick = { onSelectTab(HomeTab.HOME) },
                modifier = Modifier.testTag("nav_home")
            )
            BottomNavItem(
                icon = Lucide.Clapperboard,
                label = stringResource(R.string.nav_reels),
                selected = activeTab == HomeTab.REELS,
                showLockDot = true,
                onClick = { onSelectTab(HomeTab.REELS) },
                modifier = Modifier.testTag("nav_reels")
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectTab(HomeTab.POST) }
                    .padding(horizontal = 8.dp)
                    .testTag("nav_post")
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(TelefamTheme.extendedColors.brandCrimson),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Lucide.Plus,
                        contentDescription = stringResource(R.string.nav_post),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.nav_post),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (activeTab == HomeTab.POST) TelefamTheme.extendedColors.brandCrimson
                    else TelefamTheme.extendedColors.mutedText
                )
            }
            BottomNavItem(
                icon = Lucide.MessageCircle,
                label = stringResource(R.string.nav_chats),
                selected = activeTab == HomeTab.CHATS,
                showLockDot = false,
                badgeCount = chatsUnreadCount,
                activeTintOverride = TelefamTheme.extendedColors.chatPurple,
                onClick = { onSelectTab(HomeTab.CHATS) },
                modifier = Modifier.testTag("nav_chats")
            )

            val profileTint = if (activeTab == HomeTab.PROFILE) {
                TelefamTheme.extendedColors.brandCrimson
            } else {
                TelefamTheme.extendedColors.mutedText
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectTab(HomeTab.PROFILE) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("nav_profile")
            ) {
                ProfileNavAvatarIcon(
                    avatarModel = avatarModel,
                    selected = activeTab == HomeTab.PROFILE,
                    tint = profileTint
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.nav_profile),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (activeTab == HomeTab.PROFILE) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = profileTint
                )
            }
        }
    }
}

@Composable
private fun BottomNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    showLockDot: Boolean,
    badgeCount: Int = 0,
    activeTintOverride: Color? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = activeTintOverride ?: TelefamTheme.extendedColors.brandCrimson
    val tint = if (selected) activeColor else TelefamTheme.extendedColors.mutedText
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = 8.dp, y = (-5).dp)
                        .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                        .clip(CircleShape)
                        .background(TelefamTheme.extendedColors.chatPurple)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            } else if (showLockDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(TelefamTheme.extendedColors.brandCrimson)
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = tint
        )
    }
}

@Composable
private fun TelefamNavRail(
    activeTab: HomeTab,
    avatarModel: Any?,
    chatsUnreadCount: Int,
    onSelectTab: (HomeTab) -> Unit
) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
        Spacer(modifier = Modifier.height(12.dp))
        NavigationRailItem(
            selected = activeTab == HomeTab.HOME,
            onClick = { onSelectTab(HomeTab.HOME) },
            icon = { Icon(Lucide.House, contentDescription = stringResource(R.string.nav_home)) },
            label = { Text(stringResource(R.string.nav_home)) }
        )
        NavigationRailItem(
            selected = activeTab == HomeTab.REELS,
            onClick = { onSelectTab(HomeTab.REELS) },
            icon = { Icon(Lucide.Clapperboard, contentDescription = stringResource(R.string.nav_reels)) },
            label = { Text(stringResource(R.string.nav_reels)) }
        )
        NavigationRailItem(
            selected = activeTab == HomeTab.POST,
            onClick = { onSelectTab(HomeTab.POST) },
            icon = { Icon(Lucide.Plus, contentDescription = stringResource(R.string.nav_post)) },
            label = { Text(stringResource(R.string.nav_post)) }
        )
        NavigationRailItem(
            selected = activeTab == HomeTab.CHATS,
            onClick = { onSelectTab(HomeTab.CHATS) },
            icon = {
                BadgedBox(
                    badge = {
                        if (chatsUnreadCount > 0) {
                            Badge(containerColor = TelefamTheme.extendedColors.chatPurple) {
                                Text(if (chatsUnreadCount > 99) "99+" else chatsUnreadCount.toString(), color = Color.White)
                            }
                        }
                    }
                ) {
                    Icon(
                        Lucide.MessageCircle,
                        contentDescription = stringResource(R.string.nav_chats),
                        tint = if (activeTab == HomeTab.CHATS) TelefamTheme.extendedColors.chatPurple else LocalContentColor.current
                    )
                }
            },
            label = { Text(stringResource(R.string.nav_chats)) }
        )
        NavigationRailItem(
            selected = activeTab == HomeTab.PROFILE,
            onClick = { onSelectTab(HomeTab.PROFILE) },
            icon = {
                ProfileNavAvatarIcon(
                    avatarModel = avatarModel,
                    selected = activeTab == HomeTab.PROFILE,
                    tint = if (activeTab == HomeTab.PROFILE) TelefamTheme.extendedColors.brandCrimson
                    else TelefamTheme.extendedColors.mutedText
                )
            },
            label = { Text(stringResource(R.string.nav_profile)) }
        )
    }
}
