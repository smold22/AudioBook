package com.yourapp.audiobook.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.yourapp.audiobook.data.SettingsStore

/**
 * Планшет: минимальная ширина экрана не меньше 600dp.
 * Признак не зависит от поворота, поэтому выбранная сетка на планшете
 * не сбрасывается при переходе из ландшафта в портрет и обратно.
 */
val isTablet: Boolean
    @Composable get() = LocalConfiguration.current.smallestScreenWidthDp >= 600

/**
 * Вид списка с учётом размера экрана. Сетки в 3 и более столбцов имеют смысл
 * только на широких экранах (планшет, ландшафт телефона, ТВ). На узком
 * портретном экране они показываются как обычная сетка в 2 столбца, но
 * сохранённый выбор не теряется: на планшете он снова применится.
 */
@Composable
fun effectiveViewMode(rawViewMode: String): String =
    resolveViewMode(rawViewMode, isTablet = isTablet, isWide = isLandscapeOrTv)

/** Число столбцов для выбранного вида: 1 для списка, далее — по виду сетки. */
@Composable
fun viewSpanCount(viewMode: String): Int =
    spanCountForViewMode(viewMode, isTv = isTvMode)

/** Нужно ли выводить книги сеткой, а не обычным списком. */
fun isGridView(viewMode: String): Boolean = viewMode != SettingsStore.VIEW_LIST

internal fun resolveViewMode(rawViewMode: String, isTablet: Boolean, isWide: Boolean): String {
    val canUseManyColumns = isTablet || isWide
    return when {
        rawViewMode != SettingsStore.VIEW_LIST &&
            rawViewMode != SettingsStore.VIEW_GRID &&
            !canUseManyColumns -> SettingsStore.VIEW_GRID
        else -> rawViewMode
    }
}

internal fun spanCountForViewMode(viewMode: String, isTv: Boolean): Int = when (viewMode) {
    SettingsStore.VIEW_LIST -> 1
    SettingsStore.VIEW_GRID -> 2
    SettingsStore.VIEW_GRID3 -> if (isTv) 5 else 3
    SettingsStore.VIEW_GRID4 -> 4
    SettingsStore.VIEW_GRID5 -> 5
    SettingsStore.VIEW_GRID6 -> 6
    else -> 2
}
