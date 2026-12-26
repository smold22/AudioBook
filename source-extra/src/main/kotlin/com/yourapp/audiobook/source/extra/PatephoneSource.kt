package com.yourapp.audiobook.source.extra

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.source.api.AudiobookSource
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.BookDetails
import com.yourapp.audiobook.source.api.Genre
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/**
 * Источник «Патефон» (patephone.com).
 *
 * Использует публичный клиентский JSON API `https://api.patephone.com/client-api/`.
 * API требует заголовки клиента `X-CLIENT-IDENTIFIER` / `X-FEATURES`, а для
 * воспроизведения — анонимную авторизацию устройства и короткоживущий ad-токен
 * (см. [PatephoneSession]). Полный HLS-поток книги запрашивается через
 * `/requestUrl/stream/{id}/ad/get`; заголовки для CDN подставляются плеером.
 */
class PatephoneSource(
    client: OkHttpClient = buildClient(),
    storageFile: File? = null,
    playbackUserAgent: String = PatephoneSession.DEFAULT_PLAYBACK_USER_AGENT,
) : AudiobookSource {

    private val client: OkHttpClient = client.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", PatephoneSession.API_USER_AGENT)
                .build()
            chain.proceed(request)
        }
        .build()

    init {
        PatephoneSession.configure(this.client, storageFile, playbackUserAgent)
    }

    override val id = "patephone"
    override val name = "Патерн"
    override val baseUrl = "https://patephone.com/audiobook"
    override val displayId = "patern"
    override val displayBaseUrl = "https://patern.com/audiobook"

    override suspend fun home(page: Int): List<Book> =
        parseBooks(getJson("/books/editorschoice?p=${pageParam(page)}"))

    override suspend fun search(query: String, page: Int): List<Book> = coroutineScope {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val p = pageParam(page)

        val booksDeferred = async {
            parseBooks(getJson("/search/book?search_string=$encoded&product_type=any&p=$p"))
        }
        val authorsDeferred = async {
            getJson("/search/author?search_string=$encoded&product_type=any&p=$p")
        }
        val readersDeferred = async {
            getJson("/search/reader?search_string=$encoded&product_type=any&p=$p")
        }

        val result = mutableListOf<Book>()
        val seen = linkedSetOf<String>()
        fun addAll(books: List<Book>) {
            for (book in books) {
                if (seen.add(book.id)) result += book
            }
        }

        // Поиск книг в API плохо находит по фамилии автора/чтеца, поэтому
        // сначала добавляем книги найденных авторов и исполнителей.
        val persons = mutableListOf<JsonObject>()
        listOf(authorsDeferred.await(), readersDeferred.await()).forEach { root ->
            root?.arr("authors")?.forEach { el ->
                el.takeIf { it.isJsonObject }?.asJsonObject?.let { persons += it }
            }
        }
        val personIds = linkedSetOf<Int>()
        persons.forEach { person ->
            person.int("id")?.let { personIds += it }
        }
        for (personId in personIds.take(MAX_SEARCH_PERSONS)) {
            val full = parseBooks(getJson("/author/$personId/books?p=$p"))
            if (full.isNotEmpty()) {
                addAll(full)
            } else {
                val person = persons.firstOrNull { it.int("id") == personId } ?: continue
                addAll(parsePersonBooks(person))
            }
        }

        addAll(booksDeferred.await())
        result
    }

    override suspend fun getBookDetails(url: String): BookDetails {
        val bookId = extractEntityId(url)
            ?: throw IOException("Не удалось определить ID книги Patephone: $url")
        val root = getJson("/books/$bookId")
            ?: throw IOException("Не удалось загрузить книгу Patephone: $bookId")
        val obj = root.obj("book")
            ?: throw IOException("Книга Patephone не найдена: $bookId")

        PatephoneSession.updateAdToken(root.str("ad_token"))

        val series = seriesCollectionOf(obj)
        val book = parseBook(obj, series)
            ?: throw IOException("Не удалось разобрать книгу Patephone: $bookId")
        val description = cleanDescription(obj.str("description")).toNullIfBlank()
        val seriesBooks = series?.arr("books")
            ?.mapNotNull { el ->
                el.takeIf { it.isJsonObject }?.asJsonObject?.let { parseBook(it, series) }
            }
            .orEmpty()
        val tracks = try {
            buildTracks(bookId, obj)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Если полный поток получить не удалось, оставляем превью-фрагмент.
            previewTracks(obj)
        }

        return BookDetails(
            book = book,
            description = description,
            tracks = tracks,
            seriesBooks = seriesBooks,
        )
    }

    override suspend fun genres(): List<Genre> {
        val result = mutableListOf<Genre>()
        val seen = mutableSetOf<String>()
        var p = 0
        while (p < MAX_GENRE_PAGES) {
            val root = getJson("/genres?p=$p") ?: break
            val arr = root.arr("genres") ?: break
            if (arr.size() == 0) break
            arr.forEach { el ->
                val g = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val gid = g.int("id") ?: return@forEach
                val name = g.str("name").replace("\u00AD", "").trim()
                if (name.isBlank()) return@forEach
                val url = "$baseUrl/genre/$gid"
                if (seen.add(url)) {
                    result += Genre(name = name, url = url, bookCount = g.long("books_number"))
                }
            }
            val paging = root.obj("paging")
            val countAll = paging?.int("count_all") ?: arr.size()
            val limit = paging?.int("limit") ?: 24
            if (limit <= 0 || (p + 1) * limit >= countAll) break
            p++
        }
        return result
    }

    override suspend fun genreBookCount(url: String): Long? {
        val entityId = extractEntityId(url) ?: return null
        val path = when {
            url.contains("/genre/") -> "/genres/$entityId/books?p=0"
            url.contains("/collection/") -> "/collections/$entityId/books?p=0"
            url.contains("/author/") -> "/author/$entityId/books?p=0"
            else -> return null
        }
        val root = getJson(path) ?: return null
        val paging = root.obj("paging") ?: return null
        return paging.long("count_all") ?: paging.long("count")
    }

    override suspend fun books(url: String, page: Int): List<Book> {
        val p = pageParam(page)
        val entityId = extractEntityId(url)
        val path = when {
            url.contains("/genre/") -> entityId?.let { "/genres/$it/books?p=$p" }
            url.contains("/collection/") -> entityId?.let { "/collections/$it/books?p=$p" }
            url.contains("/author/") -> entityId?.let { "/author/$it/books?p=$p" }
            url.contains("editorschoice") -> "/books/editorschoice?p=$p"
            url.contains("recommendations") -> "/books/recommendations?p=$p"
            else -> null
        } ?: return emptyList()
        return parseBooks(getJson(path))
    }

    override suspend fun seriesBooks(seriesUrl: String, page: Int): List<Book> =
        books(seriesUrl, page)

    override fun urlForId(bookId: String): String =
        if (bookId.startsWith("http")) bookId else "$baseUrl/$bookId"

    private suspend fun getJson(path: String, needAd: Boolean = false): JsonObject? =
        withContext(Dispatchers.IO) {
            val url = if (path.startsWith("http")) path else "$API_BASE$path"
            var lastError: Exception? = null
            for (attempt in 0 until 2) {
                val sessionHeaders = PatephoneSession.apiHeaders(ad = needAd)
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .apply {
                        sessionHeaders.forEach { (name, value) -> header(name, value) }
                    }
                    .build()
                try {
                    client.newCall(request).execute().use { response ->
                        val code = response.code
                        val body = response.body?.string().orEmpty()
                        when {
                            code == 401 || code == 403 -> {
                                PatephoneSession.invalidateAuth()
                                lastError = IOException("HTTP $code for $url")
                            }
                            code == 400 && needAd -> {
                                // Patephone помечает 400 как ошибку авторизации потока:
                                // сбрасываем ad_token и пробуем получить URL заново.
                                PatephoneSession.invalidateAd()
                                lastError = IOException("Patephone stream request rejected (HTTP 400) for $url")
                            }
                            code == 404 -> return@withContext null
                            !response.isSuccessful -> throw IOException("HTTP $code for $url")
                            else -> return@withContext runCatching {
                                JsonParser.parseString(body)
                                    .takeIf { it.isJsonObject }
                                    ?.asJsonObject
                            }.getOrNull()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
                if (attempt == 0) delay(300)
            }
            throw lastError ?: IOException("Не удалось выполнить запрос Patephone: $url")
        }

    private fun parseBooks(root: JsonObject?): List<Book> {
        val arr = root?.arr("books") ?: return emptyList()
        return arr.mapNotNull { el ->
            el.takeIf { it.isJsonObject }?.asJsonObject?.let { parseBook(it) }
        }.distinctBy { it.id }
    }

    private fun parsePersonBooks(person: JsonObject): List<Book> {
        val arr = person.arr("books") ?: return emptyList()
        return arr.mapNotNull { el ->
            el.takeIf { it.isJsonObject }?.asJsonObject?.let { parseBook(it) }
        }
    }

    private fun parseBook(obj: JsonObject, parentSeries: JsonObject? = null): Book? {
        val productType = obj.str("product_type")
        if (productType.isNotBlank() && !productType.equals("audiobooks", ignoreCase = true)) {
            return null
        }
        val bookId = obj.int("id") ?: return null
        val title = obj.str("title").takeIf { it.isNotBlank() } ?: return null
        val webId = obj.str("web_id")
        val url = "$baseUrl/${webId.ifBlank { bookId.toString() }}"

        val series = parentSeries ?: seriesCollectionOf(obj)
        val seriesTitle = series?.str("name")?.takeIf { it.isNotBlank() }
        val seriesId = series?.int("id")
        val seriesUrl = seriesId?.let { "$baseUrl/collection/$it" }
        val seriesIndex = series?.arr("books")?.let { books ->
            books.indexOfFirst { el ->
                el.isJsonObject && el.asJsonObject.int("id") == bookId
            }.takeIf { it >= 0 }?.plus(1)
        }

        return Book(
            sourceId = id,
            id = url,
            title = title,
            url = url,
            coverUrl = coverUrlOf(obj),
            author = personsByRole(obj, "author"),
            reader = personsByRole(obj, "reader"),
            durationText = formatDuration(obj.int("duration")),
            genre = genresOf(obj),
            seriesTitle = seriesTitle,
            seriesIndex = seriesIndex,
            seriesUrl = seriesUrl,
        )
    }

    private suspend fun buildTracks(bookId: String, book: JsonObject): List<AudioTrack> {
        val root = getJson("/requestUrl/stream/$bookId/ad/get", needAd = true)
        val streamUrl = root?.str("url").orEmpty()
        if (!streamUrl.startsWith("http")) return previewTracks(book)
        return listOf(
            AudioTrack(
                title = "Полная версия",
                url = streamUrl,
                durationSeconds = book.int("duration"),
                isPreview = false,
            ),
        )
    }

    private fun previewTracks(book: JsonObject): List<AudioTrack> {
        val mp3 = book.str("mp3_preview_url").takeIf { it.startsWith("http") }
        val hls = book.str("preview_stream_url").takeIf { it.startsWith("http") }
        return when {
            mp3 != null -> listOf(
                AudioTrack(title = "Ознакомительный фрагмент", url = mp3, isPreview = true),
            )
            hls != null -> listOf(
                AudioTrack(title = "Ознакомительный фрагмент", url = hls, isPreview = true),
            )
            else -> emptyList()
        }
    }

    private fun seriesCollectionOf(obj: JsonObject): JsonObject? {
        val collections = obj.arr("series_collections") ?: return null
        val objects = collections.mapNotNull { el ->
            el.takeIf { it.isJsonObject }?.asJsonObject
        }
        return objects.firstOrNull { it.str("collection_type").equals("SERIES", ignoreCase = true) }
            ?: objects.firstOrNull()
    }

    private fun coverUrlOf(obj: JsonObject): String? {
        val images = obj.arr("images") ?: return null
        val objects = images.mapNotNull { el ->
            el.takeIf { it.isJsonObject }?.asJsonObject
        }
        val preferred = listOf("image_360", "image_320", "image_240", "image_180", "image_640", "card_1242")
        for (type in preferred) {
            val url = objects.firstOrNull { it.str("type") == type }?.str("url").orEmpty()
            if (url.startsWith("http")) return url
        }
        return objects.firstNotNullOfOrNull { image ->
            image.str("url").takeIf { it.startsWith("http") }
        }
    }

    private fun personsByRole(obj: JsonObject, role: String): String? {
        val arr = obj.arr("authors") ?: return null
        val names = arr.mapNotNull { el ->
            val person = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val roles = person.arr("roles")?.mapNotNull { r ->
                r.takeIf { it.isJsonPrimitive }?.asString
            }.orEmpty()
            val roleAbbr = person.obj("role")?.str("abbr").orEmpty()
            if (role !in roles && !roleAbbr.equals(role, ignoreCase = true)) return@mapNotNull null
            val name = listOf(person.str("first_name"), person.str("last_name"))
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { person.str("fullName") }
                .trim()
            name.takeIf { it.isNotBlank() }
        }.distinct()
        return names.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun genresOf(obj: JsonObject): String? {
        val arr = obj.arr("genres") ?: return null
        val names = arr.mapNotNull { el ->
            el.takeIf { it.isJsonObject }?.asJsonObject?.str("name")?.takeIf { it.isNotBlank() }
        }.distinct()
        return names.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun cleanDescription(raw: String): String {
        if (raw.isBlank()) return ""
        val withBreaks = raw
            .replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""(?i)</(?:p|div|li|h[1-6])\s*>"""), "\n")
        val text = Jsoup.parse(withBreaks).wholeText()
        return text.lines()
            .map { it.replace('\u00A0', ' ').trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun formatDuration(seconds: Int?): String? {
        if (seconds == null || seconds <= 0) return null
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            hours > 0 && minutes > 0 -> "$hours ч $minutes мин"
            hours > 0 -> "$hours ч"
            minutes > 0 -> "$minutes мин"
            else -> "$seconds сек"
        }
    }

    private fun pageParam(page: Int): Int = (page - 1).coerceAtLeast(0)

    private fun extractEntityId(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val last = path.substringAfterLast('/')
        Regex("""^(\d+)""").find(last)?.groupValues?.get(1)?.let { return it }
        return Regex("""(\d+)""").find(last)?.groupValues?.get(1)
    }

    private fun JsonObject.obj(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(name: String): JsonArray? =
        get(name)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.str(name: String): String {
        val el = get(name) ?: return ""
        return if (el.isJsonPrimitive) el.asString.trim() else ""
    }

    private fun JsonObject.int(name: String): Int? {
        val el = get(name) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
    }

    private fun JsonObject.long(name: String): Long? {
        val el = get(name) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asLong }.getOrNull()
    }

    private companion object {
        const val API_BASE = PatephoneSession.API_BASE
        const val MAX_SEARCH_PERSONS = 5
        const val MAX_GENRE_PAGES = 10
    }
}
