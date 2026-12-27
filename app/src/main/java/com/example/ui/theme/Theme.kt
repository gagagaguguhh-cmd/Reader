package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.local.AppThemeMode

private val AmoledColorScheme = darkColorScheme(
    primary = CrimsonLight,
    onPrimary = Color.White,
    primaryContainer = CrimsonContainerDark,
    onPrimaryContainer = Color(0xFFFFB3B9),
    secondary = JadeEmerald,
    onSecondary = Color(0xFF002116),
    secondaryContainer = JadeContainerDark,
    onSecondaryContainer = Color(0xFF6EE7B7),
    tertiary = AmberGold,
    onTertiary = Color(0xFF2B1C00),
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = Color(0xFFFCD34D),
    background = AmoledBg,
    onBackground = InkLight,
    surface = AmoledSurface,
    onSurface = InkLight,
    surfaceVariant = AmoledSurfaceContainer,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = AmoledBg,
    surfaceContainerLow = AmoledSurface,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceHigh,
    surfaceContainerHighest = Color(0xFF262A36),
    outline = AmoledOutline,
    outlineVariant = Color(0xFF1A1D26),
    error = Color(0xFFFB7185),
    onError = Color(0xFF3B050F)
)

private val DarkColorScheme = darkColorScheme(
    primary = CrimsonLight,
    onPrimary = Color.White,
    primaryContainer = CrimsonContainerDark,
    onPrimaryContainer = Color(0xFFFFB3B9),
    secondary = JadeEmerald,
    onSecondary = Color(0xFF002116),
    secondaryContainer = JadeContainerDark,
    onSecondaryContainer = Color(0xFF6EE7B7),
    tertiary = AmberGold,
    onTertiary = Color(0xFF2B1C00),
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = Color(0xFFFCD34D),
    background = DarkBg,
    onBackground = InkLight,
    surface = DarkSurface,
    onSurface = InkLight,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Color(0xFF0A0C10),
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = Color(0xFF32384A),
    outline = DarkOutline,
    outlineVariant = Color(0xFF232836),
    error = Color(0xFFFB7185),
    onError = Color(0xFF3B050F)
)

private val LightColorScheme = lightColorScheme(
    primary = CrimsonPrimary,
    onPrimary = Color.White,
    primaryContainer = CrimsonContainerLight,
    onPrimaryContainer = CrimsonDeep,
    secondary = Color(0xFF059669),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF92400E),
    background = PaperBg,
    onBackground = InkDark,
    surface = PaperSurface,
    onSurface = InkDark,
    surfaceVariant = PaperSurfaceContainer,
    onSurfaceVariant = InkDarkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFCFBF8),
    surfaceContainer = PaperSurfaceContainer,
    surfaceContainerHigh = PaperSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDCD6C9),
    outline = PaperOutline,
    outlineVariant = Color(0xFFE7E2D8),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ShinigamiTheme(
    themeMode: AppThemeMode = AppThemeMode.AMOLED,
    content: @Composable () -> Unit
) {
    val isLight = themeMode == AppThemeMode.LIGHT
    val colorScheme = when (themeMode) {
        AppThemeMode.AMOLED -> AmoledColorScheme
        AppThemeMode.DARK -> DarkColorScheme
        AppThemeMode.LIGHT -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = isLight
            controller.isAppearanceLightNavigationBars = isLight
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
