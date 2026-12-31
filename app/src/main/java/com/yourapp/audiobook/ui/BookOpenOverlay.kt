package com.yourapp.audiobook.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.sin

private const val OpenDurationMillis = 1250
private const val CoverEnd = 0.36f
private const val Page1Start = 0.30f
private const val Page1End = 0.64f
private const val Page2Start = 0.56f
private const val Page2End = 0.88f
private const val FadeStart = 0.80f
private const val FadeEnd = 1f

/**
 * Анимация открытия книги поверх экрана: обложка раскрывается вокруг корешка,
 * за ней перелистываются страницы, затем затемнение растворяется и открывается
 * сам экран книги.
 *
 * Все значения читаются внутри graphicsLayer/drawBehind, поэтому во время
 * анимации не происходит рекомпозиций — только плавное обновление слоёв.
 */
@Composable
internal fun BookOpenOverlay(
    coverUrl: String?,
    title: String,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(0f) }
    val finish by rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = OpenDurationMillis, easing = LinearEasing),
        )
        finish()
    }

    val progressValue = { progress.value }
    val background = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val fade = fadeProgress(progressValue())
                drawRect(background.copy(alpha = 1f - fade))
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.58f)
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    val p = progressValue()
                    val fade = fadeProgress(p)
                    val grow = smoothStep((p / 0.78f).coerceIn(0f, 1f))
                    val scale = 0.88f + 0.12f * grow + 0.04f * fade
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - fade
                }
                .shadow(22.dp, RoundedCornerShape(10.dp), clip = false),
        ) {
            PaperPage(shape = shape, title = title)
            FlippingLeaf(
                progressValue = progressValue,
                start = Page2Start,
                end = Page2End,
                density = density,
                shape = shape,
                coverUrl = null,
                title = title,
            )
            FlippingLeaf(
                progressValue = progressValue,
                start = Page1Start,
                end = Page1End,
                density = density,
                shape = shape,
                coverUrl = null,
                title = title,
            )
            FlippingLeaf(
                progressValue = progressValue,
                start = 0f,
                end = CoverEnd,
                density = density,
                shape = shape,
                coverUrl = coverUrl,
                title = title,
            )
        }
    }
}

private fun smoothStep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun leafTurn(p: Float, start: Float, end: Float): Float =
    smoothStep((p - start) / (end - start))

private fun fadeProgress(p: Float): Float =
    smoothStep((p - FadeStart) / (FadeEnd - FadeStart))

@Composable
private fun PaperPage(shape: Shape, title: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFFFBF0), Color(0xFFF0E5CE)),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 22.dp),
        ) {
            Text(
                text = title.ifBlank { "Книга" },
                color = Color(0xFF3A2F1F),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            repeat(8) { index ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (index % 3 == 2) 0.62f else 1f)
                        .height(2.dp)
                        .background(Color(0xFFD8CBB0)),
                )
                Spacer(Modifier.height(9.dp))
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(12.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0x33000000), Color.Transparent),
                    ),
                ),
        )
    }
}

@Composable
private fun FlippingLeaf(
    progressValue: () -> Float,
    start: Float,
    end: Float,
    density: androidx.compose.ui.unit.Density,
    shape: Shape,
    coverUrl: String?,
    title: String,
) {
    val isCover = coverUrl != null
    val imageLoader = rememberAppImageLoader()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val turn = leafTurn(progressValue(), start, end)
                rotationY = -108f * turn
                transformOrigin = TransformOrigin(0f, 0.5f)
                cameraDistance = 14f * density.density
                alpha = 1f - smoothStep(((turn - 0.88f) / 0.12f).coerceIn(0f, 1f))
            }
            .clip(shape)
            .background(if (isCover) Color(0xFF2A3550) else Color(0xFFFFFAEE))
            .border(
                width = 1.dp,
                color = if (isCover) Color.White.copy(alpha = 0.16f) else Color(0xFFE3D7BE),
                shape = shape,
            ),
    ) {
        if (isCover) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = title,
                    imageLoader = imageLoader,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF3B4A6B), Color(0xFF1F2A44)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title.ifBlank { "Книга" },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(14.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Black.copy(alpha = 0.4f), Color.Transparent),
                        ),
                    ),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 22.dp),
            ) {
                Spacer(Modifier.height(28.dp))
                repeat(9) { index ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (index % 3 == 2) 0.62f else 1f)
                            .height(2.dp)
                            .background(Color(0xFFD8CBB0)),
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val turn = leafTurn(progressValue(), start, end)
                    alpha = 0.22f * sin(turn * PI).toFloat().coerceIn(0f, 1f)
                }
                .background(Color.Black),
        )
    }
}
