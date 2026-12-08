package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppFontFamilyOption

val NexoSansFont = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
val NexoMonoFont = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))
val BeVietnamFont = FontFamily(Font(R.font.be_vietnam_pro, FontWeight.Normal))
val InterFont = FontFamily(Font(R.font.inter, FontWeight.Normal))
val RobotoFont = FontFamily(Font(R.font.roboto, FontWeight.Normal))
val NunitoFont = FontFamily(Font(R.font.nunito, FontWeight.Normal))
val MerriweatherFont = FontFamily(Font(R.font.merriweather, FontWeight.Normal))

fun resolveComposeFontFamily(option: AppFontFamilyOption): FontFamily = when (option) {
    AppFontFamilyOption.PLUS_JAKARTA -> NexoSansFont
    AppFontFamilyOption.BE_VIETNAM -> BeVietnamFont
    AppFontFamilyOption.INTER -> InterFont
    AppFontFamilyOption.ROBOTO -> RobotoFont
    AppFontFamilyOption.NUNITO -> NunitoFont
    AppFontFamilyOption.MERRIWEATHER -> MerriweatherFont
    AppFontFamilyOption.JETBRAINS_MONO -> NexoMonoFont
    AppFontFamilyOption.SYSTEM -> FontFamily.Default
}

fun createNexoTypography(
    scale: Float = 1.0f,
    fontOption: AppFontFamilyOption = AppFontFamilyOption.PLUS_JAKARTA,
): Typography {
    val activeFamily = resolveComposeFontFamily(fontOption)
    fun s(v: Float) = (v * scale).sp
    return Typography(
        headlineMedium = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.Bold,
            fontSize = s(24f),
            lineHeight = s(31f),
        ),
        titleLarge = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.Bold,
            fontSize = s(20f),
            lineHeight = s(26f),
        ),
        titleMedium = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = s(16f),
            lineHeight = s(22f),
        ),
        bodyLarge = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.Normal,
            fontSize = s(15.5f),
            lineHeight = s(22.5f),
        ),
        bodyMedium = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.Normal,
            fontSize = s(14f),
            lineHeight = s(20f),
        ),
        bodySmall = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.Normal,
            fontSize = s(12.5f),
            lineHeight = s(17f),
        ),
        labelLarge = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = s(14f),
            lineHeight = s(18f),
        ),
        labelMedium = TextStyle(
            fontFamily = activeFamily,
            fontWeight = FontWeight.Medium,
            fontSize = s(12f),
            lineHeight = s(16f),
        ),
        labelSmall = TextStyle(
            fontFamily = NexoMonoFont,
            fontWeight = FontWeight.Normal,
            fontSize = s(11.5f),
            lineHeight = s(15f),
        ),
    )
}
