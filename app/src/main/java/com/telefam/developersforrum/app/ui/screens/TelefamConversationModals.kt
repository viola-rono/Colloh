package com.telefam.developersforrum.app.ui.screens

import android.os.Build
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.data.StickerCatalogUiItem
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ChatUiState
import com.telefam.developersforrum.app.ui.viewmodel.StickerTab
import com.telefam.developersforrum.app.ui.viewmodel.TelefamChatController
import java.io.File

@Composable
fun rememberTelefamGifImageLoader(): ImageLoader {
    val context = LocalContext.current
    return remember(context) {
        ImageLoader.Builder(context)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .crossfade(true)
            .build()
    }
}

@Composable
fun TelefamStickerDrawer(
    state: ChatUiState,
    gifLoader: ImageLoader,
    onSelectTab: (StickerTab) -> Unit,
    onSearchChange: (String) -> Unit,
    onPickSticker: (StickerCatalogUiItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple
    val purpleTint = TelefamTheme.extendedColors.chatPurpleTint

    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
        shadowElevation = 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(296.dp)
            .testTag("sticker_drawer")
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    StickerTab.GIFS to stringResource(R.string.chats_gifs),
                    StickerTab.STICKERS to stringResource(R.string.chats_stickers),
                    StickerTab.CLIPS to stringResource(R.string.chats_clips)
                ).forEach { (tab, label) ->
                    val selected = state.stickerTab == tab
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) purple else purpleTint,
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onSelectTab(tab) }
                            .testTag("sticker_tab_${tab.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = state.stickerSearchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(stringResource(R.string.chats_search_hint), fontSize = 13.sp) },
                leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = purple,
                    cursorColor = purple
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .testTag("sticker_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            when {
                state.isStickersLoading && state.stickers.isEmpty() -> {
                    val transition = rememberInfiniteTransition(label = "stk_skel")
                    val alpha by transition.animateFloat(
                        initialValue = 0.3f,
                        targetValue = 0.72f,
                        animationSpec = infiniteRepeatable(tween(780, easing = LinearEasing), RepeatMode.Reverse),
                        label = "stk_skel_a"
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(8) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha))
                            )
                        }
                    }
                }
                state.stickers.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (state.stickerUpstreamAvailable) Lucide.Sparkles else Lucide.WifiOff,
                                contentDescription = null,
                                tint = purple,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (state.stickerUpstreamAvailable) {
                                    stringResource(R.string.chats_shared_empty)
                                } else {
                                    stringResource(R.string.error_no_internet)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TelefamTheme.extendedColors.mutedText
                            )
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(state.stickers, key = { it.id }) { item ->
                            val modelData: Any = remember(item.localFilePath, item.remoteUrl) {
                                val f = item.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                                f ?: item.remoteUrl
                            }
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onPickSticker(item) }
                                    .padding(4.dp)
                                    .testTag("sticker_item_${item.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                // Transparent background autoplay sticker / GIF / clip
                                SubcomposeAsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(modelData)
                                        .build(),
                                    imageLoader = gifLoader,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Fit,
                                    loading = {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(purpleTint.copy(alpha = 0.5f))
                                        )
                                    },
                                    error = {
                                        Icon(Lucide.Smile, contentDescription = item.title, tint = purple)
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TelefamSafetyNumberDialog(
    peerName: String,
    blocks: List<String>,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val purple = TelefamTheme.extendedColors.chatPurple
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Surface(
                shape = CircleShape,
                color = TelefamTheme.extendedColors.chatPurpleTint,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Lucide.ShieldCheck, contentDescription = null, tint = purple, modifier = Modifier.size(24.dp))
                }
            }
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.chats_e2ee_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = peerName,
                    style = MaterialTheme.typography.labelLarge,
                    color = purple,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = TelefamTheme.extendedColors.chatPurpleTint,
                border = BorderStroke(1.dp, purple.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("safety_number_grid")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    blocks.chunked(4).forEach { rowBlocks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            rowBlocks.forEach { block ->
                                Text(
                                    text = block,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(blocks.joinToString(" ")))
                    copied = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = purple, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(if (copied) Lucide.Check else Lucide.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(if (copied) R.string.chats_e2ee_copied else R.string.chats_e2ee_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.report_done), color = TelefamTheme.extendedColors.mutedText)
            }
        }
    )
}

@Composable
fun TelefamDisappearingDialog(
    currentTtlSec: Long,
    onSelectTtl: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    val options = listOf(
        0L to stringResource(R.string.chats_disappear_off),
        86_400L to stringResource(R.string.chats_disappear_24h),
        604_800L to stringResource(R.string.chats_disappear_7d),
        2_592_000L to stringResource(R.string.chats_disappear_30d)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Lucide.Timer, contentDescription = null, tint = purple) },
        title = { Text(stringResource(R.string.chats_menu_disappearing)) },
        text = {
            Column {
                options.forEach { (ttl, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectTtl(ttl) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentTtlSec == ttl,
                            onClick = { onSelectTtl(ttl) },
                            colors = RadioButtonDefaults.colors(selectedColor = purple)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.profile_cancel), color = purple)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamSharedMediaSheet(
    state: ChatUiState,
    gifLoader: ImageLoader,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val purple = TelefamTheme.extendedColors.chatPurple

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 260.dp, max = 500.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.FolderOpen, contentDescription = null, tint = purple, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.chats_menu_shared),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            when {
                state.isSharedMediaLoading -> {
                    Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = purple)
                    }
                }
                state.sharedMediaItems.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.chats_shared_empty),
                            color = TelefamTheme.extendedColors.mutedText
                        )
                    }
                }
                else -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.sharedMediaItems, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!item.mediaUrl.isNullOrBlank() && item.envelopeType != "VOICE") {
                                        SubcomposeAsyncImage(
                                            model = ImageRequest.Builder(context).data(item.mediaUrl).build(),
                                            imageLoader = gifLoader,
                                            contentDescription = item.stickerTitle,
                                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(TelefamTheme.extendedColors.chatPurpleTint),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = when (item.envelopeType) {
                                                    "VOICE" -> Lucide.Mic
                                                    "TEXT" -> Lucide.Link
                                                    else -> Lucide.Image
                                                },
                                                contentDescription = null,
                                                tint = purple,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.stickerTitle?.takeIf { it.isNotBlank() } ?: item.plaintext.ifBlank { item.envelopeType },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                        )
                                        Text(
                                            text = formatChatTimestamp(item.createdAtEpochMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TelefamTheme.extendedColors.mutedText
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamE2eeBackupSheet(
    state: ChatUiState,
    controller: TelefamChatController,
    onDismiss: () -> Unit
) {
    val purple = TelefamTheme.extendedColors.chatPurple
    val clipboard = LocalClipboardManager.current
    var pinInput by remember { mutableStateOf("") }
    var pairingSecret by remember { mutableStateOf("") }
    var importCode by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.KeyRound, contentDescription = null, tint = purple, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.chats_menu_backup),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }

            state.backupToast?.let { toast ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TelefamTheme.extendedColors.chatPurpleTint,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = toast,
                        color = purple,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            OutlinedTextField(
                value = pinInput,
                onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(12) },
                label = { Text(stringResource(R.string.chats_e2ee_backup_pin_hint)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = purple, cursorColor = purple),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { controller.savePinBackup(pinInput) },
                    enabled = !state.isBackupBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = purple, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.chats_e2ee_backup_save), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { controller.recoverPinBackup(pinInput) },
                    enabled = !state.isBackupBusy && (state.serverBackupExists != false),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, purple),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.chats_e2ee_backup_restore), color = purple, maxLines = 1)
                }
            }

            HorizontalDivider(color = TelefamTheme.extendedColors.cardBorder)

            OutlinedTextField(
                value = pairingSecret,
                onValueChange = { pairingSecret = it.take(32) },
                label = { Text(stringResource(R.string.chats_e2ee_pair_secret_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = purple, cursorColor = purple),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { controller.exportDeviceCode(pairingSecret) },
                enabled = !state.isBackupBusy,
                colors = ButtonDefaults.buttonColors(containerColor = purple, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Lucide.QrCode, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.chats_e2ee_link_export))
            }

            state.exportedPairingCode?.let { code ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TelefamTheme.extendedColors.chatPurpleTint,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { clipboard.setText(AnnotatedString(code)) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = code,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Lucide.Copy, contentDescription = stringResource(R.string.chats_e2ee_copy), tint = purple, modifier = Modifier.size(16.dp))
                    }
                }
            }

            OutlinedTextField(
                value = importCode,
                onValueChange = { importCode = it.trim() },
                label = { Text(stringResource(R.string.chats_e2ee_pair_code_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = purple, cursorColor = purple),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedButton(
                onClick = { controller.importDeviceCode(importCode, pairingSecret) },
                enabled = !state.isBackupBusy && importCode.isNotBlank() && pairingSecret.length >= 6,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, purple),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.chats_e2ee_link_import), color = purple)
            }
        }
    }
}
