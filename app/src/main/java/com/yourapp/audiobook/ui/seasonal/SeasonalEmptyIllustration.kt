package com.yourapp.audiobook.ui.seasonal

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.cos

private const val FloatMillis = 2_400
private const val BobPeriodNanos = FloatMillis * 2 * 1_000_000L

/** Хэллоуинская картинка пустого состояния: покачивающийся призрак рядом с надгробием. */
@Composable
fun SeasonalEmptyIllustration(modifier: Modifier = Modifier) {
    if (rememberSeasonalTheme() != SeasonalTheme.HALLOWEEN) return
    val clock = LocalSeasonalClock.current
    val running = rememberSeasonalAnimationsRunning()
    Canvas(modifier) {
        val h = size.height
        val w = size.width
        val bob = if (running) {
            val phase = (clock.value % BobPeriodNanos).toFloat() / BobPeriodNanos.toFloat()
            -cos(2f * PI.toFloat() * phase)
        } else {
            0f
        }
        drawTombstone(Offset(w * 0.78f, h), h * 0.42f)
        drawGhost(Offset(w * 0.4f, h * 0.48f + bob * h * 0.04f), h * 0.74f, 0.95f)
    }
}
