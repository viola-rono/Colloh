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
import androidx.compose.foundation.lazy.LazyRow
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
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.core.ProfileFormatters
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ContactsFilterTab
import com.telefam.developersforrum.app.ui.viewmodel.ContactsSortMode
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamContactsScreen(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler {
        viewModel.handleContactsBack()
    }

    val contacts = state.displayedContacts
    val listState = rememberLazyListState()
    var showSortMenu by remember { mutableStateOf(false) }

    val shouldLoadMore by remember(contacts.size, state.contactsHasMore, state.isContactsLoadingMore) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.contactsHasMore &&
                !state.isContactsLoadingMore &&
                contacts.isNotEmpty() &&
                lastVisible >= contacts.size - 4
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            viewModel.loadNextContactsPage()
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
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { viewModel.handleContactsBack() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("contacts_back_button")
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
                        text = stringResource(R.string.contacts_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        ContactsCategoryCard(
                            icon = Lucide.Users,
                            label = stringResource(R.string.contacts_all),
                            selected = state.contactsTab == ContactsFilterTab.ALL,
                            isComingSoon = false,
                            onClick = { viewModel.selectContactsTab(ContactsFilterTab.ALL) },
                            modifier = Modifier.testTag("contacts_tab_all")
                        )
                    }
                    item {
                        ContactsCategoryCard(
                            icon = Lucide.Star,
                            label = stringResource(R.string.contacts_followers),
                            selected = state.contactsTab == ContactsFilterTab.FOLLOWERS,
                            isComingSoon = false,
                            onClick = { viewModel.selectContactsTab(ContactsFilterTab.FOLLOWERS) },
                            modifier = Modifier.testTag("contacts_tab_followers")
                        )
                    }
                    item {
                        ContactsCategoryCard(
                            icon = Lucide.UserPlus,
                            label = stringResource(R.string.contacts_following),
                            selected = state.contactsTab == ContactsFilterTab.FOLLOWING,
                            isComingSoon = false,
                            onClick = { viewModel.selectContactsTab(ContactsFilterTab.FOLLOWING) },
                            modifier = Modifier.testTag("contacts_tab_following")
                        )
                    }
                    item {
                        ContactsCategoryCard(
                            icon = Lucide.Users,
                            label = stringResource(R.string.contacts_groups),
                            selected = false,
                            isComingSoon = true,
                            onClick = { viewModel.openComingSoon("Groups") },
                            modifier = Modifier.testTag("contacts_tab_groups")
                        )
                    }
                    item {
                        ContactsCategoryCard(
                            icon = Lucide.Send,
                            label = stringResource(R.string.contacts_channels),
                            selected = false,
                            isComingSoon = true,
                            onClick = { viewModel.openComingSoon("Channels") },
                            modifier = Modifier.testTag("contacts_tab_channels")
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Lucide.Search,
                                contentDescription = stringResource(R.string.auth_search_country),
                                tint = TelefamTheme.extendedColors.mutedText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (state.contactsSearchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.contacts_search_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TelefamTheme.extendedColors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = state.contactsSearchQuery,
                                    onValueChange = viewModel::updateContactsSearchQuery,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(TelefamTheme.extendedColors.brandCrimson),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("contacts_search_input")
                                )
                            }
                            if (state.contactsSearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { viewModel.updateContactsSearchQuery("") },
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

                    Spacer(modifier = Modifier.width(10.dp))

                    val hasActiveFilter = state.contactsCountryFilter != null || state.contactsMutualOnlyFilter
                    Box {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (hasActiveFilter) TelefamTheme.extendedColors.brandCrimson
                                else TelefamTheme.extendedColors.cardBorder
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable { viewModel.openContactsFilterSheet() }
                                .testTag("contacts_filter_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Lucide.SlidersHorizontal,
                                    contentDescription = stringResource(R.string.contacts_filter_title),
                                    tint = if (hasActiveFilter) TelefamTheme.extendedColors.brandCrimson
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (hasActiveFilter) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(TelefamTheme.extendedColors.brandCrimson)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val sectionTitle = when (state.contactsTab) {
                        ContactsFilterTab.ALL -> stringResource(R.string.contacts_discover_people)
                        ContactsFilterTab.FOLLOWERS -> stringResource(R.string.contacts_followers)
                        ContactsFilterTab.FOLLOWING -> stringResource(R.string.contacts_following)
                    }
                    Text(
                        text = sectionTitle,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Box {
                        val sortLabel = when (state.contactsSort) {
                            ContactsSortMode.DEFAULT -> stringResource(R.string.contacts_sort_default)
                            ContactsSortMode.NAME -> stringResource(R.string.contacts_sort_name)
                            ContactsSortMode.COUNTRY -> stringResource(R.string.contacts_sort_country)
                            ContactsSortMode.MUTUAL -> stringResource(R.string.contacts_sort_mutual)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showSortMenu = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("contacts_sort_button")
                        ) {
                            Text(
                                text = "${stringResource(R.string.contacts_sort_prefix)} $sortLabel",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TelefamTheme.extendedColors.mutedText
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Lucide.ChevronDown,
                                contentDescription = sortLabel,
                                tint = TelefamTheme.extendedColors.mutedText,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            ContactsSortMode.entries.forEach { mode ->
                                val itemLabel = when (mode) {
                                    ContactsSortMode.DEFAULT -> stringResource(R.string.contacts_sort_default)
                                    ContactsSortMode.NAME -> stringResource(R.string.contacts_sort_name)
                                    ContactsSortMode.COUNTRY -> stringResource(R.string.contacts_sort_country)
                                    ContactsSortMode.MUTUAL -> stringResource(R.string.contacts_sort_mutual)
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = itemLabel,
                                            fontWeight = if (state.contactsSort == mode) FontWeight.Bold else FontWeight.Normal,
                                            color = if (state.contactsSort == mode) TelefamTheme.extendedColors.brandCrimson
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        showSortMenu = false
                                        viewModel.selectContactsSort(mode)
                                    }
                                )
                            }
                        }
                    }
                }

                if (state.contactsBannerError != TelefamBannerError.NONE && contacts.isNotEmpty()) {
                    ContactsStatusBanner(
                        error = state.contactsBannerError,
                        onRetry = { viewModel.refreshContactsByPull() },
                        onDismiss = viewModel::dismissContactsError,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                PullToRefreshBox(
                    isRefreshing = state.isContactsRefreshing,
                    onRefresh = { viewModel.refreshContactsByPull() },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when {
                        state.isContactsInitialLoading && contacts.isEmpty() -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("contacts_skeleton_list"),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(7) {
                                    ContactSkeletonRow()
                                }
                            }
                        }

                        contacts.isEmpty() && state.contactsBannerError == TelefamBannerError.NO_INTERNET -> {
                            ContactsEmptyOrOfflineState(
                                icon = Lucide.WifiOff,
                                message = stringResource(R.string.error_no_internet),
                                showRetry = true,
                                onRetry = { viewModel.refreshContactsByPull() },
                                modifier = Modifier.testTag("contacts_offline_empty")
                            )
                        }

                        contacts.isEmpty() -> {
                            ContactsEmptyOrOfflineState(
                                icon = Lucide.Users,
                                message = if (state.contactsBannerError == TelefamBannerError.RATE_LIMITED) {
                                    stringResource(R.string.error_rate_limited)
                                } else {
                                    stringResource(R.string.contacts_empty)
                                },
                                showRetry = true,
                                onRetry = { viewModel.refreshContactsByPull() },
                                modifier = Modifier.testTag("contacts_empty_state")
                            )
                        }

                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("contacts_list"),
                                contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(contacts, key = { it.id }) { contact ->
                                    ContactUserRow(
                                        contact = contact,
                                        isMutating = contact.id in state.mutatingFollowUserIds,
                                        actionDisabled = state.isSensitiveActionBlocked,
                                        onOpenProfile = { viewModel.openUserProfile(contact.id) },
                                        onToggleFollow = { viewModel.toggleFollowContact(contact) }
                                    )
                                }

                                if (state.isContactsLoadingMore) {
                                    item(key = "loading_more_footer") {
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

    if (state.showContactsFilterSheet) {
        ContactsFilterModalSheet(
            selectedCountryIso = state.contactsCountryFilter,
            mutualOnly = state.contactsMutualOnlyFilter,
            onDismiss = viewModel::dismissContactsFilterSheet,
            onApply = viewModel::applyContactsFilter
        )
    }
}

@Composable
private fun ContactsCategoryCard(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    isComingSoon: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (selected) {
        TelefamTheme.extendedColors.brandCrimson
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (selected) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = if (selected) null else BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        modifier = modifier
            .widthIn(min = 84.dp)
            .height(66.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (isComingSoon) {
                Icon(
                    imageVector = Lucide.Lock,
                    contentDescription = stringResource(R.string.coming_soon),
                    tint = TelefamTheme.extendedColors.brandCrimson,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(11.dp)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ContactUserRow(
    contact: CachedContactEntity,
    isMutating: Boolean,
    actionDisabled: Boolean,
    onOpenProfile: () -> Unit,
    onToggleFollow: () -> Unit
) {
    val context = LocalContext.current
    val visibleName = ProfileFormatters.resolveVisibleDisplayName(contact.displayName, contact.customNickname)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenProfile)
            .padding(vertical = 4.dp)
            .testTag("contact_row_${contact.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val initial = visibleName.trim().firstOrNull()?.uppercase() ?: "T"
        if (!contact.avatarUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(contact.avatarUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = visibleName,
                contentScale = ContentScale.Crop,
                loading = {
                    ContactInitialAvatar(initial = initial)
                },
                error = {
                    ContactInitialAvatar(initial = initial)
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
            )
        } else {
            ContactInitialAvatar(initial = initial)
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
                if (!contact.customNickname.isNullOrBlank()) {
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
                text = "@${contact.username}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = TelefamTheme.extendedColors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        FollowActionPillButton(
            iFollow = contact.iFollow,
            followsMe = contact.followsMe,
            isFriend = contact.isFriend,
            isLoading = isMutating,
            enabled = !actionDisabled && !isMutating,
            onClick = onToggleFollow,
            modifier = Modifier.testTag("contact_follow_btn_${contact.id}")
        )
    }
}

@Composable
private fun ContactInitialAvatar(initial: String) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(TelefamTheme.extendedColors.brandCrimson),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            ),
            color = Color.White
        )
    }
}

@Composable
private fun FollowActionPillButton(
    iFollow: Boolean,
    followsMe: Boolean,
    isFriend: Boolean,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (label, icon, bgColor, fgColor, border) = when {
        isFriend || (iFollow && followsMe) -> FollowBtnStyle(
            label = stringResource(R.string.contacts_friends_btn),
            icon = Lucide.UserCheck,
            containerColor = TelefamTheme.extendedColors.verifiedBadge,
            contentColor = Color.White,
            border = null
        )
        !iFollow && followsMe -> FollowBtnStyle(
            label = stringResource(R.string.contacts_follow_back),
            icon = Lucide.UserPlus,
            containerColor = TelefamTheme.extendedColors.brandCrimson,
            contentColor = Color.White,
            border = null
        )
        iFollow -> FollowBtnStyle(
            label = stringResource(R.string.contacts_following_btn),
            icon = Lucide.UserCheck,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
        )
        else -> FollowBtnStyle(
            label = stringResource(R.string.contacts_follow),
            icon = Lucide.UserPlus,
            containerColor = TelefamTheme.extendedColors.brandCrimson,
            contentColor = Color.White,
            border = null
        )
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = border,
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = fgColor
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = fgColor,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

private data class FollowBtnStyle(
    val label: String,
    val icon: ImageVector,
    val containerColor: Color,
    val contentColor: Color,
    val border: BorderStroke?
)

@Composable
private fun ContactSkeletonRow() {
    val transition = rememberInfiniteTransition(label = "contact_skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )
    val shimmerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(shimmerColor)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(shimmerColor)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.36f)
                    .height(11.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerColor)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .width(96.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(shimmerColor)
        )
    }
}

@Composable
private fun ContactsStatusBanner(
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
    val icon = if (error == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.ShieldAlert

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TelefamTheme.extendedColors.brandTint,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.brandCrimson.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("contacts_status_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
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
                IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Lucide.RefreshCw,
                        contentDescription = stringResource(R.string.profile_retry),
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = stringResource(R.string.profile_cancel),
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactsEmptyOrOfflineState(
    icon: ImageVector,
    message: String,
    showRetry: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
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
            if (showRetry) {
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelefamTheme.extendedColors.brandCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("contacts_retry_button")
                ) {
                    Icon(
                        imageVector = Lucide.RefreshCw,
                        contentDescription = stringResource(R.string.profile_retry),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.profile_retry))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactsFilterModalSheet(
    selectedCountryIso: String?,
    mutualOnly: Boolean,
    onDismiss: () -> Unit,
    onApply: (String?, Boolean) -> Unit
) {
    var draftCountry by remember(selectedCountryIso) { mutableStateOf(selectedCountryIso) }
    var draftMutualOnly by remember(mutualOnly) { mutableStateOf(mutualOnly) }
    var countrySearch by remember { mutableStateOf("") }
    val countries = remember(countrySearch) { NativeCoreEngine.searchCountries(countrySearch) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.contacts_filter_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = {
                        draftCountry = null
                        draftMutualOnly = false
                        onApply(null, false)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.contacts_reset),
                        color = TelefamTheme.extendedColors.brandCrimson
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { draftMutualOnly = !draftMutualOnly }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.contacts_mutual_only),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Switch(
                    checked = draftMutualOnly,
                    onCheckedChange = { draftMutualOnly = it }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = countrySearch,
                onValueChange = { countrySearch = it.take(36) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.contacts_country_label)) },
                leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.contacts_all_countries)) },
                        trailingContent = {
                            if (draftCountry == null) {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = null,
                                    tint = TelefamTheme.extendedColors.brandCrimson
                                )
                            }
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { draftCountry = null }
                    )
                }
                items(countries, key = { it.isoCode }) { country ->
                    ListItem(
                        headlineContent = { Text("${country.flagEmoji} ${country.name}") },
                        trailingContent = {
                            if (draftCountry == country.isoCode) {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = null,
                                    tint = TelefamTheme.extendedColors.brandCrimson
                                )
                            }
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { draftCountry = country.isoCode }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = { onApply(draftCountry, draftMutualOnly) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = TelefamTheme.extendedColors.brandCrimson,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("contacts_apply_filter_button")
            ) {
                Text(stringResource(R.string.contacts_apply))
            }
        }
    }
}
