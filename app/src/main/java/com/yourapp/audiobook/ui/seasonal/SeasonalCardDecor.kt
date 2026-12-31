package com.yourapp.audiobook.ui.seasonal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private const val CobwebToCardWidth = 0.42f
private val CobwebLastDigits = 1..3

/**
 * Праздничная накладка на постер карточки: на Хэллоуин — паутина в углу при 1–3,
 * на Новый год — снежная шапка на всех обложках.
 */
@Composable
fun Modifier.seasonalCardDecor(itemId: Int): Modifier {
    val theme = rememberSeasonalTheme()
    val lastDigit = abs(itemId % 10)
    return when (theme) {
        SeasonalTheme.NONE -> this
        SeasonalTheme.HALLOWEEN -> if (lastDigit !in CobwebLastDigits) {
            this
        } else {
            drawWithCache {
                val web = buildCornerWeb(
                    corner = Offset.Zero,
                    direction = 1f,
                    radius = size.width * CobwebToCardWidth,
                    strokeWidth = 1.3.dp.toPx(),
                )
                onDrawWithContent {
                    drawContent()
                    drawCornerWeb(web)
                }
            }
        }
        SeasonalTheme.NEW_YEAR -> drawWithCache {
            val cap = buildSnowCapPath(size.width, capHeight = 4.dp.toPx())
            onDrawWithContent {
                drawContent()
                drawSnowCap(cap)
            }
        }
    }
}
