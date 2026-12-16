package com.telefam.developersforrum.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.data.ChatConversationItem
import com.telefam.developersforrum.app.data.ChatMessageItem
import com.telefam.developersforrum.app.data.PinnedMessageItem
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.MessageTranslationUiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val PRIMARY_REACTIONS = listOf("❤️", "👍", "👎", "🔥", "🥰", "👏", "😁")
private val EXTRA_REACTIONS = listOf("😂", "😮", "😢", "🙏", "🎉", "💯", "👀", "🤔", "⚡", "💜")

@Composable
fun PinnedMessagesBanner(
    pins: List<PinnedMessageItem>,
    activeIndex: Int,
    onCycleAndJump: () -> Unit,
    onUnpin: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (pins.isEmpty()) return
    val idx = activeIndex.coerceIn(0, pins.lastIndex)
    val activePin = pins[idx]
    val purple = TelefamTheme.extendedColors.chatPurple

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .clickable(onClick = onCycleAndJump)
            .testTag("pinned_messages_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(purple)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(Lucide.Pin, contentDescription = null, tint = purple, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.chats_pinned_title),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = purple
                    )
                    if (pins.size > 1) {
                        Text(
                            text = "${idx + 1}/${pins.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelefamTheme.extendedColors.mutedText,
                            modifier = Modifier.testTag("pinned_counter")
                        )
                    }
                }
                Text(
                    text = activePin.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(
                onClick = { onUnpin(activePin.messageId) },
                modifier = Modifier
                    .size(36.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("pinned_unpin_button")
            ) {
                Icon(
                    Lucide.X,
                    contentDescription = stringResource(R.string.chats_action_unpin),
                    tint = TelefamTheme.extendedColors.mutedText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun ComposerReplyOrEditBar(
    replyTarget: ChatMessageItem?,
    editingMessage: ChatMessageItem?,
    peerName: String,
    currentUserId: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (replyTarget == null && editingMessage == null) return
    val purple = TelefamTheme.extendedColors.chatPurple
    val title = if (editingMessage != null) {
        stringResource(R.string.chats_edit_prefix)
    } else if (replyTarget?.senderId == currentUserId) {
        stringResource(R.string.chats_reply_prefix)
    } else {
        peerName
    }
    val snippet = when {
        editingMessage != null -> editingMessage.plaintext
        replyTarget == null -> ""
        replyTarget.envelopeType == "VOICE" -> stringResource(R.string.chats_voice_sender_locked)
        replyTarget.envelopeType != "TEXT" -> replyTarget.stickerTitle ?: replyTarget.envelopeType
        else -> replyTarget.plaintext
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(0.8.dp, purple.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 4.dp)
            .testTag("composer_context_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (editingMessage != null) Lucide.Pencil else Lucide.CornerUpLeft,
                contentDescription = null,
                tint = purple,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(purple)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = purple,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = TelefamTheme.extendedColors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(34.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("composer_context_close")
            ) {
                Icon(Lucide.X, contentDescription = stringResource(R.string.profile_cancel), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
fun TelefamMessageActionOverlay(
    message: ChatMessageItem,
    isMine: Boolean,
    currentUserId: String,
    showExtendedEmojis: Boolean,
    showDeleteSubmenu: Boolean,
    translationState: MessageTranslationUiState?,
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onToggleExtendedEmojis: () -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onTranslate: () -> Unit,
    onToggleOriginalTranslation: () -> Unit,
    onOpenDeleteSubmenu: () -> Unit,
    onDeleteForMe: () -> Unit,
    onUnsendForEveryone: () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    val myReactionEmoji = message.reactions.firstOrNull { it.userId == currentUserId }?.emoji
    val isText = message.envelopeType == "TEXT" && message.plaintext.isNotBlank()
    val hasTranslatedText = translationState?.translatedText != null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
            Column(
                horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
                modifier = Modifier
                    .padding(horizontal = 18.dp, vertical = 12.dp)
                    .widthIn(max = 350.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Floating Reaction Pill matching reference design
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder),
                    shadowElevation = 10.dp,
                    modifier = Modifier.testTag("message_reaction_pill")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            PRIMARY_REACTIONS.forEach { emoji ->
                                val selected = myReactionEmoji == emoji
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) purple.copy(alpha = 0.25f) else Color.Transparent)
                                        .clickable { onReact(emoji) }
                                        .testTag("reaction_emoji_$emoji"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = emoji, fontSize = 21.sp)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(onClick = onToggleExtendedEmojis)
                                    .testTag("reaction_more_toggle"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (showExtendedEmojis) Lucide.ChevronUp else Lucide.ChevronDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        AnimatedVisibility(visible = showExtendedEmojis) {
                            Column(modifier = Modifier.padding(top = 6.dp)) {
                                EXTRA_REACTIONS.chunked(5).forEach { rowList ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    ) {
                                        rowList.forEach { emoji ->
                                            val selected = myReactionEmoji == emoji
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(if (selected) purple.copy(alpha = 0.25f) else Color.Transparent)
                                                    .clickable { onReact(emoji) }
                                                    .testTag("reaction_emoji_$emoji"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = emoji, fontSize = 20.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Compact Vertical Action Menu matching reference
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.8.dp, TelefamTheme.extendedColors.cardBorder),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .width(228.dp)
                        .testTag("message_action_menu")
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        MessageActionMenuRow(
                            icon = Lucide.CornerUpLeft,
                            label = stringResource(R.string.chats_action_reply),
                            tag = "msg_action_reply",
                            onClick = onReply
                        )
                        if (isText) {
                            MessageActionMenuRow(
                                icon = Lucide.Copy,
                                label = stringResource(R.string.chats_action_copy),
                                tag = "msg_action_copy",
                                onClick = onCopy
                            )
                        }
                        if (!message.viewOnce) {
                            MessageActionMenuRow(
                                icon = Lucide.Forward,
                                label = stringResource(R.string.chats_action_forward),
                                tag = "msg_action_forward",
                                onClick = onForward
                            )
                        }
                        MessageActionMenuRow(
                            icon = if (message.isPinned) Lucide.PinOff else Lucide.Pin,
                            label = stringResource(if (message.isPinned) R.string.chats_action_unpin else R.string.chats_action_pin),
                            tag = "msg_action_pin",
                            onClick = onTogglePin
                        )
                        if (isMine && isText) {
                            MessageActionMenuRow(
                                icon = Lucide.Pencil,
                                label = stringResource(R.string.chats_action_edit),
                                tag = "msg_action_edit",
                                onClick = onEdit
                            )
                        }
                        if (isText) {
                            val showingTranslated = translationState?.translatedText != null && !translationState.showOriginal
                            MessageActionMenuRow(
                                icon = Lucide.Languages,
                                label = if (showingTranslated) {
                                    stringResource(R.string.chats_action_show_original)
                                } else {
                                    stringResource(R.string.chats_action_translate)
                                },
                                tag = "msg_action_translate",
                                onClick = {
                                    if (hasTranslatedText) onToggleOriginalTranslation() else onTranslate()
                                }
                            )
                        }

                        HorizontalDivider(
                            color = TelefamTheme.extendedColors.cardBorder,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )

                        MessageActionMenuRow(
                            icon = Lucide.Trash2,
                            label = stringResource(R.string.chats_action_delete),
                            tint = TelefamTheme.extendedColors.brandCrimson,
                            trailingIcon = if (showDeleteSubmenu) Lucide.ChevronUp else Lucide.ChevronRight,
                            tag = "msg_action_delete",
                            onClick = onOpenDeleteSubmenu
                        )

                        AnimatedVisibility(visible = showDeleteSubmenu) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    .padding(vertical = 2.dp)
                            ) {
                                MessageActionMenuRow(
                                    icon = Lucide.Trash,
                                    label = stringResource(R.string.chats_delete_for_me),
                                    tag = "msg_action_delete_me",
                                    onClick = onDeleteForMe
                                )
                                if (isMine) {
                                    MessageActionMenuRow(
                                        icon = Lucide.Sparkles,
                                        label = stringResource(R.string.chats_delete_for_everyone),
                                        tint = TelefamTheme.extendedColors.brandCrimson,
                                        tag = "msg_action_delete_everyone",
                                        onClick = onUnsendForEveryone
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
private fun MessageActionMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    trailingIcon: ImageVector? = null,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailingIcon != null) {
            Icon(trailingIcon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
fun TelefamReplacePinDialog(
    onConfirmReplace: () -> Unit,
    onDismiss: () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Lucide.Pin, contentDescription = null, tint = purple) },
        title = { Text(stringResource(R.string.chats_pin_limit_title)) },
        confirmButton = {
            Button(
                onClick = onConfirmReplace,
                colors = ButtonDefaults.buttonColors(containerColor = purple, contentColor = Color.White),
                modifier = Modifier.testTag("confirm_replace_pin_button")
            ) {
                Text(stringResource(R.string.chats_pin_limit_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.profile_cancel), color = TelefamTheme.extendedColors.mutedText)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamForwardMessageSheet(
    conversations: List<ChatConversationItem>,
    contacts: List<CachedContactEntity>,
    onSelectConversation: (ChatConversationItem) -> Unit,
    onSelectContact: (CachedContactEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()

    val filteredConversations = remember(conversations, q) {
        if (q.isBlank()) conversations
        else conversations.filter {
            it.visibleName.lowercase().contains(q) || it.peerUsername.lowercase().contains(q)
        }
    }
    val existingPeerIds = remember(conversations) { conversations.mapTo(HashSet()) { it.peerUserId } }
    val filteredContacts = remember(contacts, existingPeerIds, q) {
        contacts.filter { contact ->
            contact.id !in existingPeerIds && (
                q.isBlank() ||
                    contact.displayName.lowercase().contains(q) ||
                    contact.username.lowercase().contains(q) ||
                    (contact.customNickname?.lowercase()?.contains(q) == true)
                )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("forward_message_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 280.dp, max = 520.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Forward, contentDescription = null, tint = purple, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.chats_forward_to),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(48) },
                placeholder = { Text(stringResource(R.string.chats_search_hint)) },
                leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = purple, cursorColor = purple),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("forward_search_input")
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (filteredConversations.isEmpty() && filteredContacts.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.contacts_empty), color = TelefamTheme.extendedColors.mutedText)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (filteredConversations.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.chats_title),
                                style = MaterialTheme.typography.labelMedium,
                                color = purple,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        items(filteredConversations, key = { "conv_${it.conversationId}" }) { conv ->
                            ForwardTargetRow(
                                name = conv.visibleName,
                                username = "@${conv.peerUsername}",
                                avatarUrl = conv.peerAvatarUrl,
                                onClick = { onSelectConversation(conv) },
                                tag = "forward_conv_${conv.conversationId}",
                                context = context,
                                purple = purple
                            )
                        }
                    }
                    if (filteredContacts.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.chats_tab_contacts),
                                style = MaterialTheme.typography.labelMedium,
                                color = purple,
                                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
                            )
                        }
                        items(filteredContacts, key = { "contact_${it.id}" }) { contact ->
                            val visible = contact.customNickname?.takeIf { it.isNotBlank() } ?: contact.displayName
                            ForwardTargetRow(
                                name = visible,
                                username = "@${contact.username}",
                                avatarUrl = contact.avatarUrl,
                                onClick = { onSelectContact(contact) },
                                tag = "forward_contact_${contact.id}",
                                context = context,
                                purple = purple
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ForwardTargetRow(
    name: String,
    username: String,
    avatarUrl: String?,
    onClick: () -> Unit,
    tag: String,
    context: android.content.Context,
    purple: Color
) {
    val initial = name.trim().firstOrNull()?.uppercase() ?: "T"
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(TelefamTheme.extendedColors.chatPurpleTint),
                contentAlignment = Alignment.Center
            ) {
                if (!avatarUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context).data(avatarUrl).crossfade(true).build(),
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        loading = { Text(initial, color = purple, fontWeight = FontWeight.Bold) },
                        error = { Text(initial, color = purple, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(initial, color = purple, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = username,
                    style = MaterialTheme.typography.labelSmall,
                    color = TelefamTheme.extendedColors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Lucide.Send, contentDescription = null, tint = purple, modifier = Modifier.size(17.dp))
        }
    }
}

private data class VaporParticle(
    val xFrac: Float,
    val yFrac: Float,
    val vx: Float,
    val vy: Float,
    val radiusDp: Float,
    val delayFrac: Float,
    val isAccent: Boolean
)

@Composable
fun VaporizeMessageWrapper(
    messageId: String,
    isVaporizing: Boolean,
    isMine: Boolean,
    content: @Composable () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    val surfaceInk = MaterialTheme.colorScheme.onSurface
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val progress = remember(messageId) { Animatable(0f) }

    val particles = remember(messageId) {
        val rng = Random(messageId.hashCode())
        List(220) {
            val angle = rng.nextDouble(0.0, 2.0 * PI)
            val speed = 18f + rng.nextFloat() * 58f
            VaporParticle(
                xFrac = rng.nextFloat(),
                yFrac = rng.nextFloat(),
                vx = (cos(angle) * speed).toFloat(),
                vy = (sin(angle) * speed - 22f).toFloat(),
                radiusDp = 1.2f + rng.nextFloat() * 2.1f,
                delayFrac = rng.nextFloat() * 0.25f,
                isAccent = rng.nextFloat() < 0.55f
            )
        }
    }

    LaunchedEffect(isVaporizing) {
        if (isVaporizing) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 650, easing = LinearEasing)
            )
        }
    }

    val p = if (isVaporizing) progress.value else 0f
    val contentAlpha = if (isVaporizing) (1f - (p * 2.5f)).coerceIn(0f, 1f) else 1f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { boxSize = it }
            .then(if (isVaporizing) Modifier.testTag("vaporizing_$messageId") else Modifier)
    ) {
        Box(modifier = Modifier.alpha(contentAlpha)) {
            content()
        }
        if (isVaporizing && boxSize.width > 0 && boxSize.height > 0) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val bubbleW = size.width * 0.7f
                val startX = if (isMine) size.width - bubbleW else 0f
                particles.forEach { pt ->
                    val localT = ((p - pt.delayFrac) / (1f - pt.delayFrac)).coerceIn(0f, 1f)
                    if (localT > 0f && localT < 1f) {
                        val originX = startX + pt.xFrac * bubbleW
                        val originY = pt.yFrac * size.height
                        val dx = pt.vx * localT * 1.4f
                        val dy = pt.vy * localT * 1.4f + (localT * localT * 18f)
                        val alpha = (1f - localT).coerceIn(0f, 1f)
                        val color = if (pt.isAccent) purple else surfaceInk
                        drawCircle(
                            color = color.copy(alpha = alpha * 0.9f),
                            radius = pt.radiusDp.dp.toPx() * (1f - localT * 0.45f),
                            center = Offset(originX + dx, originY + dy)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TelefamWrapFlowRow(
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 6.dp,
    verticalGap: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        val hGapPx = horizontalGap.roundToPx()
        val vGapPx = verticalGap.roundToPx()
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = mutableListOf<List<Placeable>>()
        val rowHeights = mutableListOf<Int>()
        var currentRow = mutableListOf<Placeable>()
        var currentRowWidth = 0
        var currentRowHeight = 0

        measurables.forEach { measurable ->
            val placeable = measurable.measure(childConstraints)
            val needed = if (currentRow.isEmpty()) placeable.width else hGapPx + placeable.width
            if (currentRow.isNotEmpty() && currentRowWidth + needed > maxWidth) {
                rows.add(currentRow)
                rowHeights.add(currentRowHeight)
                currentRow = mutableListOf(placeable)
                currentRowWidth = placeable.width
                currentRowHeight = placeable.height
            } else {
                currentRow.add(placeable)
                currentRowWidth += needed
                currentRowHeight = maxOf(currentRowHeight, placeable.height)
            }
        }
        if (currentRow.isNotEmpty()) {
            rows.add(currentRow)
            rowHeights.add(currentRowHeight)
        }

        val totalWidth = if (rows.isEmpty()) 0 else {
            val widest = rows.maxOf { row ->
                row.sumOf { it.width } + ((row.size - 1).coerceAtLeast(0) * hGapPx)
            }
            widest.coerceIn(constraints.minWidth, constraints.maxWidth)
        }
        val totalHeight = if (rows.isEmpty()) 0 else {
            (rowHeights.sum() + ((rows.size - 1).coerceAtLeast(0) * vGapPx))
                .coerceIn(constraints.minHeight, constraints.maxHeight)
        }

        layout(totalWidth, totalHeight) {
            var y = 0
            rows.forEachIndexed { rowIndex, row ->
                var x = 0
                row.forEach { placeable ->
                    placeable.placeRelative(x = x, y = y)
                    x += placeable.width + hGapPx
                }
                y += rowHeights[rowIndex] + vGapPx
            }
        }
    }
}

