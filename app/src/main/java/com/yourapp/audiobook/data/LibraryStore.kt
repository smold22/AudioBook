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
import java.util.UUID

private val Context.libraryDataStore by preferencesDataStore(name = "library")

data class LibraryEntry(
    val book: Book,
    val addedAtMs: Long,
    val finishedAtMs: Long? = null,
)

data class UserLibraryCollection(
    val id: String,
    val name: String,
    val books: List<Book> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

class LibraryStore(context: Context) {

    private val appContext = context.applicationContext

    private val changeSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    /** Сигнал об изменении данных библиотеки (для авто-синхронизации). */
    val changes: Flow<Unit> = changeSignal.asSharedFlow()

    private val entriesFlow = appContext.libraryDataStore.data.map { prefs ->
        prefs[entriesKey]?.let(::decodeList).orEmpty()
    }

    val entries: Flow<List<LibraryEntry>> = entriesFlow

    val finishedEntries: Flow<List<LibraryEntry>> = entriesFlow.map { list ->
        list.filter { it.finishedAtMs != null }.sortedByDescending { it.finishedAtMs ?: it.addedAtMs }
    }

    val finishedKeys: Flow<Set<String>> = entriesFlow.map { list ->
        list.filter { it.finishedAtMs != null }.map { keyOf(it.book) }.toSet()
    }

    val collections: Flow<List<UserLibraryCollection>> = appContext.libraryDataStore.data.map { prefs ->
        prefs[collectionsKey]?.let(::decodeCollections).orEmpty()
    }

    suspend fun markFinished(book: Book) {
        val now = System.currentTimeMillis()
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[entriesKey]?.let(::decodeList).orEmpty()
            val key = keyOf(book)
            val existing = current.firstOrNull { keyOf(it.book) == key }
            val updated = if (existing != null) {
                current.map {
                    if (keyOf(it.book) == key) {
                        it.copy(book = book, finishedAtMs = it.finishedAtMs ?: now)
                    } else {
                        it
                    }
                }
            } else {
                listOf(LibraryEntry(book = book, addedAtMs = now, finishedAtMs = now)) + current
            }
            prefs[entriesKey] = encodeList(updated)
        }
        changeSignal.emit(Unit)
    }

    suspend fun markUnfinished(bookKey: String) {
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[entriesKey]?.let(::decodeList).orEmpty()
            val updated = current.map {
                if (keyOf(it.book) == bookKey) it.copy(finishedAtMs = null) else it
            }
            prefs[entriesKey] = encodeList(updated)
        }
        changeSignal.emit(Unit)
    }

    suspend fun toggleFinished(book: Book) {
        val key = keyOf(book)
        val current = snapshot()
        val existing = current.firstOrNull { keyOf(it.book) == key }
        if (existing?.finishedAtMs != null) {
            markUnfinished(key)
        } else {
            markFinished(book)
        }
    }

    suspend fun ensureAdded(book: Book) {
        val now = System.currentTimeMillis()
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[entriesKey]?.let(::decodeList).orEmpty()
            val key = keyOf(book)
            if (current.any { keyOf(it.book) == key }) {
                prefs[entriesKey] = encodeList(current.map {
                    if (keyOf(it.book) == key) it.copy(book = book) else it
                })
            } else {
                prefs[entriesKey] = encodeList(
                    listOf(LibraryEntry(book = book, addedAtMs = now, finishedAtMs = null)) + current,
                )
            }
        }
        changeSignal.emit(Unit)
    }

    suspend fun remove(bookKey: String) {
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[entriesKey]?.let(::decodeList).orEmpty()
            prefs[entriesKey] = encodeList(current.filterNot { keyOf(it.book) == bookKey })
        }
        changeSignal.emit(Unit)
    }

    suspend fun createCollection(name: String): String {
        val trimmed = name.trim().ifEmpty { "Моя библиотека" }
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[collectionsKey]?.let(::decodeCollections).orEmpty()
            prefs[collectionsKey] = encodeCollections(
                current + UserLibraryCollection(
                    id = id,
                    name = trimmed,
                    books = emptyList(),
                    createdAtMs = now,
                    updatedAtMs = now,
                ),
            )
        }
        changeSignal.emit(Unit)
        return id
    }

    suspend fun renameCollection(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val now = System.currentTimeMillis()
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[collectionsKey]?.let(::decodeCollections).orEmpty()
            prefs[collectionsKey] = encodeCollections(
                current.map { c ->
                    if (c.id == id) c.copy(name = trimmed, updatedAtMs = now) else c
                },
            )
        }
        changeSignal.emit(Unit)
    }

    suspend fun deleteCollection(id: String) {
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[collectionsKey]?.let(::decodeCollections).orEmpty()
            prefs[collectionsKey] = encodeCollections(current.filterNot { it.id == id })
        }
        changeSignal.emit(Unit)
    }

    suspend fun addBookToCollection(collectionId: String, book: Book) {
        val key = keyOf(book)
        val now = System.currentTimeMillis()
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[collectionsKey]?.let(::decodeCollections).orEmpty()
            prefs[collectionsKey] = encodeCollections(
                current.map { c ->
                    if (c.id != collectionId) return@map c
                    if (c.books.any { keyOf(it) == key }) {
                        c.copy(
                            books = c.books.map { if (keyOf(it) == key) book else it },
                            updatedAtMs = now,
                        )
                    } else {
                        c.copy(books = c.books + book, updatedAtMs = now)
                    }
                },
            )
        }
        changeSignal.emit(Unit)
    }

    suspend fun removeBookFromCollection(collectionId: String, bookKey: String) {
        val now = System.currentTimeMillis()
        appContext.libraryDataStore.edit { prefs ->
            val current = prefs[collectionsKey]?.let(::decodeCollections).orEmpty()
            prefs[collectionsKey] = encodeCollections(
                current.map { c ->
                    if (c.id == collectionId) {
                        c.copy(
                            books = c.books.filterNot { keyOf(it) == bookKey },
                            updatedAtMs = now,
                        )
                    } else {
                        c
                    }
                },
            )
        }
        changeSignal.emit(Unit)
    }

    suspend fun snapshot(): List<LibraryEntry> = entriesFlow.first()

    suspend fun restore(entries: List<LibraryEntry>) {
        appContext.libraryDataStore.edit { prefs ->
            prefs[entriesKey] = encodeList(entries)
        }
        changeSignal.emit(Unit)
    }

    suspend fun snapshotCollections(): List<UserLibraryCollection> =
        appContext.libraryDataStore.data.first()[collectionsKey]?.let(::decodeCollections).orEmpty()

    suspend fun restoreCollections(collections: List<UserLibraryCollection>) {
        appContext.libraryDataStore.edit { prefs ->
            prefs[collectionsKey] = encodeCollections(collections)
        }
        changeSignal.emit(Unit)
    }

    fun keyOf(book: Book): String = "${book.sourceId}:${book.id}"

    private fun decodeList(raw: String): List<LibraryEntry> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val json = array.optJSONObject(index) ?: return@mapNotNull null
            val bookJson = json.optJSONObject("book") ?: return@mapNotNull null
            LibraryEntry(
                book = decodeBook(bookJson),
                addedAtMs = json.optLong("addedAtMs"),
                finishedAtMs = if (json.has("finishedAtMs") && !json.isNull("finishedAtMs")) {
                    json.optLong("finishedAtMs")
                } else {
                    null
                },
            )
        }
    }.getOrDefault(emptyList())

    private fun encodeList(entries: List<LibraryEntry>): String =
        JSONArray().apply {
            entries.forEach { entry ->
                put(
                    JSONObject().apply {
                        put("book", encodeBook(entry.book))
                        put("addedAtMs", entry.addedAtMs)
                        if (entry.finishedAtMs != null) {
                            put("finishedAtMs", entry.finishedAtMs)
                        } else {
                            put("finishedAtMs", JSONObject.NULL)
                        }
                    },
                )
            }
        }.toString()

    private fun decodeCollections(raw: String): List<UserLibraryCollection> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val json = array.optJSONObject(index) ?: return@mapNotNull null
            val id = json.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = json.optString("name").takeIf { it.isNotBlank() } ?: "Библиотека"
            val booksArray = json.optJSONArray("books") ?: JSONArray()
            val books = (0 until booksArray.length()).mapNotNull { bi ->
                val b = booksArray.optJSONObject(bi) ?: return@mapNotNull null
                runCatching { decodeBook(b) }.getOrNull()
            }
            UserLibraryCollection(
                id = id,
                name = name,
                books = books,
                createdAtMs = json.optLong("createdAtMs"),
                updatedAtMs = json.optLong("updatedAtMs"),
            )
        }
    }.getOrDefault(emptyList())

    private fun encodeCollections(collections: List<UserLibraryCollection>): String =
        JSONArray().apply {
            collections.forEach { c ->
                put(
                    JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("createdAtMs", c.createdAtMs)
                        put("updatedAtMs", c.updatedAtMs)
                        put(
                            "books",
                            JSONArray().apply { c.books.forEach { put(encodeBook(it)) } },
                        )
                    },
                )
            }
        }.toString()

    private fun encodeBook(book: Book): JSONObject = JSONObject().apply {
        put("sourceId", book.sourceId)
        put("id", book.id)
        put("title", book.title)
        put("url", book.url)
        putOpt("coverUrl", book.coverUrl)
        putOpt("author", book.author)
        putOpt("reader", book.reader)
        putOpt("durationText", book.durationText)
        putOpt("genre", book.genre)
        putOpt("seriesTitle", book.seriesTitle)
        putOpt("seriesIndex", book.seriesIndex)
        putOpt("seriesUrl", book.seriesUrl)
    }

    private fun decodeBook(json: JSONObject): Book = Book(
        sourceId = json.optString("sourceId"),
        id = json.optString("id"),
        title = json.optString("title"),
        url = json.optString("url"),
        coverUrl = json.optString("coverUrl").takeIf { it.isNotBlank() },
        author = json.optString("author").takeIf { it.isNotBlank() },
        reader = json.optString("reader").takeIf { it.isNotBlank() },
        durationText = json.optString("durationText").takeIf { it.isNotBlank() },
        genre = json.optString("genre").takeIf { it.isNotBlank() },
        seriesTitle = json.optString("seriesTitle").takeIf { it.isNotBlank() },
        seriesIndex = if (json.has("seriesIndex") && !json.isNull("seriesIndex")) {
            json.optInt("seriesIndex").takeIf { it > 0 }
        } else {
            null
        },
        seriesUrl = json.optString("seriesUrl").takeIf { it.isNotBlank() },
    )

    companion object {
        private val entriesKey = stringPreferencesKey("entries")
        private val collectionsKey = stringPreferencesKey("collections")
    }
}
