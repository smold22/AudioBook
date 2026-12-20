package com.yourapp.audiobook.ui.components

import com.yourapp.audiobook.source.api.Book

/** Пометки в названиях, которые мешают искать книгу на других источниках. */
private val yearInParentheses = Regex("""\(\s*[^)]*\b(?:19|20)\d{2}\b[^)]*\)""")
private val bookCountInBrackets = Regex("""\[[^]]*книг[^]]*]""", RegexOption.IGNORE_CASE)
private val formatToken = Regex(
    """(?<![\p{L}\p{N}])(?:[MМ][PР]3|M4B|FLAC|AAC|OGG|WAV|Lossless)(?![\p{L}\p{N}])""",
    RegexOption.IGNORE_CASE,
)
private val extraSpaces = Regex("""\s+""")

/**
 * Запрос для поиска книги на всех источниках. Из названия убираются годы,
 * количество книг и пометки формата: «Арбитр (2025) МР3» → «Арбитр»,
 * иначе поиск на других серверах почти ничего не находит.
 */
internal fun bookSearchQuery(book: Book): String {
    val cleaned = book.title
        .replace(yearInParentheses, " ")
        .replace(bookCountInBrackets, " ")
        .replace(formatToken, " ")
        .replace(extraSpaces, " ")
        .trim()
        .trim(' ', ',', '.', ';', ':', '-', '—', '/')
    return cleaned.ifBlank { book.title.trim() }
}
