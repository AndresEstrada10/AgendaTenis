package com.example.agendatenis.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF66BB6A),
    onPrimary = Color(0xFF003305),
    primaryContainer = TennisGreenDark,
    onPrimaryContainer = TennisGreenContainer,
    secondary = TennisYellowAction,
    onSecondary = TennisOnYellow,
    secondaryContainer = Color(0xFF4D3B00),
    onSecondaryContainer = Color(0xFFFFE082),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = TennisRedContainerDark,
    onErrorContainer = TennisOnRedContainerDark,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline
)

private val LightColorScheme = lightColorScheme(
    primary = TennisGreenPrimary,
    onPrimary = Color.White,
    primaryContainer = TennisGreenContainer,
    onPrimaryContainer = TennisOnGreenContainer,
    secondary = TennisYellowAction,
    onSecondary = TennisOnYellow,
    secondaryContainer = TennisYellowActionContainer,
    onSecondaryContainer = TennisOnYellow,
    error = TennisRedDestructive,
    onError = TennisOnRed,
    errorContainer = TennisRedContainer,
    onErrorContainer = TennisOnRedContainerLight,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline
)

@Composable
fun AgendaTenisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = Shapes,
        content = content
    )
}
