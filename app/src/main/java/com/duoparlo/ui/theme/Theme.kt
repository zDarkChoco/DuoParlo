package com.duoparlo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class DuoParloPaneColors(
    val userPaneBackground: Color,
    val localPaneBackground: Color,
    val userCardSurface: Color,
    val localCardSurface: Color,
    val userAccent: Color,
    val onUserAccent: Color,
    val userAccentContainer: Color,
    val onUserAccentContainer: Color,
    val localAccent: Color,
    val onLocalAccent: Color,
    val localAccentContainer: Color,
    val onLocalAccentContainer: Color,
    val cardBorder: Color,
    val mutedText: Color,
    val listeningContainer: Color,
    val onListeningContainer: Color,
    val listeningHalo: Color,
    val translatingContainer: Color,
    val onTranslatingContainer: Color,
    val disabledButtonContainer: Color,
    val disabledButtonContent: Color,
)

private val LightPaneColors = DuoParloPaneColors(
    userPaneBackground = Color(0xFFF3F6FC),
    localPaneBackground = Color(0xFFEDF7F4),
    userCardSurface = Color(0xFFFFFFFF),
    localCardSurface = Color(0xFFFFFFFF),
    userAccent = Color(0xFF1D4ED8),
    onUserAccent = Color(0xFFFFFFFF),
    userAccentContainer = Color(0xFFDBEAFE),
    onUserAccentContainer = Color(0xFF1E3A8A),
    localAccent = Color(0xFF0F766E),
    onLocalAccent = Color(0xFFFFFFFF),
    localAccentContainer = Color(0xFFCCFBF1),
    onLocalAccentContainer = Color(0xFF134E4A),
    cardBorder = Color(0xFFCBD5E1),
    mutedText = Color(0xFF475569),
    listeningContainer = Color(0xFFDC2626),
    onListeningContainer = Color(0xFFFFFFFF),
    listeningHalo = Color(0xFFFCA5A5),
    translatingContainer = Color(0xFF334155),
    onTranslatingContainer = Color(0xFFFFFFFF),
    disabledButtonContainer = Color(0xFFE2E8F0),
    disabledButtonContent = Color(0xFF64748B),
)

private val DarkPaneColors = DuoParloPaneColors(
    userPaneBackground = Color(0xFF0F172A),
    localPaneBackground = Color(0xFF0B1C1A),
    userCardSurface = Color(0xFF1E293B),
    localCardSurface = Color(0xFF132926),
    userAccent = Color(0xFF60A5FA),
    onUserAccent = Color(0xFF09162B),
    userAccentContainer = Color(0xFF1E3A8A),
    onUserAccentContainer = Color(0xFFDBEAFE),
    localAccent = Color(0xFF2DD4BF),
    onLocalAccent = Color(0xFF062622),
    localAccentContainer = Color(0xFF115E59),
    onLocalAccentContainer = Color(0xFFCCFBF1),
    cardBorder = Color(0xFF334155),
    mutedText = Color(0xFFCBD5E1),
    listeningContainer = Color(0xFFEF4444),
    onListeningContainer = Color(0xFFFFFFFF),
    listeningHalo = Color(0xFFF87171),
    translatingContainer = Color(0xFF475569),
    onTranslatingContainer = Color(0xFFF8FAFC),
    disabledButtonContainer = Color(0xFF1E293B),
    disabledButtonContent = Color(0xFF64748B),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF0F766E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF334155),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF09162B),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF062622),
    secondaryContainer = Color(0xFF115E59),
    onSecondaryContainer = Color(0xFFCCFBF1),
    background = Color(0xFF0B1120),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF1E293B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF334155),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF334155),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
)

private val DuoParloTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
    ),
)

private val LocalDuoParloPaneColors = staticCompositionLocalOf { LightPaneColors }

object DuoParloColors {
    val pane: DuoParloPaneColors
        @Composable
        @ReadOnlyComposable
        get() = LocalDuoParloPaneColors.current
}

@Composable
fun DuoParloTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val paneColors = if (darkTheme) DarkPaneColors else LightPaneColors

    CompositionLocalProvider(LocalDuoParloPaneColors provides paneColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DuoParloTypography,
            content = content,
        )
    }
}
