package com.yourapp.audiobook.source.api

/**
 * Признаки того, что карточка — ознакомительный фрагмент.
 *
 * `true` в [trackPreview] означает демо, `false` — полную главу, `null` — тип неизвестен.
 * Пустые списки и ошибки намеренно не считаются признаком фрагмента.
 */
data class PreviewEvidence(
    val sourceMarkedPreview: Boolean = false,
    val title: String? = null,
    val description: String? = null,
    val trackPreview: List<Boolean?> = emptyList(),
) {
    val markedPreview: Boolean
        get() = sourceMarkedPreview || containsPreviewMark(title) || containsPreviewMark(description)

    val onlyDemoTracks: Boolean
        get() = trackPreview.isNotEmpty() && trackPreview.all { it == true }

    val hasFullTrack: Boolean
        get() = trackPreview.any { it == false }

    companion object {
        fun fromText(text: String?): PreviewEvidence = PreviewEvidence(title = text)

        fun containsPreviewMark(text: String?): Boolean {
            if (text.isNullOrBlank()) return false
            val lower = text.lowercase()
            return listOf(
                "ознакомительный фрагмент",
                "демо-версия",
                "демо версия",
                "только фрагмент",
                "фрагмент книги",
                "preview",
            ).any { lower.contains(it) }
        }
    }
}

/** Явный признак фрагмента в карточке, даже если адаптер не заполнил [Book.previewEvidence]. */
fun Book.isPreviewCard(): Boolean =
    previewEvidence?.markedPreview == true || PreviewEvidence.containsPreviewMark(title)
