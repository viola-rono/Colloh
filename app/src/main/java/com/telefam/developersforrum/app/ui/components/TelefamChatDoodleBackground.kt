package com.telefam.developersforrum.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TelefamChatDoodleBackground(modifier: Modifier = Modifier) {
    val wallpaper = TelefamTheme.extendedColors.chatWallpaper
    val strokeColor = TelefamTheme.extendedColors.chatDoodleStroke
    val accentStroke = TelefamTheme.extendedColors.chatPurple.copy(alpha = 0.16f)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(wallpaper)
    ) {
        val tile = 210.dp.toPx()
        val strokeWidth = 1.35.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cols = (size.width / tile).toInt() + 2
        val rows = (size.height / tile).toInt() + 2

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val ox = c * tile - (if (r % 2 == 1) tile * 0.35f else 0f)
                val oy = r * tile
                drawDoodleTile(ox, oy, tile, strokeColor, accentStroke, stroke)
            }
        }
    }
}

private fun DrawScope.drawDoodleTile(
    ox: Float,
    oy: Float,
    tile: Float,
    color: Color,
    accent: Color,
    stroke: Stroke
) {
    // 1. Gamepad
    withTransform({
        translate(ox + tile * 0.16f, oy + tile * 0.15f)
        rotate(-18f)
    }) {
        val w = tile * 0.18f
        val h = tile * 0.11f
        drawRoundRect(color, Offset(-w / 2f, -h / 2f), Size(w, h), CornerRadius(h * 0.45f), style = stroke)
        drawLine(color, Offset(-w * 0.25f, -h * 0.18f), Offset(-w * 0.25f, h * 0.18f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(-w * 0.33f, 0f), Offset(-w * 0.17f, 0f), stroke.width, StrokeCap.Round)
        drawCircle(accent, h * 0.11f, Offset(w * 0.22f, -h * 0.14f), style = stroke)
        drawCircle(accent, h * 0.11f, Offset(w * 0.31f, h * 0.10f), style = stroke)
    }

    // 2. Crown
    withTransform({
        translate(ox + tile * 0.46f, oy + tile * 0.13f)
        rotate(12f)
    }) {
        val s = tile * 0.11f
        val p = Path().apply {
            moveTo(-s, s * 0.55f)
            lineTo(-s * 1.15f, -s * 0.55f)
            lineTo(-s * 0.45f, 0f)
            lineTo(0f, -s * 0.7f)
            lineTo(s * 0.45f, 0f)
            lineTo(s * 1.15f, -s * 0.55f)
            lineTo(s, s * 0.55f)
            close()
        }
        drawPath(p, color, style = stroke)
    }

    // 3. Handheld Console
    withTransform({
        translate(ox + tile * 0.78f, oy + tile * 0.18f)
        rotate(22f)
    }) {
        val w = tile * 0.13f
        val h = tile * 0.19f
        drawRoundRect(color, Offset(-w / 2f, -h / 2f), Size(w, h), CornerRadius(w * 0.18f), style = stroke)
        drawRect(accent, Offset(-w * 0.34f, -h * 0.36f), Size(w * 0.68f, h * 0.36f), style = stroke)
        drawCircle(color, w * 0.08f, Offset(w * 0.2f, h * 0.22f), style = stroke)
        drawLine(color, Offset(-w * 0.24f, h * 0.15f), Offset(-w * 0.24f, h * 0.31f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(-w * 0.32f, h * 0.23f), Offset(-w * 0.16f, h * 0.23f), stroke.width, StrokeCap.Round)
    }

    // 4. Rocket
    withTransform({
        translate(ox + tile * 0.28f, oy + tile * 0.45f)
        rotate(34f)
    }) {
        val s = tile * 0.10f
        val body = Path().apply {
            moveTo(0f, -s * 1.2f)
            quadraticTo(s * 0.7f, -s * 0.2f, s * 0.42f, s * 0.85f)
            lineTo(-s * 0.42f, s * 0.85f)
            quadraticTo(-s * 0.7f, -s * 0.2f, 0f, -s * 1.2f)
            close()
        }
        drawPath(body, color, style = stroke)
        drawCircle(accent, s * 0.24f, Offset(0f, -s * 0.15f), style = stroke)
    }

    // 5. Heart speech bubble
    withTransform({
        translate(ox + tile * 0.62f, oy + tile * 0.44f)
        rotate(-10f)
    }) {
        val w = tile * 0.16f
        val h = tile * 0.12f
        drawRoundRect(color, Offset(-w / 2f, -h / 2f), Size(w, h), CornerRadius(h * 0.35f), style = stroke)
        drawCircle(accent, h * 0.16f, Offset(-w * 0.11f, -h * 0.05f), style = stroke)
        drawCircle(accent, h * 0.16f, Offset(w * 0.11f, -h * 0.05f), style = stroke)
    }

    // 6. Paper plane (Telefam signature)
    withTransform({
        translate(ox + tile * 0.86f, oy + tile * 0.56f)
        rotate(-20f)
    }) {
        val s = tile * 0.11f
        val plane = Path().apply {
            moveTo(s, -s * 0.6f)
            lineTo(-s, 0f)
            lineTo(-s * 0.15f, s * 0.35f)
            close()
            moveTo(s, -s * 0.6f)
            lineTo(s * 0.1f, s * 0.8f)
            lineTo(-s * 0.15f, s * 0.35f)
        }
        drawPath(plane, accent, style = stroke)
    }

    // 7. Dice + Star + Lock
    withTransform({
        translate(ox + tile * 0.14f, oy + tile * 0.78f)
        rotate(14f)
    }) {
        val s = tile * 0.10f
        drawRoundRect(color, Offset(-s, -s), Size(s * 2f, s * 2f), CornerRadius(s * 0.32f), style = stroke)
        drawCircle(color, s * 0.14f, Offset(-s * 0.42f, -s * 0.42f))
        drawCircle(color, s * 0.14f, Offset(0f, 0f))
        drawCircle(color, s * 0.14f, Offset(s * 0.42f, s * 0.42f))
    }

    // 8. Padlock (E2EE motif)
    withTransform({
        translate(ox + tile * 0.48f, oy + tile * 0.78f)
        rotate(-14f)
    }) {
        val w = tile * 0.11f
        val h = tile * 0.09f
        drawRoundRect(accent, Offset(-w / 2f, 0f), Size(w, h), CornerRadius(h * 0.25f), style = stroke)
        drawArc(
            color = accent,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(-w * 0.32f, -h * 0.62f),
            size = Size(w * 0.64f, h * 1.1f),
            style = stroke
        )
    }

    // 9. Star burst
    withTransform({
        translate(ox + tile * 0.76f, oy + tile * 0.84f)
        rotate(8f)
    }) {
        val outer = tile * 0.075f
        val inner = tile * 0.032f
        val star = Path().apply {
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) outer else inner
                val angle = (i * 36.0 - 90.0) * Math.PI / 180.0
                val x = (r * cos(angle)).toFloat()
                val y = (r * sin(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(star, color, style = stroke)
    }
}
