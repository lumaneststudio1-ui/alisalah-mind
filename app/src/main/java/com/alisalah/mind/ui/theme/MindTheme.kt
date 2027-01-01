package com.alisalah.mind.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alisalah.mind.data.local.ThemeMode

// Authentic Samsung One UI 7 / 8 palette
val OneUiBlue = Color(0xFF0381FE)
val OneUiBlueDark = Color(0xFF4C9AFF)
val OneUiLightBackground = Color(0xFFF2F2F7)
val OneUiDarkBackground = Color(0xFF000000)
val OneUiDarkSurface = Color(0xFF1C1C1E)
val OneUiDarkSurfaceHigh = Color(0xFF2C2C2E)
val OneUiLightText = Color(0xFF111417)
val OneUiSecondaryTextLight = Color(0xFF6B7280)
val OneUiSecondaryTextDark = Color(0xFFA1A1A6)

// Galaxy AI signature subtle accents
val GalaxyViolet = Color(0xFF7C4DFF)
val GalaxyCyan = Color(0xFF00B8D4)
val GalaxyPink = Color(0xFFEC4899)
val GalaxyGreen = Color(0xFF13A55A)
val GalaxyOrange = Color(0xFFFF8F1F)

val LocalOneUiDark = staticCompositionLocalOf { true }

private val OneUiLightColors = lightColorScheme(
    primary = OneUiBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E9FF),
    onPrimaryContainer = Color(0xFF00315F),
    inversePrimary = Color(0xFF7EB8FF),
    secondary = Color(0xFF6C4CE0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAE1FF),
    onSecondaryContainer = Color(0xFF281260),
    tertiary = Color(0xFF0E8078),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD8F2EE),
    onTertiaryContainer = Color(0xFF002D29),
    background = OneUiLightBackground,
    onBackground = OneUiLightText,
    surface = Color.White,
    onSurface = OneUiLightText,
    surfaceVariant = Color(0xFFEDF0F4),
    onSurfaceVariant = OneUiSecondaryTextLight,
    surfaceTint = Color.Transparent,
    inverseSurface = OneUiDarkSurfaceHigh,
    inverseOnSurface = Color(0xFFF2F2F7),
    error = Color(0xFFFF3B30),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E3),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFFC9D0DA),
    outlineVariant = Color(0xFFE5E9F0),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFE9EDF2),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF5F7FA),
    surfaceContainerHighest = Color(0xFFEAEEF3),
    surfaceContainerLow = Color.White,
    surfaceContainerLowest = Color.White
)

private val OneUiDarkColors = darkColorScheme(
    primary = OneUiBlueDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF132F54),
    onPrimaryContainer = Color(0xFFD6E8FF),
    inversePrimary = Color(0xFF3D82F0),
    secondary = Color(0xFFA48CFF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF271E42),
    onSecondaryContainer = Color(0xFFEAE1FF),
    tertiary = Color(0xFF3CC7BC),
    onTertiary = Color(0xFF002F2B),
    tertiaryContainer = Color(0xFF103835),
    onTertiaryContainer = Color(0xFFC7F5F1),
    background = OneUiDarkBackground,
    onBackground = Color.White,
    surface = OneUiDarkSurface,
    onSurface = Color.White,
    surfaceVariant = OneUiDarkSurfaceHigh,
    onSurfaceVariant = OneUiSecondaryTextDark,
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFF2F2F7),
    inverseOnSurface = OneUiDarkSurface,
    error = Color(0xFFFF453A),
    onError = Color.White,
    errorContainer = Color(0xFF4E1916),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF3A3A3C),
    outlineVariant = Color(0xFF2C2C2E),
    surfaceBright = Color(0xFF2C2C2E),
    surfaceDim = Color(0xFF000000),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF262629),
    surfaceContainerHighest = Color(0xFF323236),
    surfaceContainerLow = Color(0xFF161618),
    surfaceContainerLowest = Color(0xFF000000)
)

private val OneUiTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 27.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.2).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.15).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 27.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.5.sp,
        lineHeight = 23.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.5.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private val OneUiShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

fun isOneUiDark(themeMode: ThemeMode, systemDark: Boolean): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun AliSalahMindTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val darkTheme = isOneUiDark(themeMode, isSystemInDarkTheme())
    val scheme = if (darkTheme) OneUiDarkColors else OneUiLightColors
    CompositionLocalProvider(
        LocalOneUiDark provides darkTheme,
        LocalContentColor provides scheme.onBackground
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = OneUiTypography,
            shapes = OneUiShapes,
            content = content
        )
    }
}
