package com.telefam.developersforrum.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Lucide
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.security.CropViewportParams
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.CropDraftState

@Composable
fun TelefamImageCropModal(
    draft: CropDraftState,
    onDismiss: () -> Unit,
    onConfirm: (CropViewportParams) -> Unit
) {
    var scale by remember(draft.stagedFile.absolutePath) { mutableFloatStateOf(1f) }
    var offsetX by remember(draft.stagedFile.absolutePath) { mutableFloatStateOf(0f) }
    var offsetY by remember(draft.stagedFile.absolutePath) { mutableFloatStateOf(0f) }

    val aspectRatio = if (draft.isAvatar) 1f else 16f / 9f
    val imageBitmap = remember(draft.stagedFile.absolutePath) { draft.previewBitmap.asImageBitmap() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("crop_cancel_button")
                    ) {
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = stringResource(R.string.profile_cancel)
                        )
                    }
                    Text(
                        text = stringResource(R.string.profile_crop_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(
                        onClick = {
                            onConfirm(
                                CropViewportParams(
                                    aspectRatio = aspectRatio,
                                    scale = scale,
                                    offsetXFraction = (offsetX / 300f).coerceIn(-1f, 1f),
                                    offsetYFraction = (offsetY / 300f).coerceIn(-1f, 1f)
                                )
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("crop_confirm_button")
                    ) {
                        Icon(
                            imageVector = Lucide.Check,
                            contentDescription = stringResource(R.string.profile_save),
                            tint = TelefamTheme.extendedColors.brandCrimson
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (draft.isAvatar) 1f else 1.25f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black)
                        .pointerInput(draft.stagedFile.absolutePath) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 4f)
                                val maxPan = 240f * scale
                                offsetX = (offsetX + pan.x).coerceIn(-maxPan, maxPan)
                                offsetY = (offsetY + pan.y).coerceIn(-maxPan, maxPan)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = stringResource(R.string.profile_crop_title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY
                            )
                    )

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val pad = size.minDimension * 0.08f
                        val frameWidth = size.width - pad * 2f
                        val frameHeight = if (draft.isAvatar) frameWidth else (frameWidth / (16f / 9f)).coerceAtMost(size.height - pad * 2f)
                        val left = (size.width - frameWidth) / 2f
                        val top = (size.height - frameHeight) / 2f
                        val cutout = Path().apply {
                            if (draft.isAvatar) {
                                addOval(Rect(left, top, left + frameWidth, top + frameHeight))
                            } else {
                                addRoundRect(
                                    RoundRect(
                                        left = left,
                                        top = top,
                                        right = left + frameWidth,
                                        bottom = top + frameHeight,
                                        cornerRadius = CornerRadius(18f, 18f)
                                    )
                                )
                            }
                        }
                        clipPath(cutout, clipOp = ClipOp.Difference) {
                            drawRect(Color.Black.copy(alpha = 0.58f))
                        }
                        drawPath(
                            path = cutout,
                            color = Color.White,
                            style = Stroke(width = 3f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Slider(
                    value = scale,
                    onValueChange = { scale = it.coerceIn(1f, 4f) },
                    valueRange = 1f..4f,
                    colors = SliderDefaults.colors(
                        thumbColor = TelefamTheme.extendedColors.brandCrimson,
                        activeTrackColor = TelefamTheme.extendedColors.brandCrimson
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("crop_zoom_slider")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        onConfirm(
                            CropViewportParams(
                                aspectRatio = aspectRatio,
                                scale = scale,
                                offsetXFraction = (offsetX / 300f).coerceIn(-1f, 1f),
                                offsetYFraction = (offsetY / 300f).coerceIn(-1f, 1f)
                            )
                        )
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TelefamTheme.extendedColors.brandCrimson),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("crop_save_button")
                ) {
                    Text(stringResource(R.string.profile_save), color = Color.White)
                }
            }
        }
    }
}
