package com.telefam.developersforrum.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class TelefamExtendedColors(
    val brandCrimson: Color,
    val brandCrimsonDeep: Color,
    val brandTint: Color,
    val cardBorder: Color,
    val mutedText: Color,
    val authBackdrop: Color,
    val warningBanner: Color,
    val verifiedBadge: Color,
    val onlineGreen: Color = TelefamPalette.OnlineGreen,
    val chatPurple: Color = TelefamPalette.ChatPurplePrimary,
    val chatPurpleBright: Color = TelefamPalette.ChatPurpleBright,
    val chatPurpleDeep: Color = TelefamPalette.ChatPurpleDeep,
    val chatPurpleTint: Color = TelefamPalette.ChatPurpleTintLight,
    val chatWallpaper: Color = TelefamPalette.ChatWallpaperLight,
    val chatDoodleStroke: Color = TelefamPalette.ChatDoodleLight,
    val chatBubbleReceived: Color = TelefamPalette.ChatCardLight
)

private val LocalTelefamColors = staticCompositionLocalOf {
    TelefamExtendedColors(
        brandCrimson = TelefamPalette.CrimsonPrimary,
        brandCrimsonDeep = TelefamPalette.CrimsonDark,
        brandTint = TelefamPalette.CrimsonTint,
        cardBorder = TelefamPalette.LightBorder,
        mutedText = TelefamPalette.LightMuted,
        authBackdrop = TelefamPalette.BlushSurface,
        warningBanner = TelefamPalette.WarningAmber,
        verifiedBadge = TelefamPalette.VerifiedGreen
    )
}

private val LightColorScheme = lightColorScheme(
    primary = TelefamPalette.CrimsonPrimary,
    onPrimary = Color.White,
    primaryContainer = TelefamPalette.CrimsonTint,
    onPrimaryContainer = TelefamPalette.CrimsonDark,
    secondary = TelefamPalette.CrimsonDark,
    onSecondary = Color.White,
    background = TelefamPalette.LightBackground,
    onBackground = TelefamPalette.LightInk,
    surface = TelefamPalette.LightSurface,
    onSurface = TelefamPalette.LightInk,
    surfaceVariant = TelefamPalette.LightCard,
    onSurfaceVariant = TelefamPalette.LightMuted,
    outline = TelefamPalette.LightBorder,
    error = TelefamPalette.CrimsonPrimary
)

private val DarkColorScheme = darkColorScheme(
    primary = TelefamPalette.CrimsonBright,
    onPrimary = Color.White,
    primaryContainer = TelefamPalette.CrimsonDark,
    onPrimaryContainer = Color.White,
    secondary = TelefamPalette.CrimsonPrimary,
    onSecondary = Color.White,
    background = TelefamPalette.DarkBackground,
    onBackground = TelefamPalette.DarkInk,
    surface = TelefamPalette.DarkSurface,
    onSurface = TelefamPalette.DarkInk,
    surfaceVariant = TelefamPalette.DarkCard,
    onSurfaceVariant = TelefamPalette.DarkMuted,
    outline = TelefamPalette.DarkBorder,
    error = TelefamPalette.CrimsonBright
)

private val TelefamShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

object TelefamTheme {
    val extendedColors: TelefamExtendedColors
        @Composable get() = LocalTelefamColors.current
}

@Composable
fun TelefamTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) {
        TelefamExtendedColors(
            brandCrimson = TelefamPalette.CrimsonBright,
            brandCrimsonDeep = TelefamPalette.CrimsonDark,
            brandTint = TelefamPalette.CrimsonDark.copy(alpha = 0.25f),
            cardBorder = TelefamPalette.DarkBorder,
            mutedText = TelefamPalette.DarkMuted,
            authBackdrop = TelefamPalette.DarkBackground,
            warningBanner = TelefamPalette.WarningAmber,
            verifiedBadge = TelefamPalette.VerifiedGreen,
            onlineGreen = TelefamPalette.OnlineGreen,
            chatPurple = TelefamPalette.ChatPurpleBright,
            chatPurpleBright = TelefamPalette.ChatPurpleBright,
            chatPurpleDeep = TelefamPalette.ChatPurpleDeep,
            chatPurpleTint = TelefamPalette.ChatPurpleTintDark,
            chatWallpaper = TelefamPalette.ChatWallpaperDark,
            chatDoodleStroke = TelefamPalette.ChatDoodleDark,
            chatBubbleReceived = TelefamPalette.ChatCardDark
        )
    } else {
        TelefamExtendedColors(
            brandCrimson = TelefamPalette.CrimsonPrimary,
            brandCrimsonDeep = TelefamPalette.CrimsonDark,
            brandTint = TelefamPalette.CrimsonTint,
            cardBorder = TelefamPalette.LightBorder,
            mutedText = TelefamPalette.LightMuted,
            authBackdrop = TelefamPalette.BlushSurface,
            warningBanner = TelefamPalette.WarningAmber,
            verifiedBadge = TelefamPalette.VerifiedGreen,
            onlineGreen = TelefamPalette.OnlineGreen,
            chatPurple = TelefamPalette.ChatPurplePrimary,
            chatPurpleBright = TelefamPalette.ChatPurpleBright,
            chatPurpleDeep = TelefamPalette.ChatPurpleDeep,
            chatPurpleTint = TelefamPalette.ChatPurpleTintLight,
            chatWallpaper = TelefamPalette.ChatWallpaperLight,
            chatDoodleStroke = TelefamPalette.ChatDoodleLight,
            chatBubbleReceived = TelefamPalette.ChatCardLight
        )
    }

    CompositionLocalProvider(LocalTelefamColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TelefamTypography,
            shapes = TelefamShapes,
            content = content
        )
    }
}
