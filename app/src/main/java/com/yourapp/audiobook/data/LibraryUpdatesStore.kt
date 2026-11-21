package com.yourapp.audiobook.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yourapp.audiobook.source.api.Book
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.libraryUpdatesDataStore by preferencesDataStore(name = "library_updates")

enum class UpdateTargetType { SERIES, AUTHOR, READER, BOOK }

data class SeriesSubscription(
    val sourceId: String,
    val seriesUrl: String,
    val title: String,
    val knownBookKeys: Set<String> = emptySet(),
    val lastCheckedMs: Long = 0L,
)

data class AuthorSubscription(
    val name: String,
    val mode: String, // "author" or "reader"
    val knownBookKeys: Set<String> = emptySet(),
    val lastCheckedMs: Long = 0L,
)

data class BookSubscription(
    val bookKey: String,
    val sourceId: String,
    val url: String,
    val title: String,
    val knownTrackCount: Int = 0,
    val lastCheckedMs: Long = 0L,
)

data class LibraryUpdateEvent(
    val id: String,
    val type: UpdateTargetType,
    val targetTitle: String,
    val book: Book? = null,
    val detail: String? = null,
    val detectedAtMs: Long,
    val seen: Boolean = false,
)

data class LibraryUpdatesState(
    val series: List<SeriesSubscription> = emptyList(),
    val authors: List<AuthorSubscription> = emptyList(),
    val books: List<BookSubscription> = emptyList(),
    val events: List<LibraryUpdateEvent> = emptyList(),
)

class LibraryUpdatesStore(context: Context) {

    private val appContext = context.applicationContext
    private val changeSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    val changes: Flow<Unit> = changeSignal.asSharedFlow()

    val state: Flow<LibraryUpdatesState> = appContext.libraryUpdatesDataStore.data.map { prefs ->
        LibraryUpdatesState(
            series = prefs[seriesKey]?.let(::decodeSeries).orEmpty(),
            authors = prefs[authorsKey]?.let(::decodeAuthors).orEmpty(),
            books = prefs[booksKey]?.let(::decodeBooks).orEmpty(),
            events = prefs[eventsKey]?.let(::decodeEvents).orEmpty(),
        )
    }

    val unseenCount: Flow<Int> = state.map { it.events.count { e -> !e.seen } }

    suspend fun toggleSeries(sourceId: String, seriesUrl: String, title: String, seedBookKeys: Set<String> = emptySet()) {
        mutate { cur ->
            val exists = cur.series.any { it.sourceId == sourceId && it.seriesUrl == seriesUrl }
            if (exists) {
                cur.copy(series = cur.series.filterNot { it.sourceId == sourceId && it.seriesUrl == seriesUrl })
            } else {
                cur.copy(series = cur.series + SeriesSubscription(sourceId, seriesUrl, title, seedBookKeys))
            }
        }
    }

    suspend fun setSeriesSnapshot(sourceId: String, seriesUrl: String, title: String, knownBookKeys: Set<String>) {
        mutate { cur ->
            val idx = cur.series.indexOfFirst { it.sourceId == sourceId && it.seriesUrl == seriesUrl }
            val list = cur.series.toMutableList()
            val item = SeriesSubscription(sourceId, seriesUrl, title, knownBookKeys, System.currentTimeMillis())
            if (idx >= 0) list[idx] = item else list += item
            cur.copy(series = list)
        }
    }

    suspend fun isSeriesFollowed(sourceId: String, seriesUrl: String): Boolean =
        snapshot().series.any { it.sourceId == sourceId && it.seriesUrl == seriesUrl }

    suspend fun toggleAuthor(name: String, mode: String, seedBookKeys: Set<String> = emptySet()) {
        mutate { cur ->
            val exists = cur.authors.any { it.name.equals(name, true) && it.mode == mode }
            if (exists) {
                cur.copy(authors = cur.authors.filterNot { it.name.equals(name, true) && it.mode == mode })
            } else {
                cur.copy(authors = cur.authors + AuthorSubscription(name, mode, seedBookKeys))
            }
        }
    }

    suspend fun setAuthorSnapshot(name: String, mode: String, knownBookKeys: Set<String>) {
        mutate { cur ->
            val idx = cur.authors.indexOfFirst { it.name.equals(name, true) && it.mode == mode }
            val list = cur.authors.toMutableList()
            val item = AuthorSubscription(name, mode, knownBookKeys, System.currentTimeMillis())
            if (idx >= 0) list[idx] = item else list += item
            cur.copy(authors = list)
        }
    }

    suspend fun toggleBook(book: Book, knownTrackCount: Int = 0) {
        val key = keyOf(book)
        mutate { cur ->
            val exists = cur.books.any { it.bookKey == key }
            if (exists) {
                cur.copy(books = cur.books.filterNot { it.bookKey == key })
            } else {
                cur.copy(
                    books = cur.books + BookSubscription(
                        bookKey = key,
                        sourceId = book.sourceId,
                        url = book.url,
                        title = book.title,
                        knownTrackCount = knownTrackCount,
                    ),
                )
            }
        }
    }

    suspend fun setBookSnapshot(bookKey: String, sourceId: String, url: String, title: String, knownTrackCount: Int) {
        mutate { cur ->
            val idx = cur.books.indexOfFirst { it.bookKey == bookKey }
            val list = cur.books.toMutableList()
            val item = BookSubscription(bookKey, sourceId, url, title, knownTrackCount, System.currentTimeMillis())
            if (idx >= 0) list[idx] = item else list += item
            cur.copy(books = list)
        }
    }

    suspend fun removeBook(bookKey: String) {
        mutate { cur -> cur.copy(books = cur.books.filterNot { it.bookKey == bookKey }) }
    }

    suspend fun addEvents(newEvents: List<LibraryUpdateEvent>) {
        if (newEvents.isEmpty()) return
        mutate { cur ->
            val existingIds = cur.events.map { it.id }.toSet()
            val merged = (newEvents.filterNot { it.id in existingIds } + cur.events)
                .sortedByDescending { it.detectedAtMs }
                .take(MAX_EVENTS)
            cur.copy(events = merged)
        }
    }

    suspend fun markAllSeen() {
        mutate { cur -> cur.copy(events = cur.events.map { it.copy(seen = true) }) }
    }

    suspend fun clearEvents() {
        mutate { cur -> cur.copy(events = emptyList()) }
    }

    suspend fun snapshot(): LibraryUpdatesState = state.first()

    suspend fun restore(value: LibraryUpdatesState) {
        appContext.libraryUpdatesDataStore.edit { prefs ->
            prefs[seriesKey] = encodeSeries(value.series)
            prefs[authorsKey] = encodeAuthors(value.authors)
            prefs[booksKey] = encodeBooks(value.books)
            prefs[eventsKey] = encodeEvents(value.events)
        }
        changeSignal.emit(Unit)
    }

    private suspend fun mutate(block: (LibraryUpdatesState) -> LibraryUpdatesState) {
        appContext.libraryUpdatesDataStore.edit { prefs ->
            val cur = LibraryUpdatesState(
                series = prefs[seriesKey]?.let(::decodeSeries).orEmpty(),
                authors = prefs[authorsKey]?.let(::decodeAuthors).orEmpty(),
                books = prefs[booksKey]?.let(::decodeBooks).orEmpty(),
                events = prefs[eventsKey]?.let(::decodeEvents).orEmpty(),
            )
            val next = block(cur)
            prefs[seriesKey] = encodeSeries(next.series)
            prefs[authorsKey] = encodeAuthors(next.authors)
            prefs[booksKey] = encodeBooks(next.books)
            prefs[eventsKey] = encodeEvents(next.events)
        }
        changeSignal.emit(Unit)
    }

    private fun keyOf(book: Book): String = "${book.sourceId}:${book.id}"

    private fun encodeSeries(list: List<SeriesSubscription>): String = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().apply {
                put("sourceId", s.sourceId)
                put("seriesUrl", s.seriesUrl)
                put("title", s.title)
                put("knownBookKeys", JSONArray(s.knownBookKeys.toList()))
                put("lastCheckedMs", s.lastCheckedMs)
            })
        }
    }.toString()

    private fun decodeSeries(raw: String): List<SeriesSubscription> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            SeriesSubscription(
                sourceId = o.optString("sourceId"),
                seriesUrl = o.optString("seriesUrl"),
                title = o.optString("title"),
                knownBookKeys = o.optJSONArray("knownBookKeys")?.toStringSet().orEmpty(),
                lastCheckedMs = o.optLong("lastCheckedMs"),
            )
        }
    }.getOrDefault(emptyList())

    private fun encodeAuthors(list: List<AuthorSubscription>): String = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().apply {
                put("name", s.name)
                put("mode", s.mode)
                put("knownBookKeys", JSONArray(s.knownBookKeys.toList()))
                put("lastCheckedMs", s.lastCheckedMs)
            })
        }
    }.toString()

    private fun decodeAuthors(raw: String): List<AuthorSubscription> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            AuthorSubscription(
                name = o.optString("name"),
                mode = o.optString("mode", "author"),
                knownBookKeys = o.optJSONArray("knownBookKeys")?.toStringSet().orEmpty(),
                lastCheckedMs = o.optLong("lastCheckedMs"),
            )
        }
    }.getOrDefault(emptyList())

    private fun encodeBooks(list: List<BookSubscription>): String = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().apply {
                put("bookKey", s.bookKey)
                put("sourceId", s.sourceId)
                put("url", s.url)
                put("title", s.title)
                put("knownTrackCount", s.knownTrackCount)
                put("lastCheckedMs", s.lastCheckedMs)
            })
        }
    }.toString()

    private fun decodeBooks(raw: String): List<BookSubscription> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            BookSubscription(
                bookKey = o.optString("bookKey"),
                sourceId = o.optString("sourceId"),
                url = o.optString("url"),
                title = o.optString("title"),
                knownTrackCount = o.optInt("knownTrackCount"),
                lastCheckedMs = o.optLong("lastCheckedMs"),
            )
        }
    }.getOrDefault(emptyList())

    private fun encodeEvents(list: List<LibraryUpdateEvent>): String = JSONArray().apply {
        list.forEach { e ->
            put(JSONObject().apply {
                put("id", e.id)
                put("type", e.type.name)
                put("targetTitle", e.targetTitle)
                putOpt("detail", e.detail)
                put("detectedAtMs", e.detectedAtMs)
                put("seen", e.seen)
                if (e.book != null) put("book", encodeBook(e.book)) else put("book", JSONObject.NULL)
            })
        }
    }.toString()

    private fun decodeEvents(raw: String): List<LibraryUpdateEvent> = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val type = runCatching { UpdateTargetType.valueOf(o.optString("type")) }.getOrNull() ?: return@mapNotNull null
            val bookJson = o.optJSONObject("book")
            LibraryUpdateEvent(
                id = o.optString("id"),
                type = type,
                targetTitle = o.optString("targetTitle"),
                book = bookJson?.let(::decodeBook),
                detail = o.optString("detail").takeIf { it.isNotBlank() },
                detectedAtMs = o.optLong("detectedAtMs"),
                seen = o.optBoolean("seen"),
            )
        }
    }.getOrDefault(emptyList())

    private fun JSONArray.toStringSet(): Set<String> = buildSet {
        for (i in 0 until length()) optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
    }

    private fun encodeBook(book: Book): JSONObject = JSONObject().apply {
        put("sourceId", book.sourceId); put("id", book.id); put("title", book.title); put("url", book.url)
        putOpt("coverUrl", book.coverUrl); putOpt("author", book.author); putOpt("reader", book.reader)
        putOpt("durationText", book.durationText); putOpt("genre", book.genre)
        putOpt("seriesTitle", book.seriesTitle); putOpt("seriesIndex", book.seriesIndex); putOpt("seriesUrl", book.seriesUrl)
    }

    private fun decodeBook(json: JSONObject): Book = Book(
        sourceId = json.optString("sourceId"), id = json.optString("id"),
        title = json.optString("title"), url = json.optString("url"),
        coverUrl = json.optString("coverUrl").takeIf { it.isNotBlank() },
        author = json.optString("author").takeIf { it.isNotBlank() },
        reader = json.optString("reader").takeIf { it.isNotBlank() },
        durationText = json.optString("durationText").takeIf { it.isNotBlank() },
        genre = json.optString("genre").takeIf { it.isNotBlank() },
        seriesTitle = json.optString("seriesTitle").takeIf { it.isNotBlank() },
        seriesIndex = if (json.has("seriesIndex") && !json.isNull("seriesIndex")) json.optInt("seriesIndex").takeIf { it > 0 } else null,
        seriesUrl = json.optString("seriesUrl").takeIf { it.isNotBlank() },
    )

    companion object {
        private val seriesKey = stringPreferencesKey("series")
        private val authorsKey = stringPreferencesKey("authors")
        private val booksKey = stringPreferencesKey("books")
        private val eventsKey = stringPreferencesKey("events")
        private const val MAX_EVENTS = 200
    }
}
