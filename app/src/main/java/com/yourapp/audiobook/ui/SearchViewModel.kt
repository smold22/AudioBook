package com.yourapp.audiobook.ui

import android.app.Application
import com.yourapp.audiobook.source.api.Book

class SearchViewModel(app: Application) : BookListViewModel(app) {

    private var query: String = ""
    /** Выбранные источники; `null` — все доступные. */
    private var sourceIds: Set<String>? = null
    private var exactSearch = false
    private var searchByTitle = true
    private var searchByAuthor = true
    private var searchByReader = true

    fun search(newQuery: String) {
        query = newQuery.trim()
        refresh()
    }

    /** Ограничивает поиск выбранными источниками; `null` — искать везде. */
    fun setSources(newSourceIds: Set<String>?) {
        if (sourceIds == newSourceIds) return
        sourceIds = newSourceIds
        refresh()
    }

    /** Точный поиск: искать целое слово или словосочетание как есть. */
    fun setExactSearch(enabled: Boolean) {
        if (exactSearch == enabled) return
        exactSearch = enabled
        refresh()
    }

    /** Поля, по которым фильтровать результаты: название, автор и/или чтец. */
    fun setSearchFields(byTitle: Boolean, byAuthor: Boolean, byReader: Boolean) {
        if (searchByTitle == byTitle && searchByAuthor == byAuthor && searchByReader == byReader) return
        searchByTitle = byTitle
        searchByAuthor = byAuthor
        searchByReader = byReader
        refresh()
    }

    override suspend fun currentSourceId(): String? = sourceIds?.singleOrNull()

    override suspend fun loadPage(page: Int): List<Book> {
        if (query.isBlank()) return emptyList()
        val allowed = sourceIds
        if (allowed != null && allowed.isEmpty()) return emptyList()
        val results = appContext.searchAll(query, page, allowed)
        return results.filter(::matchesQuery)
    }

    /**
     * Фильтр по запросу.
     *
     * В обычном режиме (все поля включены, не точный поиск) доверяем результатам источника:
     * источник мог найти книгу по описанию/тегам/другому формату имени автора.
     * Фильтрация применяется только для точного поиска или когда пользователь
     * ограничил поля (название/автор/чтец).
     */
    private fun matchesQuery(book: Book): Boolean {
        if (query.isBlank()) return true
        if (exactSearch) return matchesExact(book)
        val allFields = searchByTitle && searchByAuthor && searchByReader
        if (allFields) return true
        val words = query.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
        if (words.isEmpty()) return true
        val haystack = bookHaystack(book)
        return words.all { haystack.contains(it) }
    }

    /**
     * Точное совпадение: запрос встречается как целое слово (если одно слово)
     * или как точное словосочетание в названии или авторе.
     */
    private fun matchesExact(book: Book): Boolean {
        val q = query.lowercase()
        val pattern = Regex("(?<![а-яёa-z0-9])" + Regex.escape(q) + "(?![а-яёa-z0-9])")
        return pattern.containsMatchIn(bookHaystack(book))
    }

    private fun bookHaystack(book: Book): String = buildString {
        val searchTitle = searchByTitle || (!searchByAuthor && !searchByReader)
        if (searchTitle) append(book.title.lowercase())
        if (searchByAuthor) book.author?.let { append(' ').append(it.lowercase()) }
        if (searchByReader) book.reader?.let { append(' ').append(it.lowercase()) }
    }
}
