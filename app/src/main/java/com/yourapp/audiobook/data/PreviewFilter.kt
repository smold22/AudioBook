package com.yourapp.audiobook.data

import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.PreviewEvidence
import com.yourapp.audiobook.source.api.isPreviewCard

/**
 * Фильтр ознакомительных фрагментов.
 *
 * Карточка скрывается только при явном признаке демо или когда источник
 * подтвердил, что все доступные аудиофайлы — демозаписи. Ошибки, капча,
 * пустые списки глав и короткие рассказы остаются в выдаче.
 */
fun filterPreviews(
    books: List<Book>,
    hidePreviews: Boolean,
    evidenceFor: (Book) -> PreviewEvidence? = { it.previewEvidence },
): List<Book> {
    if (!hidePreviews) return books
    return books.filterNot { book ->
        val evidence = evidenceFor(book) ?: book.previewEvidence
        val marked = book.isPreviewCard() || evidence?.markedPreview == true
        val onlyDemo = evidence?.onlyDemoTracks == true && !evidence.hasFullTrack
        marked || onlyDemo
    }
}

/** Фильтрует демозаписи внутри книги, сохраняя главы с неизвестным статусом. */
fun filterPreviewTracks(
    tracks: List<AudioTrack>,
    hidePreviews: Boolean,
): List<AudioTrack> =
    if (hidePreviews) tracks.filterNot { it.isPreview == true } else tracks
