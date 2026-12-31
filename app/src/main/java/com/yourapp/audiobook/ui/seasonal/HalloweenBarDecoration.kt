package com.yourapp.audiobook.ui.seasonal

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val DecorationHeight = 32.dp

/**
 * Хэллоуин на верхней кромке бара: тыква в левом углу, паутина в правом
 * и паук, периодически спускающийся на нити. Касания не перехватывает.
 */
@Composable
fun HalloweenBarDecoration(modifier: Modifier = Modifier, height: Dp = DecorationHeight) {
    val phase = rememberSpiderPhase()
    Spacer(
        modifier
            .fillMaxWidth()
            .height(height)
            .drawWithCache {
                val h = size.height
                val w = size.width
                val web = buildCornerWeb(Offset(w, 0f), -1f, h, 1.3.dp.toPx())
                val spiderX = w - 20.dp.toPx()
                val spiderLength = h * 0.72f
                onDrawBehind {
                    drawPumpkin(Offset(w * 0.038f, h), h * 0.55f)
                    drawCornerWeb(web)
                    drawSpiderOnThread(spiderX, spiderLength, phase.value)
                }
            },
    )
}
