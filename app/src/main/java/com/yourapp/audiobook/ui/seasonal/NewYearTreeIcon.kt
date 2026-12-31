package com.yourapp.audiobook.ui.seasonal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.yourapp.audiobook.R

/**
 * Новогодняя иконка раздела «Главная»: анимированная ёлочка из Lottie-файла
 * christmas_tree.json. Анимация синхронизирована с общим сезонным таймером
 * и останавливается, когда сезонные анимации выключены или приложение в фоне.
 */
@Composable
internal fun NewYearTreeIcon(
    label: String,
    modifier: Modifier = Modifier,
) {
    val compositionResult = rememberLottieComposition(
        LottieCompositionSpec.RawRes(R.raw.christmas_tree),
    )
    val composition: com.airbnb.lottie.LottieComposition? = compositionResult.value
    val clock = LocalSeasonalClock.current
    val running = rememberSeasonalAnimationsRunning()
    val durationNanos = remember(composition) {
        val durationMs = composition?.duration?.toLong() ?: 6_000L
        durationMs.coerceAtLeast(1L) * 1_000_000L
    }
    LottieAnimation(
        composition = composition,
        progress = {
            if (running) {
                ((clock.value % durationNanos).toFloat() / durationNanos.toFloat())
            } else {
                0f
            }
        },
        modifier = modifier.semantics { contentDescription = label },
    )
}
