package com.alisalah.mind.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.alisalah.mind.data.local.ThemeMode

val MindBlue = Color(0xFF0381FE)
val MindBlueSoft = Color(0xFF2B95FF)
val MindBlueContainerDark = Color(0xFF0F2947)
val MindBlueContainerLight = Color(0xFFE3F0FF)

private val DarkColors = darkColorScheme(
    primary = MindBlueSoft,
    onPrimary = Color.White,
    primaryContainer = MindBlueContainerDark,
    onPrimaryContainer = Color(0xFFD0E7FF),
    secondary = Color(0xFF8B5CF6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF281C44),
    onSecondaryContainer = Color(0xFFE5DAFF),
    tertiary = Color(0xFF10B981),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F6F8),
    surface = Color(0xFF0D0E11),
    onSurface = Color(0xFFF5F6F8),
    surfaceVariant = Color(0xFF1C1C21),
    onSurfaceVariant = Color(0xFFA6AAB5),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF141519),
    surfaceContainer = Color(0xFF1C1D22),
    surfaceContainerHigh = Color(0xFF24262C),
    surfaceContainerHighest = Color(0xFF2E3038),
    outline = Color(0xFF343740),
    outlineVariant = Color(0xFF262830),
    error = Color(0xFFF87171),
    onError = Color(0xFF300808)
)

private val LightColors = lightColorScheme(
    primary = MindBlue,
    onPrimary = Color.White,
    primaryContainer = MindBlueContainerLight,
    onPrimaryContainer = Color(0xFF00315E),
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    tertiary = Color(0xFF059669),
    background = Color(0xFFF2F2F7),
    onBackground = Color(0xFF111318),
    surface = Color(0xFFF2F2F7),
    onSurface = Color(0xFF111318),
    surfaceVariant = Color(0xFFE7E8EF),
    onSurfaceVariant = Color(0xFF5B6170),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF8F9FC),
    surfaceContainerHigh = Color(0xFFECEEF3),
    surfaceContainerHighest = Color(0xFFE2E4EB),
    outline = Color(0xFFCBD0DC),
    outlineVariant = Color(0xFFE3E5EC),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val MindTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun AliSalahMindTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (isDark) DarkColors else LightColors,
        typography = MindTypography,
        content = content
    )
}
