package com.yourapp.audiobook.ui.seasonal

import androidx.compose.foundation.Canvas
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

private const val BubbleMillis = 3_000
private const val BubblePeriodNanos = BubbleMillis * 1_000_000L
private const val HomeRoute = "home"

/**
 * Иконка раздела навигации. Во время Хэллоуина вместо иконки «Главная»
 * рисуется ведьмин котёл с булькающим зельем.
 */
@Composable
fun SeasonalNavIcon(
    icon: ImageVector,
    label: String,
    route: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val theme = rememberSeasonalTheme()
    when {
        theme == SeasonalTheme.HALLOWEEN && route == HomeRoute -> {
            val clock = LocalSeasonalClock.current
            val running = rememberSeasonalAnimationsRunning()
            Canvas(
                modifier = modifier.semantics { contentDescription = label },
            ) {
                val cauldronSize = size.minDimension * 0.66f
                val base = Offset(size.width / 2f, size.height * 0.97f)
                val phase = if (running) {
                    ((clock.value % BubblePeriodNanos).toFloat() / BubblePeriodNanos.toFloat())
                } else {
                    0f
                }
                drawCauldron(
                    base = base,
                    size = cauldronSize,
                    phase = phase,
                )
            }
        }
        theme == SeasonalTheme.NEW_YEAR && route == HomeRoute -> {
            NewYearTreeIcon(label = label, modifier = modifier)
        }
        else -> {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = modifier,
            )
        }
    }
}
