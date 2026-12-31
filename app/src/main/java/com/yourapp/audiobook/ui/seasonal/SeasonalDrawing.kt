package com.yourapp.audiobook.ui.seasonal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private val PumpkinColor = Color(0xFFFF7A1A)
private val PumpkinDark = Color(0xFFD95F00)
private val StemColor = Color(0xFF3E7D32)
private val FaceColor = Color(0xFF2A1400)
private val WebColor = Color(0xF2EEF0FA)
private val WebShadow = Color(0x80000000)
private val SpiderColor = Color(0xFF1E1E24)
private val SpiderEyes = Color(0xFFFF3B3B)
private val SnowColor = Color(0xF2FFFFFF)

internal class CornerWebGeometry(
    val corner: Offset,
    val rays: List<Offset>,
    val rings: List<Path>,
    val strokeWidth: Float,
)

internal fun buildCornerWeb(corner: Offset, direction: Float, radius: Float, strokeWidth: Float): CornerWebGeometry {
    val rays = listOf(0f, 0.33f, 0.66f, 1f).map { r ->
        Offset(corner.x + direction * radius * (1f - r), corner.y + radius * r)
    }
    val rings = listOf(0.3f, 0.55f, 0.8f, 1f).map { ring ->
        Path().apply {
            moveTo(corner.x + direction * radius * ring, corner.y)
            quadraticTo(
                corner.x + direction * radius * ring * 0.35f,
                corner.y + radius * ring * 0.35f,
                corner.x,
                corner.y + radius * ring,
            )
        }
    }
    return CornerWebGeometry(corner, rays, rings, strokeWidth)
}

internal fun DrawScope.drawCornerWeb(geometry: CornerWebGeometry) {
    drawCornerWebPass(geometry, WebShadow, geometry.strokeWidth * 2.2f)
    drawCornerWebPass(geometry, WebColor, geometry.strokeWidth)
}

private fun DrawScope.drawCornerWebPass(geometry: CornerWebGeometry, color: Color, strokeWidth: Float) {
    val stroke = Stroke(width = strokeWidth)
    geometry.rays.forEach { end -> drawLine(color, geometry.corner, end, strokeWidth = strokeWidth) }
    geometry.rings.forEach { path -> drawPath(path, color, style = stroke) }
}

/** Паутина из угла [corner]: [direction] 1 — вправо от угла, -1 — влево. */
internal fun DrawScope.drawCornerWeb(corner: Offset, direction: Float, radius: Float) {
    drawCornerWeb(buildCornerWeb(corner, direction, radius, 1.3.dp.toPx()))
}

/** Тыква: [base] — середина низа, [size] — высота, [alpha] — прозрачность всей тыквы. */
internal fun DrawScope.drawPumpkin(base: Offset, size: Float, alpha: Float = 1f) {
    val width = size * 1.25f
    val top = base.y - size
    val left = base.x - width / 2f
    drawOval(PumpkinDark.copy(alpha = alpha), Offset(left, top), Size(width, size))
    drawOval(PumpkinColor.copy(alpha = alpha), Offset(left + width * 0.2f, top), Size(width * 0.6f, size))
    drawRect(StemColor.copy(alpha = alpha), Offset(base.x - size * 0.06f, top - size * 0.22f), Size(size * 0.12f, size * 0.26f))
    val eye = size * 0.14f
    drawCircle(FaceColor.copy(alpha = alpha), eye, Offset(base.x - width * 0.18f, top + size * 0.4f))
    drawCircle(FaceColor.copy(alpha = alpha), eye, Offset(base.x + width * 0.18f, top + size * 0.4f))
    val smile = Path().apply {
        moveTo(base.x - width * 0.2f, top + size * 0.65f)
        quadraticTo(base.x, top + size * 0.85f, base.x + width * 0.2f, top + size * 0.65f)
    }
    drawPath(smile, FaceColor.copy(alpha = alpha), style = Stroke(width = size * 0.08f))
}

internal fun buildSnowCapPath(
    totalWidth: Float,
    capHeight: Float,
    inset: Float = 0f,
    topOffset: Float = 0f,
): Path {
    val width = totalWidth - inset * 2f
    if (width <= 0f) return Path()
    val step = (capHeight * 0.75f).coerceAtLeast(1f)
    val samples = (width / step).toInt().coerceAtLeast(2)
    val waveLength = capHeight * 5f
    return Path().apply {
        moveTo(inset, topOffset)
        for (i in 0..samples) {
            val t = i / samples.toFloat()
            val x = inset + width * t
            val envelope = sin(PI * t).toFloat().coerceAtLeast(0f).pow(0.7f)
            val wobble = 0.7f + 0.2f * sin(x / waveLength * 2f * PI.toFloat()) +
                0.1f * sin(x / (waveLength * 0.37f) * 2f * PI.toFloat() + 1.3f)
            lineTo(x, topOffset + capHeight * 1.5f * envelope * wobble)
        }
        lineTo(inset + width, topOffset)
        close()
    }
}

internal fun DrawScope.drawSnowCap(path: Path) {
    drawPath(path, SnowColor)
}

/** Снежный сугроб вдоль верхней кромки: к краям плавно сходит на нет, нижняя линия волнистая. */
internal fun DrawScope.drawSnowCap(capHeight: Float, inset: Float = 0f, topOffset: Float = 0f) {
    drawSnowCap(buildSnowCapPath(size.width, capHeight, inset, topOffset))
}

/** Паук с телом радиуса [radius] в [center]. */
internal fun DrawScope.drawSpider(center: Offset, radius: Float) {
    val leg = (0.9.dp.toPx()).coerceAtMost(radius * 0.35f)
    for (side in listOf(-1f, 1f)) {
        for (i in 0 until 3) {
            val y = center.y + (i - 1) * radius * 0.5f
            drawLine(
                SpiderColor,
                center,
                Offset(center.x + side * radius * 1.7f, y + radius * (0.4f - i * 0.45f)),
                strokeWidth = leg,
            )
        }
    }
    drawCircle(SpiderColor, radius, center)
    drawCircle(SpiderEyes, radius * 0.16f, Offset(center.x - radius * 0.3f, center.y + radius * 0.35f))
    drawCircle(SpiderEyes, radius * 0.16f, Offset(center.x + radius * 0.3f, center.y + radius * 0.35f))
}
