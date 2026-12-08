package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.example.data.AccentPreset
import com.example.data.AppFontFamilyOption

@Immutable
data class NexoColors(
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val card: Color,
    val border: Color,
    val scrim: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentBrush: Brush,
    val isDark: Boolean,
)

@Immutable
data class ChatTypographyConfig(
    val fontOption: AppFontFamilyOption = AppFontFamilyOption.PLUS_JAKARTA,
    val fontFamily: FontFamily = NexoSansFont,
    val fontScale: Float = 1.0f,
)

val LocalNexoColors = staticCompositionLocalOf {
    NexoColors(
        bg = NexoBgDark,
        surface = NexoSurfaceDark,
        surfaceElevated = NexoSurfaceElevatedDark,
        surfaceSubtle = NexoSurfaceSubtleDark,
        card = NexoCardDark,
        border = NexoBorderDark,
        scrim = Color.Black.copy(alpha = 0.62f),
        textPrimary = NexoTextPrimaryDark,
        textSecondary = NexoTextSecondaryDark,
        accentPrimary = NexoViolet,
        accentSecondary = NexoBlue,
        accentBrush = Brush.horizontalGradient(listOf(NexoViolet, NexoBlue)),
        isDark = true,
    )
}

val LocalChatTypography = staticCompositionLocalOf {
    ChatTypographyConfig()
}

@Composable
fun NexoTheme(
    darkTheme: Boolean = true,
    accentPreset: AccentPreset = AccentPreset.VIOLET_BLUE,
    appFontFamily: AppFontFamilyOption = AppFontFamilyOption.PLUS_JAKARTA,
    appFontScale: Float = 1.0f,
    chatFontFamily: AppFontFamilyOption = AppFontFamilyOption.PLUS_JAKARTA,
    chatFontScale: Float = 1.0f,
    content: @Composable () -> Unit,
) {
    val accentPrimary = Color(accentPreset.primaryHex)
    val accentSecondary = Color(accentPreset.secondaryHex)
    val accentBrush = Brush.linearGradient(listOf(accentPrimary, accentSecondary))

    val nexoColors = if (darkTheme) {
        NexoColors(
            bg = NexoBgDark,
            surface = NexoSurfaceDark,
            surfaceElevated = NexoSurfaceElevatedDark,
            surfaceSubtle = NexoSurfaceSubtleDark,
            card = NexoCardDark,
            border = NexoBorderDark,
            scrim = Color.Black.copy(alpha = 0.62f),
            textPrimary = NexoTextPrimaryDark,
            textSecondary = NexoTextSecondaryDark,
            accentPrimary = accentPrimary,
            accentSecondary = accentSecondary,
            accentBrush = accentBrush,
            isDark = true,
        )
    } else {
        NexoColors(
            bg = NexoBgLight,
            surface = NexoSurfaceLight,
            surfaceElevated = NexoSurfaceElevatedLight,
            surfaceSubtle = NexoSurfaceSubtleLight,
            card = NexoCardLight,
            border = NexoBorderLight,
            scrim = Color(0xFF0F172A).copy(alpha = 0.36f),
            textPrimary = NexoTextPrimaryLight,
            textSecondary = NexoTextSecondaryLight,
            accentPrimary = accentPrimary,
            accentSecondary = accentSecondary,
            accentBrush = accentBrush,
            isDark = false,
        )
    }

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = accentPrimary,
            onPrimary = Color.White,
            secondary = accentSecondary,
            onSecondary = Color.White,
            background = NexoBgDark,
            onBackground = NexoTextPrimaryDark,
            surface = NexoSurfaceDark,
            onSurface = NexoTextPrimaryDark,
            surfaceVariant = NexoSurfaceElevatedDark,
            onSurfaceVariant = NexoTextSecondaryDark,
            outline = NexoBorderDark,
            error = NexoDanger,
        )
    } else {
        lightColorScheme(
            primary = accentPrimary,
            onPrimary = Color.White,
            secondary = accentSecondary,
            onSecondary = Color.White,
            background = NexoBgLight,
            onBackground = NexoTextPrimaryLight,
            surface = NexoSurfaceLight,
            onSurface = NexoTextPrimaryLight,
            surfaceVariant = NexoSurfaceElevatedLight,
            onSurfaceVariant = NexoTextSecondaryLight,
            outline = NexoBorderLight,
            error = NexoDanger,
        )
    }

    val chatTypo = ChatTypographyConfig(
        fontOption = chatFontFamily,
        fontFamily = resolveComposeFontFamily(chatFontFamily),
        fontScale = chatFontScale,
    )

    CompositionLocalProvider(
        LocalNexoColors provides nexoColors,
        LocalChatTypography provides chatTypo,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = createNexoTypography(appFontScale, appFontFamily),
            content = content,
        )
    }
}
