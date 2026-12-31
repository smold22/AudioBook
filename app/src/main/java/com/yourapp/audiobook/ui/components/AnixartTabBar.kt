package com.yourapp.audiobook.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourapp.audiobook.ui.seasonal.SeasonalNavIcon
import com.yourapp.audiobook.ui.tvFocus

/**
 * Точные параметры motion из Anixart 11 (BottomBarMotion / TabSwitchMotion /
 * FloatingTabBar / ScreenTransitions):
 *  - master-тайминг вкладок 400 мс с двухсегментной кривой fast-out/extra-slow-in;
 *  - индикатор: левый край 300 мс, правый край 400 мс (разные окна каналов);
 *  - иконка/подпись и цвет: 50 мс задержка + 250 мс;
 *  - появление панели: 280 мс, path (0.05, 0.7, 0.1, 1);
 *  - смена вкладок экрана: 650 мс, равномерная линейная кривая (видимый сдвиг);
 *  - открытие экрана: 120 мс сдвиг на 7% + fade 85 мс с задержкой 35 мс.
 */
object AnixartMotion {
    /** TabSwitchMotion(false): M0,0 C.05,0 .133333,.06 .166666,.4 C.208333,.82 .25,1 1,1. */
    val TabEasing: Easing = Easing(::anixartEmphasisPath)

    /** TabSwitchMotion(true): PathInterpolator(0, 0, 0.2, 1). */
    val TabFastEasing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

    /** BottomBarMotion.IlIl1II1I: PathInterpolator(0.3, 0, 0.8, 0.15). */
    val TabReverseEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Появление нижней панели: PathInterpolator(0.05, 0.7, 0.1, 1). */
    val BarEnterEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /**
     * Сдвиг между вкладками. Оригинальный decelerate_cubic(1.5) проходит
     * половину пути за ~36 мс из 180, поэтому движение почти не видно.
     * Равномерная кривая на 650 мс делает сдвиг непрерывным и отчётливо
     * видимым на всём пути, без рывка в начале и резкой остановки в конце.
     */
    val ScreenEasing = LinearEasing

    /** APK res/interpolator/fast_out_slow_in.xml: (0.4, 0, 0.2, 1). */
    val FastOutSlowIn = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    /** Окна каналов индикатора FloatingTabBar.III1lllll1(RectF). */
    val INDICATOR_START_DURATION_MS = 300
    val INDICATOR_END_DURATION_MS = 400

    const val TAB_DURATION_MS = 400
    const val TAB_CONTENT_DURATION_MS = 250
    const val TAB_CONTENT_DELAY_MS = 50
    const val SCREEN_DURATION_MS = 650
    const val SCREEN_OPEN_DURATION_MS = 120
    const val SCREEN_OPEN_FADE_IN_MS = 85
    const val SCREEN_OPEN_FADE_DELAY_MS = 35
    const val SCREEN_OPEN_FADE_OUT_MS = 35
    const val BAR_ENTER_DURATION_MS = 280
}

/** Значение кубической кривой Безье в точке t для четырёх контрольных точек. */
private fun bezier(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
    val u = 1f - t
    return u * u * u * a + 3f * u * u * t * b + 3f * u * t * t * c + t * t * t * d
}

/** Решает bezier(x0..x3, t) == value бинарным поиском (x монотонно растёт). */
private fun bezierTime(x0: Float, x1: Float, x2: Float, x3: Float, value: Float): Float {
    var lo = 0f
    var hi = 1f
    repeat(14) {
        val mid = (lo + hi) * 0.5f
        if (bezier(x0, x1, x2, x3, mid) < value) lo = mid else hi = mid
    }
    return (lo + hi) * 0.5f
}

/** Двухсегментная кривая BottomBarMotion.IlllIllIlI из Anixart. */
private fun anixartEmphasisPath(x: Float): Float = when {
    x <= 0f -> 0f
    x >= 1f -> 1f
    x <= 0.166666f -> bezier(
        0f, 0f, 0.06f, 0.4f,
        bezierTime(0f, 0.05f, 0.133333f, 0.166666f, x),
    )
    else -> bezier(
        0.4f, 0.82f, 1f, 1f,
        bezierTime(0.166666f, 0.208333f, 0.25f, 1f, x),
    )
}

private fun lerpDp(start: Dp, end: Dp, fraction: Float): Dp = start + (end - start) * fraction

/** Одна вкладка нижней панели. */
data class AnixartTab(
    val route: String,
    val icon: ImageVector,
    val label: String,
)

/**
 * Цвета панели задаются снаружи (из AppNavHost), чтобы вкладки использовали
 * обычные цвета приложения — акцент для индикатора и те же цвета иконок/текста,
 * что были до перехода на геометрию Anixart.
 */
data class AnixartTabColors(
    val surface: Color,
    val indicator: Color,
    val activeText: Color,
    val inactiveText: Color,
    val ambientShadow: Color = Color(0x0D000000),
    val keyShadow: Color = Color(0x38000000),
)

/** Стили вкладки из FloatingTabButton.Style. */
private enum class AnixartTabStyle { IconLabel, Label, Icon }

/** Режимы панели из FloatingTabBar.DisplayMode. */
private enum class AnixartDisplayMode { Expanded, Compact, IconOnly }

private val IconSize = 24.dp
private val TabHeight = 48.dp
private val PillHeight = 56.dp
private val PillPadding = 4.dp
private val TabMargin = 4.dp
private val IndicatorInset = 4.dp
// Вертикальные поля вокруг пилюли уменьшены с 16.dp: вместе с системным
// inset-ом они давали слишком высокий отступ панели от нижнего края экрана.
private val BarVerticalMargin = 8.dp
private val BarHorizontalMargin = 8.dp

// floating_tab_bar_shadow_key_radius из Anixart = 6.dp. Modifier.shadow задаёт
// радиус через elevation, поэтому используем key radius; ambient 3.dp и
// key offset 4.dp в Compose задать отдельно нельзя.
private val PillKeyRadius = 6.dp

/** Ширина содержимого вкладки: FloatingTabButton.IlIl1II1I(Style). */
private fun contentWidth(style: AnixartTabStyle, textWidth: Dp): Dp = when (style) {
    // 8.dp + icon + 4.dp + text + 12.dp
    AnixartTabStyle.IconLabel -> 8.dp + IconSize + 4.dp + textWidth + 12.dp
    // 16.dp + text
    AnixartTabStyle.Label -> 16.dp + textWidth
    // icon_center_padding * 2 + icon
    AnixartTabStyle.Icon -> 12.dp * 2 + IconSize
}

/**
 * Полная ширина вкладки: max(contentWidth, 48.dp) + 2 * margin.
 * У стиля ICON внешний margin равен floating_tab_margin_collapsed (0.dp),
 * у остальных — floating_tab_margin (4.dp).
 */
private fun tabWidth(style: AnixartTabStyle, textWidth: Dp): Dp {
    val content = maxOf(contentWidth(style, textWidth), TabHeight)
    val margin = if (style == AnixartTabStyle.Icon) 0.dp else TabMargin
    return content + margin * 2
}

/** Стиль вкладки в конкретном режиме панели. */
private fun styleFor(mode: AnixartDisplayMode, selected: Boolean): AnixartTabStyle {
    if (selected) {
        return if (mode == AnixartDisplayMode.IconOnly) {
            AnixartTabStyle.Icon
        } else {
            AnixartTabStyle.IconLabel
        }
    }
    return when (mode) {
        AnixartDisplayMode.Expanded -> AnixartTabStyle.Label
        AnixartDisplayMode.Compact -> AnixartTabStyle.Icon
        AnixartDisplayMode.IconOnly -> AnixartTabStyle.Icon
    }
}

/**
 * Нижняя панель вкладок — точная геометрия FloatingTabBar из Anixart:
 *  - корень во всю ширину без подложки; высота 56.dp + 2 * 8.dp внешних отступов;
 *  - видимая пилюля — по центру, шириной по содержимому (не во весь экран);
 *  - пилюля: 4.dp внутренний padding + 48.dp вкладки + 4.dp = 56.dp высота;
 *  - вкладки стоят вплотную, без промежутков;
 *  - неактивная вкладка: max(48.dp) + внешний margin (4.dp, у ICON — 0.dp);
 *  - активная: 8.dp + иконка 24.dp + 4.dp + текст + 12.dp (+ margin 4.dp);
 *  - индикатор: вставка 4.dp со всех сторон вкладки, height 40.dp, radius = 50%;
 *  - тень: ambient 3.dp/key offset 4.dp, key radius 6.dp (цвета из Anixart).
 */
@Composable
fun AnixartBottomTabBar(
    tabs: List<AnixartTab>,
    selectedRoute: String?,
    hideLabels: Boolean,
    colors: AnixartTabColors,
    bottomInset: Dp,
    onTabSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return

    // Анимация появления панели: scaleY 0.9 -> 1 и alpha 0 -> 1 (как BottomBarMotion).
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterSpec = tween<Float>(
        durationMillis = AnixartMotion.BAR_ENTER_DURATION_MS,
        easing = AnixartMotion.BarEnterEasing,
    )
    val enterAlpha by animateFloatAsState(if (entered) 1f else 0f, enterSpec, label = "anixartBarAlpha")
    val enterScale by animateFloatAsState(if (entered) 1f else 0.9f, enterSpec, label = "anixartBarScale")

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            // Подложки нет: вокруг пилюли просвечивает содержимое экрана.
            .padding(top = BarVerticalMargin, bottom = BarVerticalMargin + bottomInset),
        contentAlignment = Alignment.Center,
    ) {
        // Ширина текста меряется тем же стилем, которым он рисуется:
        // от неё зависят ширины вкладок и выбор режима панели (как в onMeasure).
        val labelStyle = remember { TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val textWidths = remember(tabs, labelStyle, density) {
            tabs.map { tab ->
                with(density) {
                    textMeasurer
                        .measure(AnnotatedString(tab.label), style = labelStyle, maxLines = 1)
                        .size.width
                        .toDp()
                }
            }
        }
        val selectedIndex = remember(tabs, selectedRoute) {
            tabs.indexOfFirst { it.route == selectedRoute }.coerceAtLeast(0)
        }

        // TabSwitchMotion.IIIlI1ll11(direction): прямое движение идёт по
        // двухсегментной кривой, обратное — по быстрой (0, 0, 0.2, 1).
        // Кривая запоминается по selectedIndex и не меняется на середине
        // анимации, иначе смена spec вызвала бы рывок.
        var previousIndex by remember { mutableStateOf(selectedIndex) }
        val switchDirection = (selectedIndex - previousIndex).coerceIn(-1, 1)
        val switchEasing = remember(selectedIndex) {
            if (switchDirection < 0) AnixartMotion.TabFastEasing else AnixartMotion.TabEasing
        }
        LaunchedEffect(selectedIndex) { previousIndex = selectedIndex }

        // Сколько места доступно содержимому пилюли: ширина минус боковые
        // 12.dp и внутренние 4.dp пилюли (FloatingTabBar.onMeasure).
        val available = maxWidth - BarHorizontalMargin * 2 - PillPadding * 2
        val mode = remember(hideLabels, textWidths, available, selectedIndex) {
            when {
                hideLabels -> AnixartDisplayMode.IconOnly
                AnixartDisplayMode.Expanded.totalWidth(textWidths, selectedIndex) <= available ->
                    AnixartDisplayMode.Expanded
                AnixartDisplayMode.Compact.totalWidth(textWidths, selectedIndex) <= available ->
                    AnixartDisplayMode.Compact
                else -> AnixartDisplayMode.IconOnly
            }
        }

        val styles = tabs.indices.map { index ->
            styleFor(mode, index == selectedIndex)
        }
        // Если вкладки всё равно не влезают, FloatingTabBar proportionally
        // сжимает их (I111l111 = доступная ширина / суммарная).
        val totalWidth = mode.totalWidth(textWidths, selectedIndex)
        val widthScale = if (totalWidth.value > 0f && totalWidth > available) {
            (available.value / totalWidth.value).coerceAtMost(1f)
        } else {
            1f
        }
        val targetWidths = tabs.indices.map { index ->
            tabWidth(styles[index], textWidths[index]) * widthScale
        }

        val tabSpec = tween<Dp>(
            durationMillis = AnixartMotion.TAB_DURATION_MS,
            easing = switchEasing,
        )

        // FloatingTabBar.III1lllll1(RectF): левый и правый края индикатора
        // анимируются отдельными каналами с окнами 300 и 400 мс — из-за этого
        // капсула слегка вытягивается и плавно седает, а не едет целиком.
        val targetIndicatorStart = targetWidths
            .take(selectedIndex)
            .fold(0.dp) { acc, width -> acc + width } + IndicatorInset
        val targetIndicatorEnd = targetIndicatorStart +
            (targetWidths[selectedIndex] - IndicatorInset * 2).coerceAtLeast(0.dp)
        val indicatorStart by animateDpAsState(
            targetIndicatorStart,
            tween(AnixartMotion.INDICATOR_START_DURATION_MS, easing = switchEasing),
            label = "anixartIndicatorStart",
        )
        val indicatorEnd by animateDpAsState(
            targetIndicatorEnd,
            tween(AnixartMotion.INDICATOR_END_DURATION_MS, easing = switchEasing),
            label = "anixartIndicatorEnd",
        )

        // Пилюля сжимается/растягивается по содержимому, поэтому анимируем
        // ширину каждой вкладки — вместе с ними меняется и ширина пилюли.
        val animatedWidths = tabs.indices.map { index ->
            key(tabs[index].route) {
                animateDpAsState(
                    targetWidths[index],
                    tabSpec,
                    label = "anixartTabWidth$index",
                )
            }
        }

        // Канал проявления иконки/подписи: 50 мс задержка + 250 мс, как в
        // FloatingTabButton.I1IlIlIll. Отделен от master-тайминга ширин.
        val contentReveals = tabs.indices.map { index ->
            key(tabs[index].route) {
                animateFloatAsState(
                    targetValue = if (index == selectedIndex) 1f else 0f,
                    animationSpec = tween(
                        durationMillis = AnixartMotion.TAB_CONTENT_DURATION_MS,
                        delayMillis = AnixartMotion.TAB_CONTENT_DELAY_MS,
                        easing = switchEasing,
                    ),
                    label = "anixartContentReveal$index",
                )
            }
        }

        // BottomNavigationAnimator: scaleX/Y 0.9 -> 1, alpha 0 -> 1,
        // pivot — низ пилюли по её горизонтальному центру.
        Box(
            modifier = Modifier
                .height(PillHeight)
                .graphicsLayer(
                    alpha = enterAlpha,
                    scaleX = enterScale,
                    scaleY = enterScale,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                )
                .shadow(
                    elevation = PillKeyRadius,
                    shape = CircleShape,
                    ambientColor = colors.ambientShadow,
                    spotColor = colors.keyShadow,
                )
                .background(colors.surface, CircleShape)
                .padding(PillPadding),
        ) {
            // Индикатор рисуется под содержимым вкладок и вставлен на 4.dp
            // внутрь активной вкладки со всех сторон.
            Box(
                Modifier
                    .offset(x = indicatorStart, y = IndicatorInset)
                    .width((indicatorEnd - indicatorStart).coerceAtLeast(0.dp))
                    .height(TabHeight - IndicatorInset * 2)
                    .clip(CircleShape)
                    .background(colors.indicator),
            )

            Row(
                modifier = Modifier.height(TabHeight),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    key(tab.route) {
                        val selected = index == selectedIndex
                        val reveal = contentReveals[index].value
                        // Цвет текста и иконки переливается, а не меняется рывком.
                        val textColor by animateColorAsState(
                            targetValue = if (selected) colors.activeText else colors.inactiveText,
                            animationSpec = tween(
                                durationMillis = AnixartMotion.TAB_CONTENT_DURATION_MS,
                                delayMillis = AnixartMotion.TAB_CONTENT_DELAY_MS,
                                easing = switchEasing,
                            ),
                            label = "anixartTextColor$index",
                        )

                        Box(
                            modifier = Modifier
                                .width(animatedWidths[index].value)
                                .height(TabHeight)
                                .clip(CircleShape)
                                .clickable { onTabSelected(tab.route) }
                                .tvFocus(),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (mode) {
                                AnixartDisplayMode.IconOnly -> SeasonalNavIcon(
                                    icon = tab.icon,
                                    label = tab.label,
                                    route = tab.route,
                                    tint = textColor,
                                    modifier = Modifier.size(IconSize),
                                )

                                // Неактивная вкладка — только подпись (16.dp + текст),
                                // активная — иконка с подписью и отступом 12.dp.
                                AnixartDisplayMode.Expanded -> Row(
                                    modifier = Modifier.padding(
                                        start = 8.dp,
                                        end = lerpDp(8.dp, 12.dp, reveal),
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .width(lerpDp(0.dp, IconSize + 4.dp, reveal))
                                            .clip(RectangleShape)
                                            .graphicsLayer { alpha = reveal },
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        SeasonalNavIcon(
                                            icon = tab.icon,
                                            label = tab.label,
                                            route = tab.route,
                                            tint = textColor,
                                            modifier = Modifier.size(IconSize),
                                        )
                                    }
                                    TabLabel(tab.label, textColor)
                                }

                                // Неактивная вкладка — только иконка (48.dp),
                                // активная — иконка с проявляющейся подписью.
                                AnixartDisplayMode.Compact -> Row(
                                    modifier = Modifier.padding(
                                        start = lerpDp(12.dp, 8.dp, reveal),
                                        end = 12.dp,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SeasonalNavIcon(
                                        icon = tab.icon,
                                        label = tab.label,
                                        route = tab.route,
                                        tint = textColor,
                                        modifier = Modifier.size(IconSize),
                                    )
                                    Box(
                                        Modifier
                                            .width(
                                                lerpDp(
                                                    0.dp,
                                                    4.dp + textWidths[index],
                                                    reveal,
                                                )
                                            )
                                            .clip(RectangleShape)
                                            .graphicsLayer { alpha = reveal },
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Spacer(Modifier.width(4.dp))
                                        TabLabel(tab.label, textColor)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabLabel(label: String, color: Color) {
    Text(
        text = label,
        color = color,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
}

/** Суммарная ширина всех вкладок в заданном режиме. */
private fun AnixartDisplayMode.totalWidth(textWidths: List<Dp>, selectedIndex: Int): Dp =
    textWidths.indices.fold(0.dp) { acc, index ->
        acc + tabWidth(styleFor(this, selected = index == selectedIndex), textWidths[index])
    }
