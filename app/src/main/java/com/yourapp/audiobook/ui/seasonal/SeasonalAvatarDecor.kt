package com.yourapp.audiobook.ui.seasonal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.unit.dp

@Composable
fun Modifier.seasonalAvatarDecor(): Modifier {
    val theme = rememberSeasonalTheme()
    return when (theme) {
        SeasonalTheme.HALLOWEEN -> drawWithCache {
            onDrawWithContent {
                drawContent()
                drawWitchHat(size.minDimension)
            }
        }
        SeasonalTheme.NEW_YEAR -> drawWithCache {
            val cap = buildSnowCapPath(size.width, capHeight = 4.dp.toPx())
            onDrawWithContent {
                drawContent()
                drawSnowCap(cap)
            }
        }
        SeasonalTheme.NONE -> this
    }
}
