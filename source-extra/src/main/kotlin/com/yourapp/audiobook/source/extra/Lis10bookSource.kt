package com.yourapp.audiobook.source.extra

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.source.api.AudiobookSource
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.BookDetails
import com.yourapp.audiobook.source.api.Genre
import okhttp3.OkHttpClient
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Источник «Лис10бук»: https://lis10book.com
 *
 * Сайт закрыл HTML-страницы проверкой Cloudflare Turnstile, но его внутренний API
 * остаётся доступным: /api/books (каталог и жанры), /api/search, /api/books/{slug}
 * (метаданные) и /api/p/{slug} (ссылки на аудио). Используем API напрямую.
 */
class Lis10bookSource(
    private val client: OkHttpClient = buildClient(),
) : AudiobookSource {

    override val id = "lis10book"
    override val name = "Лис10бук"
    override val baseUrl = "https://lis10book.com"

    override fun urlForId(bookId: String): String =
        if (bookId.startsWith("http")) bookId else bookUrl(slugFrom(bookId))

    override suspend fun home(page: Int): List<Book> =
        parseBookList(api("/api/books?page=${page.coerceAtLeast(1)}"))

    override suspend fun newBooks(page: Int): List<Book> = home(page)

    override fun supportsNew(): Boolean = true

    override suspend fun search(query: String, page: Int): List<Book> = try {
        parseBookList(api("/api/search?q=${encode(query)}&page=${page.coerceAtLeast(1)}"))
    } catch (_: Exception) {
        emptyList()
    }

    override suspend fun getBookDetails(url: String): BookDetails {
        val slug = slugFrom(url)
        val obj = api("/api/books/${encode(slug)}")
        val title = obj?.string("title") ?: slug
        val seriesSlug = obj?.seriesValue("slug")
        val book = Book(
            sourceId = id,
            id = url,
            title = title,
            url = url,
            coverUrl = obj?.coverUrl(),
            author = obj?.string("authorName") ?: obj?.names("authors"),
            reader = obj?.string("narratorName") ?: obj?.names("narrators"),
            durationText = obj?.int("totalDurationSec")?.let(::durationText),
            genre = obj?.names("genres"),
            seriesTitle = obj?.seriesValue("name"),
            seriesIndex = obj?.int("seriesOrder"),
            seriesUrl = seriesSlug?.let { "$baseUrl/api/books?series=$it" },
        )
        return BookDetails(
            book = book,
            description = obj?.string("description")
                ?.replace(Regex("<[^>]+>"), " ")
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .toNullIfBlank(),
            tracks = fetchTracks(slug, title),
        )
    }

    override suspend fun books(url: String, page: Int): List<Book> {
        val target = when {
            url.contains("/api/books?") -> withPage(url, page)
            url.contains("/api/genres/") -> withPage(url, page)
            else -> "/api/books?page=${page.coerceAtLeast(1)}"
        }
        return parseBookList(api(target))
    }

    override suspend fun seriesBooks(seriesUrl: String, page: Int): List<Book> =
        parseBookList(api(withPage(seriesUrl, page)))

    override suspend fun genres(): List<Genre> {
        val array = apiArray("/api/genres") ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element.asObjectOrNull() ?: return@mapNotNull null
            val name = obj.string("name") ?: return@mapNotNull null
            val slug = obj.string("slug") ?: return@mapNotNull null
            Genre(
                name = name,
                url = "$baseUrl/api/books?genre=$slug",
                bookCount = (obj.get("count")?.asObjectOrNull()?.int("books")
                    ?: obj.get("_count")?.asObjectOrNull()?.int("books"))?.toLong(),
            )
        }.distinctBy { it.url }
    }

    override suspend fun genreBookCount(url: String): Long? {
        val encodedSlug = Regex("""[?&]genre=([^&]+)""").find(url)?.groupValues?.get(1)
            ?: return null
        val slug = try {
            URLDecoder.decode(encodedSlug, "UTF-8")
        } catch (_: Exception) {
            encodedSlug
        }
        val obj = api("/api/genres/${encode(slug)}") ?: return null
        return obj.get("books")?.asObjectOrNull()?.int("total")?.toLong()
    }

    private suspend fun api(pathOrUrl: String): JsonObject? = try {
        val url = if (pathOrUrl.startsWith("http")) pathOrUrl else baseUrl + pathOrUrl
        val json = JsonParser.parseString(getHtml(client, url))
        if (json.isJsonObject) json.asJsonObject else null
    } catch (_: Exception) {
        null
    }

    private suspend fun apiArray(pathOrUrl: String): com.google.gson.JsonArray? = try {
        val url = if (pathOrUrl.startsWith("http")) pathOrUrl else baseUrl + pathOrUrl
        val json = JsonParser.parseString(getHtml(client, url))
        if (json.isJsonArray) json.asJsonArray else null
    } catch (_: Exception) {
        null
    }

    private fun parseBookList(root: JsonObject?): List<Book> {
        val items = root?.getAsJsonArray("items") ?: return emptyList()
        return items.mapNotNull { it.asObjectOrNull()?.let(::bookFromItem) }
    }

    private fun bookFromItem(obj: JsonObject): Book? {
        val slug = obj.string("slug") ?: return null
        val title = obj.string("title") ?: return null
        val url = bookUrl(slug)
        return Book(
            sourceId = id,
            id = url,
            title = title,
            url = url,
            coverUrl = obj.coverUrl(),
            author = obj.string("authorName") ?: obj.names("authors"),
            reader = obj.string("narratorName") ?: obj.names("narrators"),
            durationText = obj.int("totalDurationSec")?.let(::durationText),
        )
    }

    private suspend fun fetchTracks(slug: String, bookName: String): List<AudioTrack> {
        val obj = api("/api/p/${encode(slug)}") ?: return emptyList()
        val chapters = obj.getAsJsonArray("chapters") ?: return emptyList()
        return chapters.mapNotNull { element ->
            val chapter = element.asObjectOrNull() ?: return@mapNotNull null
            val src = chapter.string("src") ?: return@mapNotNull null
            AudioTrack(
                title = chapter.string("title") ?: bookName,
                url = src,
                durationSeconds = chapter.int("durationSec"),
            )
        }
    }

    private fun bookUrl(slug: String): String = "$baseUrl/audio/$slug/"

    private fun slugFrom(url: String): String =
        url.trimEnd('/').substringBefore('?').substringAfterLast('/')

    private fun withPage(url: String, page: Int): String {
        val value = page.coerceAtLeast(1)
        return when {
            url.contains("page=") -> url.replace(Regex("""page=\d+"""), "page=$value")
            url.contains('?') -> "$url&page=$value"
            else -> "$url?page=$value"
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun durationText(seconds: Int): String? {
        if (seconds <= 0) return null
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return if (hours > 0) "$hours ч $minutes мин" else "$minutes мин"
    }

    private fun JsonObject.coverUrl(): String? =
        string("coverPath")?.let { "$baseUrl/wp-content/uploads/$it" }.toNullIfBlank()

    private fun JsonObject.names(key: String): String? =
        getAsJsonArray(key)?.mapNotNull { it.asObjectOrNull()?.string("name") }
            ?.joinToString(", ")
            .toNullIfBlank()

    private fun JsonObject.seriesValue(key: String): String? =
        getAsJsonArray("series")?.firstOrNull()?.asObjectOrNull()?.string(key)

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int? = try {
        get(key)?.takeIf { it.isJsonPrimitive }?.asInt
    } catch (_: Exception) {
        null
    }

    private fun JsonElement?.asObjectOrNull(): JsonObject? =
        this?.takeIf { it.isJsonObject }?.asJsonObject
}
