package com.yourapp.audiobook.data.sync

import com.yourapp.audiobook.data.Bookmark
import com.yourapp.audiobook.data.HistoryEntry
import com.yourapp.audiobook.data.LibraryEntry
import com.yourapp.audiobook.data.LibraryUpdatesState
import com.yourapp.audiobook.data.UserLibraryCollection
import com.yourapp.audiobook.source.api.Book

/**
 * Полный слепок пользовательских данных в Cloud Firestore.
 * [updatedAtMs] — время последнего локального изменения (монотонно растёт),
 * используется для выбора актуальной версии при merge (last-write-wins).
 */
data class SyncData(
    val version: Int = 5,
    val updatedAtMs: Long = 0L,
    val favorites: List<Book> = emptyList(),
    val watchlist: List<Book> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val progress: Map<String, String> = emptyMap(),
    val bookmarks: Map<String, List<Bookmark>> = emptyMap(),
    val settings: Map<String, String> = emptyMap(),
    val library: List<LibraryEntry> = emptyList(),
    val libraryUpdates: LibraryUpdatesState = LibraryUpdatesState(),
    val libraryCollections: List<UserLibraryCollection> = emptyList(),
) {

    /**
     * Объединяет наборы, сохраняя данные с обоих сторон.
     * Используется, когда оба снимка содержат данные для выбранного стороной
     * источника, чтобы не потерять локально добавленное на другом устройстве.
     * Простые поля объединяются по тем же данным версии (newest-wins),
     * чтобы порядок элементов не мигрировал в устаревший.
     */
    fun unionWith(other: SyncData): SyncData {
        val remote = this
        val local = other
        val remoteFavoriteKeys = remote.favorites.map { it.bookKey }.toSet()
        val mergedFavorites = remote.favorites +
            local.favorites.filterNot { it.bookKey in remoteFavoriteKeys }
        val remoteWatchlistKeys = remote.watchlist.map { it.bookKey }.toSet()
        val mergedWatchlist = remote.watchlist +
            local.watchlist.filterNot { it.bookKey in remoteWatchlistKeys }
        val mergedHistory = (remote.history + local.history)
            .distinctBy { it.book.bookKey }
            .sortedByDescending { it.playedAtMs }
        val mergedProgress = mergeProgress(remote.progress, local.progress)
        val mergedBookmarks = (remote.bookmarks.keys + local.bookmarks.keys).associateWith { key ->
            val remoteList = remote.bookmarks[key].orEmpty()
            val remoteIds = remoteList.map { it.id }.toSet()
            remoteList + local.bookmarks[key].orEmpty().filterNot { it.id in remoteIds }
        }
        val mergedSettings = if (remote.updatedAtMs > local.updatedAtMs) {
            remote.settings + local.settings.filterKeys { it !in remote.settings }
        } else {
            local.settings + remote.settings.filterKeys { it !in local.settings }
        }
        val mergedLibrary = mergeLibrary(remote.library, local.library)
        val mergedUpdates = mergeUpdates(remote.libraryUpdates, local.libraryUpdates)
        val mergedCollections = mergeCollections(remote.libraryCollections, local.libraryCollections)
        return SyncData(
            version = maxOf(remote.version, local.version),
            updatedAtMs = maxOf(remote.updatedAtMs, local.updatedAtMs),
            favorites = mergedFavorites,
            watchlist = mergedWatchlist,
            history = mergedHistory,
            progress = mergedProgress,
            bookmarks = mergedBookmarks,
            settings = mergedSettings,
            library = mergedLibrary,
            libraryUpdates = mergedUpdates,
            libraryCollections = mergedCollections,
        )
    }

    private fun mergeProgress(remote: Map<String, String>, local: Map<String, String>): Map<String, String> {
        val result = remote.toMutableMap()
        local.forEach { (key, localValue) ->
            val remoteValue = result[key]
            if (remoteValue == null || entryTimestamp(localValue) > entryTimestamp(remoteValue)) {
                result[key] = localValue
            }
        }
        return result
    }

    private fun entryTimestamp(value: String): Long =
        value.split(";").getOrNull(2)?.toLongOrNull() ?: 0L

    private fun mergeLibrary(remote: List<LibraryEntry>, local: List<LibraryEntry>): List<LibraryEntry> {
        val byKey = linkedMapOf<String, LibraryEntry>()
        (remote + local).forEach { entry ->
            val key = entry.book.bookKey
            val prev = byKey[key]
            if (prev == null) {
                byKey[key] = entry
            } else {
                val prevFinished = prev.finishedAtMs ?: -1L
                val curFinished = entry.finishedAtMs ?: -1L
                val chosen = when {
                    curFinished != prevFinished -> if (curFinished > prevFinished) entry else prev
                    entry.addedAtMs >= prev.addedAtMs -> entry.copy(
                        book = entry.book,
                        finishedAtMs = entry.finishedAtMs ?: prev.finishedAtMs,
                    )
                    else -> prev.copy(
                        book = prev.book,
                        finishedAtMs = prev.finishedAtMs ?: entry.finishedAtMs,
                    )
                }
                byKey[key] = chosen
            }
        }
        return byKey.values.sortedByDescending { it.finishedAtMs ?: it.addedAtMs }
    }

    private fun mergeUpdates(remote: LibraryUpdatesState, local: LibraryUpdatesState): LibraryUpdatesState {
        val series = (remote.series + local.series)
            .groupBy { "${it.sourceId}|${it.seriesUrl}" }
            .map { (_, list) ->
                list.maxBy { it.lastCheckedMs }.copy(
                    knownBookKeys = list.flatMap { it.knownBookKeys }.toSet(),
                )
            }
        val authors = (remote.authors + local.authors)
            .groupBy { "${it.mode}|${it.name.lowercase()}" }
            .map { (_, list) ->
                list.maxBy { it.lastCheckedMs }.copy(
                    knownBookKeys = list.flatMap { it.knownBookKeys }.toSet(),
                )
            }
        val books = (remote.books + local.books)
            .groupBy { it.bookKey }
            .map { (_, list) ->
                val best = list.maxBy { it.lastCheckedMs }
                best.copy(knownTrackCount = list.maxOf { it.knownTrackCount })
            }
        val events = (remote.events + local.events)
            .distinctBy { it.id }
            .sortedByDescending { it.detectedAtMs }
            .take(200)
        return LibraryUpdatesState(series = series, authors = authors, books = books, events = events)
    }

    private fun mergeCollections(
        remote: List<UserLibraryCollection>,
        local: List<UserLibraryCollection>,
    ): List<UserLibraryCollection> {
        val byId = linkedMapOf<String, UserLibraryCollection>()
        (remote + local).forEach { c ->
            val prev = byId[c.id]
            if (prev == null) {
                byId[c.id] = c
            } else {
                val books = (prev.books + c.books).distinctBy { it.bookKey }
                val preferred = if (c.updatedAtMs >= prev.updatedAtMs) c else prev
                byId[c.id] = preferred.copy(
                    books = books,
                    createdAtMs = minOf(
                        prev.createdAtMs.takeIf { it > 0 } ?: Long.MAX_VALUE,
                        c.createdAtMs.takeIf { it > 0 } ?: Long.MAX_VALUE,
                    ).let { if (it == Long.MAX_VALUE) preferred.createdAtMs else it },
                    updatedAtMs = maxOf(prev.updatedAtMs, c.updatedAtMs),
                )
            }
        }
        return byId.values.sortedBy { it.createdAtMs }
    }

    private val Book.bookKey: String
        get() = "$sourceId:$id"
}
