package com.scrollsay.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.scrollsay.app.R
import com.scrollsay.app.core.Palette

val SSButter = Color(Palette.BUTTER)
val SSButterDeep = Color(Palette.BUTTER_DEEP)
val SSInk = Color(Palette.INK)
val SSPaper = Color(Palette.PAPER)
val SSTomato = Color(Palette.TOMATO)
val SSCobalt = Color(Palette.COBALT)
val SSMint = Color(Palette.MINT)
val SSInkMuted = Color(Palette.INK_MUTED)

val Bowlby = FontFamily(Font(R.font.bowlby_one_regular, FontWeight.Normal))

val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
)

val ScrollSayTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = Bowlby,
        fontWeight = FontWeight.Normal,
        fontSize = 42.sp,
        lineHeight = 42.sp,
        letterSpacing = 0.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = Bowlby,
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 33.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = Bowlby,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

private val ScrollSayColors = lightColorScheme(
    primary = SSInk,
    onPrimary = SSPaper,
    primaryContainer = SSButter,
    onPrimaryContainer = SSInk,
    secondary = SSCobalt,
    onSecondary = SSPaper,
    secondaryContainer = SSMint,
    onSecondaryContainer = SSInk,
    tertiary = SSTomato,
    onTertiary = SSPaper,
    background = SSButter,
    onBackground = SSInk,
    surface = SSPaper,
    onSurface = SSInk,
    surfaceVariant = SSButter,
    onSurfaceVariant = SSInkMuted,
    outline = SSInk,
    error = SSTomato,
    onError = SSPaper,
)

@Composable
fun ScrollSayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ScrollSayColors,
        typography = ScrollSayTypography,
        content = content,
    )
}
