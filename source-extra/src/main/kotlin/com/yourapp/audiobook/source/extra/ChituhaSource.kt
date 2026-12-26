package com.yourapp.audiobook.source.extra

import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.source.api.AudiobookSource
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.BookDetails
import com.yourapp.audiobook.source.api.Genre
import com.yourapp.audiobook.source.api.PreviewEvidence
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.net.URLEncoder

class ChituhaSource(
    private val client: OkHttpClient = buildClient(),
) : AudiobookSource {

    override val id = "chituha"
    override val name = "Читуха"
    override val baseUrl = "https://chituha.ru"

    override fun urlForId(bookId: String): String =
        if (bookId.startsWith("http")) bookId else "$baseUrl/$bookId".replace("//", "/").replace("https:/", "https://")

    override suspend fun home(page: Int): List<Book> =
        parseBooks(getHtml(client, pageUrl(baseUrl, page)))

    override suspend fun search(query: String, page: Int): List<Book> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = buildString {
            append(baseUrl)
            append("/index.php?do=search&subaction=search&story=")
            append(encoded)
            if (page > 1) append("&search_start=").append(page)
        }
        return parseBooks(getHtml(client, url, referer = "$baseUrl/"))
    }

    override suspend fun getBookDetails(url: String): BookDetails {
        val html = getHtml(client, url)
        val doc = Jsoup.parse(html, url)

        val h1 = doc.selectFirst("h1.main-title, h1")?.text()?.trim().orEmpty()
        val title = h1
            .removePrefix("?????????? ???????:")
            .removePrefix("??????????:")
            .trim()
            .ifBlank { h1 }

        val cover = doc.selectFirst("center img[src*=/uploads/posts/], img[src*=/uploads/posts/]")
            ?.absUrl("src")
            .toNullIfBlank()

        val description = doc.selectFirst("meta[property=og:description]")
            ?.attr("content")
            ?.let { cleanDescription(it) }
            .toNullIfBlank()

        var author: String? = null
        var reader: String? = null
        var genre: String? = null
        var seriesTitle: String? = null
        var seriesIndex: Int? = null
        var seriesUrl: String? = null
        var durationText: String? = null

        doc.select("li").forEach { li ->
            val label = li.selectFirst("span")?.text()?.trim()?.trimEnd(':')?.lowercase() ?: return@forEach
            val links = li.select("a[href]")
            val valueText = li.ownText().trim().ifBlank { li.text().substringAfter(':').trim() }
            when (label) {
                "?????" -> author = links.joinToString(", ") { it.text().trim() }.ifBlank { valueText }.toNullIfBlank()
                "??????" -> reader = links.joinToString(", ") { it.text().trim() }.ifBlank { valueText }.toNullIfBlank()
                "????", "?????????" -> genre = links.joinToString(", ") { it.text().trim() }.ifBlank { valueText }.toNullIfBlank()
                "????", "?????" -> {
                    val link = links.firstOrNull()
                    seriesTitle = link?.text()?.trim().toNullIfBlank() ?: valueText.substringBefore('/').trim().toNullIfBlank()
                    seriesUrl = link?.absUrl("href").toNullIfBlank()
                    seriesIndex = extractSeriesIndex(valueText) ?: extractSeriesIndex(li.text())
                }
                "?????", "????? ????????", "????????????" -> durationText = valueText.toNullIfBlank()
            }
        }

        val previewEvidence = PreviewEvidence(
            title = title,
            description = description,
        )

        val book = Book(
            sourceId = id,
            id = url,
            title = title,
            url = url,
            coverUrl = cover,
            author = author,
            reader = reader,
            durationText = durationText,
            genre = genre,
            seriesTitle = seriesTitle,
            seriesIndex = seriesIndex,
            seriesUrl = seriesUrl,
            previewEvidence = previewEvidence,
        )

        return BookDetails(
            book = book,
            description = description,
            tracks = parseTracks(html, title),
        )
    }

    override suspend fun books(url: String, page: Int): List<Book> =
        parseBooks(getHtml(client, pageUrl(url, page)))

    override suspend fun genres(): List<Genre> {
        val doc = Jsoup.parse(getHtml(client, baseUrl), baseUrl)
        val result = linkedMapOf<String, Genre>()
        doc.select("a[href*=/kniga_audio_]").forEach { a ->
            val href = a.absUrl("href").ifBlank { return@forEach }
            val normalized = normalizeCategoryUrl(href) ?: return@forEach
            val name = a.text().trim().toNullIfBlank() ?: return@forEach
            if (name.equals("???????", ignoreCase = true)) return@forEach
            result.putIfAbsent(normalized, Genre(name = name, url = normalized))
        }
        return result.values.toList()
    }

    override suspend fun genreBookCount(url: String): Long? =
        estimateCount(client, url, ".thumb, .thumb-in")

    override suspend fun seriesBooks(seriesUrl: String, page: Int): List<Book> =
        books(seriesUrl, page)

    private fun parseBooks(html: String): List<Book> {
        val doc = Jsoup.parse(html, baseUrl)
        val result = mutableListOf<Book>()
        val seen = linkedSetOf<String>()

        doc.select(".thumb").forEach { item ->
            val link = item.selectFirst("a.thumb-caption[href]")
                ?: item.selectFirst(".thumb-img[data-href]")
                ?: item.selectFirst("a[href*=/kniga_audio_]")
                ?: return@forEach
            val href = when {
                link.hasAttr("href") -> link.absUrl("href")
                link.hasAttr("data-href") -> link.absUrl("data-href")
                else -> ""
            }.ifBlank { return@forEach }
            if (!isBookUrl(href)) return@forEach
            if (!seen.add(href)) return@forEach

            val title = item.selectFirst(".thumb-caption")?.text()?.trim().toNullIfBlank()
                ?: item.selectFirst("img[alt]")?.attr("alt")?.trim().toNullIfBlank()
                ?: return@forEach
            val cover = item.selectFirst("img[src]")?.absUrl("src").toNullIfBlank()
            val genre = item.selectFirst(".t-meta, .thumb-genre")?.text()?.trim().toNullIfBlank()
            val (cleanTitle, authorFromTitle) = splitTitleAuthor(title)

            result += Book(
                sourceId = id,
                id = href,
                title = cleanTitle,
                url = href,
                coverUrl = cover,
                author = authorFromTitle,
                genre = genre,
                previewEvidence = PreviewEvidence.fromText(title),
            )
        }

        if (result.isEmpty()) {
            doc.select("a[href*=/kniga_audio_][href$=.html]").forEach { a ->
                val href = a.absUrl("href")
                if (!isBookUrl(href) || !seen.add(href)) return@forEach
                val title = a.text().trim().toNullIfBlank() ?: return@forEach
                val (cleanTitle, authorFromTitle) = splitTitleAuthor(title)
                result += Book(
                    sourceId = id,
                    id = href,
                    title = cleanTitle,
                    url = href,
                    author = authorFromTitle,
                    previewEvidence = PreviewEvidence.fromText(title),
                )
            }
        }
        return result
    }

    private fun parseTracks(html: String, bookTitle: String): List<AudioTrack> {
        val block = Regex("""<!--dle_audio_begin:(.*?)-->|<!--dle_audio_begin\s*:\s*(.*?)-->""", RegexOption.DOT_MATCHES_ALL)
            .find(html)
            ?.groupValues
            ?.firstOrNull { it.contains("http") }
            ?: Regex("""<!--dle_audio_begin:(.*?)$""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE))
                .find(html)
                ?.groupValues
                ?.getOrNull(1)

        val fromBlock = block
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.mapNotNull { part ->
                val idx = part.lastIndexOf('|')
                if (idx <= 0 || idx >= part.lastIndex) return@mapNotNull null
                val url = part.substring(0, idx).trim()
                val name = part.substring(idx + 1).trim()
                if (!url.startsWith("http")) return@mapNotNull null
                AudioTrack(
                    title = name.ifBlank { bookTitle },
                    url = url,
                )
            }
            .orEmpty()

        if (fromBlock.isNotEmpty()) return fromBlock

        val doc = Jsoup.parse(html, baseUrl)
        return doc.select("[data-url][data-title]").mapNotNull { el ->
            val url = el.attr("data-url").trim()
            if (!url.startsWith("http")) return@mapNotNull null
            val title = el.attr("data-title").trim().ifBlank { bookTitle }
            AudioTrack(title = title, url = url)
        }
    }

    private fun cleanDescription(raw: String): String {
        var text = raw
        text = text.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
        text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
        text = text.replace(Regex("<[^>]+>"), " ")
        text = text
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&amp;", "&")
            .replace("&laquo;", "?")
            .replace("&raquo;", "?")
            .replace("&nbsp;", " ")
        return text
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .trim()
    }

    private fun splitTitleAuthor(title: String): Pair<String, String?> {
        val parts = title.split(" / ")
        if (parts.size < 2) return title to null
        val author = parts.last().trim().toNullIfBlank()
        val clean = parts.dropLast(1).joinToString(" / ").trim().ifBlank { title }
        return if (author != null && author.length <= 60) clean to author else title to null
    }

    private fun extractSeriesIndex(text: String): Int? {
        val match = Regex("""(?:?????|???|?????|??????)\s*(\d+)""", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("""/\s*(?:?????|???|?????)?\s*(\d+)\s*$""", RegexOption.IGNORE_CASE).find(text)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun isBookUrl(href: String): Boolean {
        val clean = href.substringBefore('#').substringBefore('?')
        return clean.startsWith(baseUrl) &&
            clean.contains("/kniga_audio_") &&
            clean.endsWith(".html")
    }

    private fun normalizeCategoryUrl(href: String): String? {
        val clean = href.substringBefore('#').substringBefore('?').trimEnd('/')
        if (!clean.startsWith(baseUrl)) return null
        val path = clean.removePrefix(baseUrl)
        if (!Regex("""^/kniga_audio_[a-z0-9_]+$""", RegexOption.IGNORE_CASE).matches(path)) return null
        return clean
    }

    private fun pageUrl(url: String, page: Int): String {
        if (page <= 1) return url
        val clean = url.substringBefore('#')
        if (clean.contains("search_start=")) {
            return clean.replace(Regex("""([?&]search_start=)\d+"""), "$1$page")
        }
        if (clean.contains("do=search")) {
            val sep = if (clean.contains('?')) "&" else "?"
            return "$clean${sep}search_start=$page"
        }
        val base = clean.trimEnd('/')
        return "$base/page/$page/"
    }
}
