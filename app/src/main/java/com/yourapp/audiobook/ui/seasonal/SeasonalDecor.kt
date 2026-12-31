package com.yourapp.audiobook.ui.seasonal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun SeasonalOverlay(modifier: Modifier = Modifier) {
    when (rememberSeasonalTheme()) {
        SeasonalTheme.NEW_YEAR -> if (rememberSeasonalOverlayEnabled()) Snowfall(modifier)
        SeasonalTheme.HALLOWEEN -> if (rememberSeasonalOverlayEnabled()) GhostDrift(modifier)
        SeasonalTheme.NONE -> Unit
    }
}

@Composable
fun SeasonalBarDecoration(modifier: Modifier = Modifier) {
    when (rememberSeasonalTheme()) {
        SeasonalTheme.NEW_YEAR -> NewYearGarland(modifier)
        SeasonalTheme.HALLOWEEN -> HalloweenBarDecoration(modifier)
        SeasonalTheme.NONE -> Unit
    }
}
