package com.yourapp.audiobook.ui.components

import com.yourapp.audiobook.source.api.Book
import org.junit.Assert.assertEquals
import org.junit.Test

class BookSearchQueryTest {

    private fun book(title: String) = Book(
        sourceId = "test",
        id = "1",
        title = title,
        url = "https://example.com/book",
    )

    @Test
    fun `strips year and format tags`() {
        assertEquals("Арбитр", bookSearchQuery(book("Арбитр (2025) МР3")))
    }

    @Test
    fun `strips book count and year range`() {
        assertEquals(
            "Паргоронские байки",
            bookSearchQuery(book("Паргоронские байки [6 книг] (2023-2025) МР3")),
        )
    }

    @Test
    fun `keeps meaningful parentheses`() {
        assertEquals(
            "The Hades Factor / Фактор Аида (ENG)",
            bookSearchQuery(book("The Hades Factor / Фактор Аида (ENG)")),
        )
    }

    @Test
    fun `keeps title that is only a year`() {
        assertEquals("1984", bookSearchQuery(book("1984")))
    }

    @Test
    fun `falls back to original title when nothing remains`() {
        assertEquals("(2025) МР3", bookSearchQuery(book("(2025) МР3")))
    }
}
