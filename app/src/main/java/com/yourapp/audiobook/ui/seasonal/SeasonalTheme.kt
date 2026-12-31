package com.yourapp.audiobook.ui.seasonal

import com.yourapp.audiobook.data.SettingsStore
import java.util.Calendar

enum class SeasonalTheme {
    NONE,
    HALLOWEEN,
    NEW_YEAR,
}

private const val NEW_YEAR_FROM_DAY = 15
private const val NEW_YEAR_TO_DAY = 20
private const val HALLOWEEN_FROM_DAY = 20
private const val HALLOWEEN_TO_DAY = 2

fun seasonalThemeAt(nowMillis: Long): SeasonalTheme {
    val calendar = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val month = calendar.get(Calendar.MONTH)
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    return when {
        month == Calendar.DECEMBER && day >= NEW_YEAR_FROM_DAY -> SeasonalTheme.NEW_YEAR
        month == Calendar.JANUARY && day <= NEW_YEAR_TO_DAY -> SeasonalTheme.NEW_YEAR
        month == Calendar.OCTOBER && day >= HALLOWEEN_FROM_DAY -> SeasonalTheme.HALLOWEEN
        month == Calendar.NOVEMBER && day <= HALLOWEEN_TO_DAY -> SeasonalTheme.HALLOWEEN
        else -> SeasonalTheme.NONE
    }
}

fun seasonalThemeFor(setting: String, nowMillis: Long): SeasonalTheme = when (setting) {
    SettingsStore.HOLIDAY_NEW_YEAR -> SeasonalTheme.NEW_YEAR
    SettingsStore.HOLIDAY_HALLOWEEN -> SeasonalTheme.HALLOWEEN
    SettingsStore.HOLIDAY_NONE -> SeasonalTheme.NONE
    else -> seasonalThemeAt(nowMillis)
}
