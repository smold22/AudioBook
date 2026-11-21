package com.yourapp.audiobook.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.yourapp.audiobook.UiModeRouter

/** Резервная схема для устройств без динамического цвета (Android 11 и ниже, Android TV). */
private fun fallbackColorScheme(dark: Boolean): ColorScheme {
    val palette = DefaultAccentPalette
    return if (dark) {
        darkColorScheme(
            primary = palette.darkPrimary,
            secondary = palette.darkSecondary,
            tertiary = palette.darkTertiary,
            primaryContainer = palette.darkPrimaryContainer,
            secondaryContainer = palette.darkSecondaryContainer,
        )
    } else {
        lightColorScheme(
            primary = palette.lightPrimary,
            secondary = palette.lightSecondary,
            tertiary = palette.lightTertiary,
            primaryContainer = palette.lightPrimaryContainer,
            secondaryContainer = palette.lightSecondaryContainer,
        )
    }
}

@Composable
fun AudioBookTheme(
    darkTheme: Boolean? = null,
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    fontScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val useDark = darkTheme ?: isSystemInDarkTheme()
    val context = LocalContext.current
    // На Android TV динамический цвет даёт сломанную палитру, поэтому там
    // используется фиксированная схема. На остальных устройствах цвет
    // берётся из системы, без ручной настройки.
    val useDynamic = dynamicColor &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !UiModeRouter.isTvDevice(context)
    val colorScheme = when {
        useDynamic -> if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> fallbackColorScheme(useDark)
    }.let { base -> if (useDark) base.copy(primary = Color(0xFFE8DEF8), secondary = base.secondary) else base }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDark
                isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = density.density,
            fontScale = density.fontScale * fontScale,
        ),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
        ) {
            // Явно задаём цвет контента: в новых версиях Material3
            // LocalContentColor для сгенерированной схемы может быть чёрным,
            // из-за чего текст и иконки без явного цвета в тёмной теме чёрные.
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onSurface,
            ) {
                content()
            }
        }
    }
}
