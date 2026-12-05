package io.milksu.manager.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import io.milksu.manager.ui.webui.MonetColorsProvider

@Composable
fun MaterialKernelSUTheme(
    appSettings: AppSettings,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDarkTheme = isSystemInDarkTheme()
    val darkTheme = appSettings.colorMode.isDark || (appSettings.colorMode.isSystem && systemDarkTheme)
    val amoledMode = appSettings.colorMode.isAmoled
    val dynamicColor = appSettings.keyColor == 0

    val colorScheme = rememberKernelSUColorScheme(
        seedColor = if (dynamicColor) Color.Unspecified else Color(appSettings.keyColor),
        isDark = darkTheme,
        isAmoled = amoledMode,
        paletteStyle = appSettings.paletteStyle,
        colorSpec = appSettings.colorSpec,
    )

    LaunchedEffect(darkTheme) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val animatedColorScheme = colorScheme.animateAsState()
    // Translucent surfaces so the global wallpaper shows through every screen (liquid-glass look).
    val glassAlpha = 0.62f
    val glassColorScheme = animatedColorScheme.copy(
        background = animatedColorScheme.background.copy(alpha = 0.34f),
        surface = animatedColorScheme.surface.copy(alpha = glassAlpha),
        surfaceBright = animatedColorScheme.surfaceBright.copy(alpha = glassAlpha),
        surfaceDim = animatedColorScheme.surfaceDim.copy(alpha = glassAlpha),
        surfaceContainerLowest = animatedColorScheme.surfaceContainerLowest.copy(alpha = glassAlpha),
        surfaceContainerLow = animatedColorScheme.surfaceContainerLow.copy(alpha = glassAlpha),
        surfaceContainer = animatedColorScheme.surfaceContainer.copy(alpha = glassAlpha),
        surfaceContainerHigh = animatedColorScheme.surfaceContainerHigh.copy(alpha = glassAlpha),
        surfaceContainerHighest = animatedColorScheme.surfaceContainerHighest.copy(alpha = glassAlpha),
    )

    MaterialExpressiveTheme(
        colorScheme = glassColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = {
            MonetColorsProvider.UpdateCss(colorScheme)
            content()
        }
    )
}
