package com.yourapp.audiobook.data

import com.yourapp.audiobook.AudioBookApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Проверяет подписки (серии, авторы/чтецы, книги) на наличие обновлений.
 * Работает по запросу (из экрана библиотеки), без фонового сервиса.
 */
class LibraryUpdatesChecker(private val app: AudioBookApplication) {

    suspend fun checkAll(): Int = withContext(Dispatchers.IO) {
        val state = app.libraryUpdatesStore.snapshot()
        val ownedKeys = collectOwnedKeys()
        val events = mutableListOf<LibraryUpdateEvent>()
        events += checkSeries(state.series, ownedKeys)
        events += checkAuthors(state.authors, ownedKeys)
        events += checkBooks(state.books)
        if (events.isNotEmpty()) {
            app.libraryUpdatesStore.addEvents(events)
        }
        events.size
    }

    private suspend fun collectOwnedKeys(): Set<String> = buildSet {
        runCatching { app.historyStore.snapshot() }.getOrDefault(emptyList()).forEach { add(bookKey(it.book)) }
        runCatching { app.libraryStore.snapshot() }.getOrDefault(emptyList()).forEach { add(bookKey(it.book)) }
        runCatching { app.libraryStore.snapshotCollections() }.getOrDefault(emptyList()).forEach { collection ->
            collection.books.forEach { add(bookKey(it)) }
        }
    }

    private suspend fun checkSeries(
        subs: List<SeriesSubscription>,
        ownedKeys: Set<String>,
    ): List<LibraryUpdateEvent> {
        val events = mutableListOf<LibraryUpdateEvent>()
        for (sub in subs) {
            val source = app.sourceRegistry.get(sub.sourceId) ?: continue
            val fetched = runCatching { fetchSeriesBooks(source, sub.seriesUrl) }.getOrNull() ?: continue
            val keys = fetched.map { bookKey(it) }.toSet()
            if (sub.knownBookKeys.isEmpty()) {
                // Первый запуск: запоминаем текущее состояние без спама событиями.
                app.libraryUpdatesStore.setSeriesSnapshot(sub.sourceId, sub.seriesUrl, sub.title, keys)
                continue
            }
            val newBooks = fetched.filter { book ->
                val key = bookKey(book)
                key !in sub.knownBookKeys && key !in ownedKeys
            }
            val now = System.currentTimeMillis()
            newBooks.forEach { book ->
                app.bookCache.put(book)
                events += LibraryUpdateEvent(
                    id = "series:${sub.sourceId}:${sub.seriesUrl}:${bookKey(book)}",
                    type = UpdateTargetType.SERIES,
                    targetTitle = sub.title,
                    book = book,
                    detail = "Новая книга в серии",
                    detectedAtMs = now,
                )
            }
            app.libraryUpdatesStore.setSeriesSnapshot(sub.sourceId, sub.seriesUrl, sub.title, keys)
        }
        return events
    }

    private suspend fun fetchSeriesBooks(source: com.yourapp.audiobook.source.api.AudiobookSource, seriesUrl: String): List<com.yourapp.audiobook.source.api.Book> {
        val result = mutableListOf<com.yourapp.audiobook.source.api.Book>()
        var page = 1
        while (page <= MAX_SERIES_PAGES) {
            val chunk = source.seriesBooks(seriesUrl, page)
            if (chunk.isEmpty()) break
            result += chunk
            if (chunk.size < 5) break
            page++
        }
        return result.distinctBy { bookKey(it) }
    }

    private suspend fun checkAuthors(
        subs: List<AuthorSubscription>,
        ownedKeys: Set<String>,
    ): List<LibraryUpdateEvent> {
        val events = mutableListOf<LibraryUpdateEvent>()
        for (sub in subs) {
            val found = runCatching { app.searchAll(sub.name, 1) }.getOrDefault(emptyList())
            val matched = found.filter { book ->
                val value = if (sub.mode == "reader") book.reader else book.author
                value?.equals(sub.name, ignoreCase = true) == true ||
                    value?.contains(sub.name, ignoreCase = true) == true
            }.distinctBy { bookKey(it) }
            val keys = matched.map { bookKey(it) }.toSet()
            if (sub.knownBookKeys.isEmpty()) {
                app.libraryUpdatesStore.setAuthorSnapshot(sub.name, sub.mode, keys)
                continue
            }
            val newBooks = matched.filter { book ->
                val key = bookKey(book)
                key !in sub.knownBookKeys && key !in ownedKeys
            }
            val now = System.currentTimeMillis()
            val label = if (sub.mode == "reader") "Новая книга у чтеца" else "Новая книга у автора"
            newBooks.forEach { book ->
                app.bookCache.put(book)
                events += LibraryUpdateEvent(
                    id = "author:${sub.mode}:${sub.name.lowercase()}:${bookKey(book)}",
                    type = if (sub.mode == "reader") UpdateTargetType.READER else UpdateTargetType.AUTHOR,
                    targetTitle = sub.name,
                    book = book,
                    detail = label,
                    detectedAtMs = now,
                )
            }
            app.libraryUpdatesStore.setAuthorSnapshot(sub.name, sub.mode, sub.knownBookKeys + keys)
        }
        return events
    }

    private suspend fun checkBooks(subs: List<BookSubscription>): List<LibraryUpdateEvent> {
        val events = mutableListOf<LibraryUpdateEvent>()
        for (sub in subs) {
            val source = app.sourceRegistry.get(sub.sourceId) ?: continue
            val details = runCatching { source.getBookDetails(sub.url) }.getOrNull() ?: continue
            val count = details.tracks.size
            if (sub.knownTrackCount <= 0) {
                app.libraryUpdatesStore.setBookSnapshot(sub.bookKey, sub.sourceId, sub.url, details.book.title.ifBlank { sub.title }, count)
                continue
            }
            if (count > sub.knownTrackCount) {
                val now = System.currentTimeMillis()
                app.bookCache.put(details.book)
                events += LibraryUpdateEvent(
                    id = "book:${sub.bookKey}:tracks:$count:$now",
                    type = UpdateTargetType.BOOK,
                    targetTitle = details.book.title.ifBlank { sub.title },
                    book = details.book,
                    detail = "Новые главы: ${sub.knownTrackCount} → $count",
                    detectedAtMs = now,
                )
            }
            app.libraryUpdatesStore.setBookSnapshot(sub.bookKey, sub.sourceId, sub.url, details.book.title.ifBlank { sub.title }, count)
        }
        return events
    }

    private fun bookKey(book: com.yourapp.audiobook.source.api.Book): String = "${book.sourceId}:${book.id}"

    companion object {
        private const val MAX_SERIES_PAGES = 3
    }
}
