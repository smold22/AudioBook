package com.yourapp.audiobook.ui

/**
 * Нормализует выбор источников поиска: полный набор хранится как null
 * (это состояние «Все источники»), иначе — явно выбранные идентификаторы.
 */
internal fun normalizeSourceSelection(
    selected: Set<String>,
    all: Set<String>,
): Set<String>? = if (selected.containsAll(all)) null else selected
