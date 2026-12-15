package com.telefam.developersforrum.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TelefamLogoEmblem(
    size: Dp = 76.dp,
    cornerRadius: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val deep = TelefamTheme.extendedColors.brandCrimsonDeep
    Box(
        modifier = modifier
            .size(size)
            .shadow(14.dp, RoundedCornerShape(cornerRadius), spotColor = crimson.copy(alpha = 0.45f))
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    colors = listOf(crimson, deep),
                    start = Offset(0f, 0f),
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(size * 0.2f)) {
            val w = this.size.width
            val h = this.size.height

            // Top specular 3D sheen inside badge
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(w * 0.28f, h * 0.15f),
                    radius = w * 0.85f
                )
            )

            // Upper wing (crisp white)
            val upperWing = Path().apply {
                moveTo(w * 0.96f, h * 0.08f)
                lineTo(w * 0.04f, h * 0.47f)
                lineTo(w * 0.42f, h * 0.60f)
                close()
            }
            drawPath(upperWing, Color.White)

            // Center fold shadow
            val fold = Path().apply {
                moveTo(w * 0.96f, h * 0.08f)
                lineTo(w * 0.42f, h * 0.60f)
                lineTo(w * 0.46f, h * 0.88f)
                close()
            }
            drawPath(fold, Color(0xFFEAECEF))

            // Lower wing
            val lowerWing = Path().apply {
                moveTo(w * 0.96f, h * 0.08f)
                lineTo(w * 0.56f, h * 0.66f)
                lineTo(w * 0.78f, h * 0.94f)
                close()
            }
            drawPath(lowerWing, Color.White)
        }
    }
}

@Composable
fun TelefamWordmark(
    fontSize: TextUnit = 34.sp,
    modifier: Modifier = Modifier
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold)) {
            append(stringResource(R.string.brand_tele))
        }
        withStyle(SpanStyle(color = crimson, fontWeight = FontWeight.Bold)) {
            append(stringResource(R.string.brand_fam))
        }
    }
    Text(
        text = text,
        fontSize = fontSize,
        letterSpacing = (-0.6).sp,
        modifier = modifier
    )
}

@Composable
fun Telefam3DCircleBadge(
    icon: ImageVector,
    contentDescription: String,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val deep = TelefamTheme.extendedColors.brandCrimsonDeep
    Box(
        modifier = modifier
            .size(size)
            .shadow(8.dp, CircleShape, spotColor = crimson.copy(alpha = 0.4f))
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(crimson, deep),
                    start = Offset(0f, 0f),
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun TelefamAuthWaveBackdrop(modifier: Modifier = Modifier) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val deep = TelefamTheme.extendedColors.brandCrimsonDeep
    val backdrop = TelefamTheme.extendedColors.authBackdrop

    Canvas(modifier = modifier.background(backdrop)) {
        val w = size.width
        val h = size.height

        // Top-left sweeping crimson wave
        val topWave = Path().apply {
            moveTo(0f, 0f)
            lineTo(w * 0.65f, 0f)
            cubicTo(w * 0.45f, h * 0.08f, w * 0.24f, h * 0.11f, 0f, h * 0.13f)
            close()
        }
        drawPath(
            path = topWave,
            brush = Brush.linearGradient(listOf(crimson, deep))
        )

        // Subtle watermark circle & dashed flight path
        drawCircle(
            color = crimson.copy(alpha = 0.06f),
            radius = w * 0.22f,
            center = Offset(w * 0.92f, h * 0.24f)
        )
        drawCircle(
            color = crimson.copy(alpha = 0.05f),
            radius = w * 0.18f,
            center = Offset(w * 0.05f, h * 0.36f)
        )

        // Bottom layered crimson waves matching reference
        val backBottomWave = Path().apply {
            moveTo(0f, h * 0.90f)
            cubicTo(w * 0.28f, h * 0.84f, w * 0.68f, h * 0.98f, w, h * 0.87f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(backBottomWave, color = crimson.copy(alpha = 0.25f))

        val midBottomWave = Path().apply {
            moveTo(0f, h * 0.93f)
            cubicTo(w * 0.35f, h * 0.87f, w * 0.72f, h * 0.99f, w, h * 0.90f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = midBottomWave,
            brush = Brush.horizontalGradient(listOf(crimson, deep))
        )

        // Dashed paperplane flight arc near bottom
        val arc = Path().apply {
            moveTo(w * 0.16f, h * 0.86f)
            quadraticTo(w * 0.24f, h * 0.90f, w * 0.30f, h * 0.84f)
        }
        drawPath(
            path = arc,
            color = crimson.copy(alpha = 0.55f),
            style = Stroke(
                width = 3f,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
            )
        )
    }
}

@Composable
fun GoogleGMark(modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier = modifier.size(size)) {
        val strokeWidth = this.size.width * 0.21f
        val r = this.size.width - strokeWidth
        val tl = Offset(strokeWidth / 2f, strokeWidth / 2f)
        val sz = androidx.compose.ui.geometry.Size(r, r)

        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -145f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = tl,
            size = sz,
            style = Stroke(strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = tl,
            size = sz,
            style = Stroke(strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 45f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = tl,
            size = sz,
            style = Stroke(strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -5f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = tl,
            size = sz,
            style = Stroke(strokeWidth, cap = StrokeCap.Butt)
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(this.size.width * 0.52f, this.size.height * 0.5f),
            end = Offset(this.size.width * 0.92f, this.size.height * 0.5f),
            strokeWidth = strokeWidth
        )
    }
}

@Composable
fun TelefamTaglineRow(modifier: Modifier = Modifier) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(width = 24.dp, height = 1.5.dp)
                .background(crimson.copy(alpha = 0.65f))
        )
        Text(
            text = stringResource(R.string.brand_tagline),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = TelefamTheme.extendedColors.mutedText,
            modifier = Modifier.padding(horizontal = 10.dp)
        )
        Box(
            modifier = Modifier
                .size(width = 24.dp, height = 1.5.dp)
                .background(crimson.copy(alpha = 0.65f))
        )
    }
}

@Composable
fun TelefamLiveCoverCanvas(modifier: Modifier = Modifier) {
    val isDark = isSystemInDarkTheme()
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val deep = TelefamTheme.extendedColors.brandCrimsonDeep
    val baseStart = if (isDark) Color(0xFF1E080D) else Color(0xFFFFD9DE)
    val baseMid = if (isDark) Color(0xFF420B13) else Color(0xFFFF9EA6)
    val baseEnd = if (isDark) Color(0xFF151520) else Color(0xFFFFECEE)

    val transition = rememberInfiniteTransition(label = "telefam_live_cover")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cover_phase"
    )
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cover_drift"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(baseStart, baseMid, baseEnd),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )

        // Glowing floating aurora orbs
        val orb1X = w * (0.24f + 0.14f * cos(phase.toDouble()).toFloat())
        val orb1Y = h * (0.34f + 0.16f * sin(drift.toDouble()).toFloat())
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(crimson.copy(alpha = if (isDark) 0.55f else 0.42f), Color.Transparent),
                center = Offset(orb1X, orb1Y),
                radius = w * 0.48f
            ),
            radius = w * 0.48f,
            center = Offset(orb1X, orb1Y)
        )

        val orb2X = w * (0.78f + 0.12f * sin(phase.toDouble()).toFloat())
        val orb2Y = h * (0.58f + 0.14f * cos(drift.toDouble()).toFloat())
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(deep.copy(alpha = if (isDark) 0.62f else 0.36f), Color.Transparent),
                center = Offset(orb2X, orb2Y),
                radius = w * 0.45f
            ),
            radius = w * 0.45f,
            center = Offset(orb2X, orb2Y)
        )

        val orb3X = w * (0.52f + 0.18f * cos((phase + 1.4f).toDouble()).toFloat())
        val orb3Y = h * (0.22f + 0.10f * sin((phase * 2.0).toDouble()).toFloat())
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFF758C).copy(alpha = if (isDark) 0.25f else 0.38f), Color.Transparent),
                center = Offset(orb3X, orb3Y),
                radius = w * 0.34f
            ),
            radius = w * 0.34f,
            center = Offset(orb3X, orb3Y)
        )

        // Flowing translucent crimson wave ribbons
        val wave1YOffset = h * (0.52f + 0.08f * sin(phase.toDouble()).toFloat())
        val wave1 = Path().apply {
            moveTo(0f, wave1YOffset)
            cubicTo(
                w * 0.30f, h * (0.24f + 0.12f * cos(phase.toDouble()).toFloat()),
                w * 0.66f, h * (0.86f + 0.10f * sin(drift.toDouble()).toFloat()),
                w, h * (0.42f + 0.09f * cos(drift.toDouble()).toFloat())
            )
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = wave1,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    crimson.copy(alpha = if (isDark) 0.32f else 0.24f),
                    deep.copy(alpha = if (isDark) 0.46f else 0.32f)
                )
            )
        )

        val wave2YOffset = h * (0.68f + 0.07f * cos(drift.toDouble()).toFloat())
        val wave2 = Path().apply {
            moveTo(0f, wave2YOffset)
            cubicTo(
                w * 0.36f, h * (0.88f - 0.11f * sin(phase.toDouble()).toFloat()),
                w * 0.72f, h * (0.38f + 0.12f * cos(phase.toDouble()).toFloat()),
                w, h * (0.66f + 0.08f * sin(drift.toDouble()).toFloat())
            )
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = wave2,
            color = (if (isDark) Color.White else crimson).copy(alpha = if (isDark) 0.06f else 0.12f)
        )
    }
}

