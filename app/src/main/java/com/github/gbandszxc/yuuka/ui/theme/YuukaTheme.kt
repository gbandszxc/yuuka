package com.github.gbandszxc.yuuka.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import com.github.gbandszxc.yuuka.data.repository.ThemeMode

val LocalYuukaColors = staticCompositionLocalOf { LightYuukaColors }
val LocalYuukaMotion = staticCompositionLocalOf {
    YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true)
}

@Composable
fun YuukaTheme(
    themeMode: ThemeMode,
    motionPreset: MotionSpeedPreset,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = if (useDark) DarkYuukaColors else LightYuukaColors
    val systemAnim = remember(context) { YuukaMotionSpec.isSystemAnimationsEnabled(context) }
    val motionSpec = remember(motionPreset, systemAnim) {
        YuukaMotionSpec(motionPreset, systemAnim)
    }

    val materialScheme = remember(useDark, colors) {
        if (useDark) {
            darkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                background = colors.canvas,
                onBackground = colors.textPrimary,
                surface = colors.surface,
                onSurface = colors.textPrimary,
                surfaceVariant = colors.surfaceElevated,
                onSurfaceVariant = colors.textSecondary,
                outline = colors.outline,
                error = colors.danger,
            )
        } else {
            lightColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                background = colors.canvas,
                onBackground = colors.textPrimary,
                surface = colors.surface,
                onSurface = colors.textPrimary,
                surfaceVariant = colors.surfaceElevated,
                onSurfaceVariant = colors.textSecondary,
                outline = colors.outline,
                error = colors.danger,
            )
        }
    }

    CompositionLocalProvider(
        LocalYuukaColors provides colors,
        LocalYuukaMotion provides motionSpec,
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content,
        )
    }
}
