package com.yourapp.audiobook.ui.seasonal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val FlakeCount = 26
private const val SEED = 20260101
private const val NanosPerSecond = 1_000_000_000.0
private const val DissolveChance = 0.4f
private const val DissolveFadeLength = 0.2f
private val LightThemeFlakeColor = Color(0xFF7CB8E8)

private class Flake(
    val x: Float,
    val offset: Float,
    val speed: Float,
    val radiusDp: Float,
    val alpha: Float,
    val sway: Float,
    val phase: Float,
    val swayDp: Float,
)

@Composable
fun Snowfall(modifier: Modifier = Modifier) {
    val flakes = remember {
        val random = Random(SEED)
        List(FlakeCount) {
            Flake(
                x = random.nextFloat(),
                offset = random.nextFloat(),
                speed = 0.05f + random.nextFloat() * 0.07f,
                radiusDp = 2.2f + random.nextFloat() * 1.8f,
                alpha = 0.25f + random.nextFloat() * 0.35f,
                sway = 0.6f + random.nextFloat() * 0.9f,
                phase = random.nextFloat() * 6.28f,
                swayDp = 6f + random.nextFloat() * 10f,
            )
        }
    }
    val flakeColor = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        LightThemeFlakeColor
    } else {
        Color.White
    }
    val clock = LocalSeasonalClock.current
    Canvas(modifier.fillMaxSize()) {
        val t = clock.value / NanosPerSecond
        flakes.forEachIndexed { index, flake ->
            val radius = flake.radiusDp.dp.toPx()
            val travelled = flake.offset + t * flake.speed
            val progress = (travelled % 1.0).toFloat()
            val y = progress * (size.height + radius * 4f) - radius * 2f
            val x = flake.x * size.width + sin(t * flake.sway + flake.phase).toFloat() * flake.swayDp.dp.toPx()
            val alpha = flake.alpha * dissolveFactor(index, travelled.toInt(), progress)
            if (alpha > 0f) {
                val strokeWidth = 0.22f * radius
                repeat(3) { arm ->
                    val angle = arm * Math.PI / 3.0
                    val dx = cos(angle).toFloat() * radius
                    val dy = sin(angle).toFloat() * radius
                    drawLine(
                        color = flakeColor,
                        start = Offset(x - dx, y - dy),
                        end = Offset(x + dx, y + dy),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                        alpha = alpha,
                    )
                }
            }
        }
    }
}

private fun dissolveFactor(flakeIndex: Int, fallIndex: Int, progress: Float): Float {
    val hash = (flakeIndex * 73856093) xor (fallIndex * 19349663)
    val chance = (hash and 0xFFFF) / 65535f
    if (chance >= DissolveChance) return 1f
    val endsAt = 0.35f + ((hash ushr 16) and 0xFFFF) / 65535f * 0.5f
    val start = endsAt - DissolveFadeLength
    return (1f - (progress - start) / DissolveFadeLength).coerceIn(0f, 1f)
}
