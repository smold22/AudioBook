package com.yourapp.audiobook.ui.seasonal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

val LocalSeasonalDecorationsEnabled: ProvidableCompositionLocal<Boolean> =
    staticCompositionLocalOf { true }

val LocalSeasonalThemeSetting: ProvidableCompositionLocal<String> =
    compositionLocalOf { "auto" }

@Composable
fun rememberSeasonalTheme(): SeasonalTheme {
    if (!LocalSeasonalDecorationsEnabled.current) return SeasonalTheme.NONE
    return rememberSeasonalThemeFor(LocalSeasonalThemeSetting.current)
}

@Composable
fun rememberSeasonalThemeFor(setting: String): SeasonalTheme {
    val nowMillis = System.currentTimeMillis()
    val dayIndex = nowMillis / MILLIS_PER_DAY
    return remember(setting, dayIndex) { seasonalThemeFor(setting, nowMillis) }
}

private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000
