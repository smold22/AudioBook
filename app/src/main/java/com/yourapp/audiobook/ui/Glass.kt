package com.yourapp.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Мини-плеер показан поверх контента: в этом случае нижняя панель состоит
 * из вкладок (72.dp) и самого плеера (64.dp + системный inset), поэтому
 * отступ контента должен быть больше обычного.
 */
val LocalMiniPlayerVisible = compositionLocalOf { false }

/**
 * Нижний отступ скроллируемого контента, чтобы он не прятался
 * под нижней панелью (мини-плеер + вкладки).
 */
val GlassBottomClearance: Dp
    @Composable get() = if (LocalMiniPlayerVisible.current) 192.dp else 128.dp

/** Высота верхней шапки экранов. */
val GlassHeaderHeight: Dp = 60.dp

/**
 * Верхняя шапка экрана: плоская непрозрачная подложка цвета surface,
 * без размытия и полупрозрачности. Контент прокручивается под ней.
 */
@Composable
fun GlassHeader(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp),
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(GlassHeaderHeight)
            .background(MaterialTheme.colorScheme.surface, shape)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
