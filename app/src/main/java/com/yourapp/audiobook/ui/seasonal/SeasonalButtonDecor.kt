package com.yourapp.audiobook.ui.seasonal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

/**
 * Накладка на главную кнопку: на Хэллоуин — паутина в углу, паук, изредка спускающийся на нити;
 * на Новый год — снежная шапка. Рисуется поверх кнопки.
 */
@Composable
fun Modifier.seasonalButtonDecor(): Modifier {
    val theme = rememberSeasonalTheme()
    val phase = rememberSpiderPhase()
    return when (theme) {
        SeasonalTheme.NONE -> this
        SeasonalTheme.NEW_YEAR -> drawWithCache {
            val cap = buildSnowCapPath(
                totalWidth = size.width,
                capHeight = 4.dp.toPx(),
                inset = (size.height / 2f).coerceIn(10.dp.toPx(), 28.dp.toPx()),
                topOffset = 1.dp.toPx(),
            )
            onDrawWithContent {
                drawContent()
                drawSnowCap(cap)
            }
        }
        SeasonalTheme.HALLOWEEN -> drawWithCache {
            val web = buildCornerWeb(
                corner = Offset(size.width, 0f),
                direction = -1f,
                radius = minOf(size.height * 0.95f, 64.dp.toPx()),
                strokeWidth = 1.3.dp.toPx(),
            )
            val spiderX = size.width - 56.dp.toPx()
            val spiderY = size.height * 0.62f
            onDrawWithContent {
                drawContent()
                drawCornerWeb(web)
                drawSpiderOnThread(spiderX, spiderY, phase.value)
            }
        }
    }
}
