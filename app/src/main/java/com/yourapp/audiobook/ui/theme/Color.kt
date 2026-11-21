package com.yourapp.audiobook.ui.theme

import androidx.compose.ui.graphics.Color

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

/**
 * Палитра по умолчанию для устройств без динамического цвета
 * (Android 11 и ниже, Android TV). Выбор акцента в настройках убран:
 * цвет берётся из системы, если она его поддерживает.
 */
val DefaultAccentPalette = AccentPalette(
    lightPrimary = Purple40,
    lightSecondary = PurpleGrey40,
    lightTertiary = Pink40,
    lightPrimaryContainer = Color(0xFFEADDFF),
    lightSecondaryContainer = Color(0xFFE8DEF8),
    darkPrimary = Purple80,
    darkSecondary = PurpleGrey80,
    darkTertiary = Pink80,
    darkPrimaryContainer = Color(0xFF4F378B),
    darkSecondaryContainer = Color(0xFF4A445D),
)

/** Основные цвета для светлой и тёмной темы. */
data class AccentPalette(
    val lightPrimary: Color,
    val lightSecondary: Color,
    val lightTertiary: Color,
    val lightPrimaryContainer: Color,
    val lightSecondaryContainer: Color,
    val darkPrimary: Color,
    val darkSecondary: Color,
    val darkTertiary: Color,
    val darkPrimaryContainer: Color,
    val darkSecondaryContainer: Color,
)
