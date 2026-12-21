package com.yourapp.audiobook.data

import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.PreviewEvidence
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewFilterTest {

    private fun book(title: String, evidence: PreviewEvidence? = null) = Book(
        sourceId = "test",
        id = title,
        title = title,
        url = "https://example.com/$title",
        previewEvidence = evidence,
    )

    @Test
    fun hidesExplicitPreviewAndDemoOnly() {
        val preview = book(" preview", PreviewEvidence(sourceMarkedPreview = true))
        val demoOnly = book("demo", PreviewEvidence(trackPreview = listOf(true, true)))
        val normal = book("normal")

        assertEquals(listOf(normal), filterPreviews(listOf(preview, demoOnly, normal), true))
    }

    @Test
    fun keepsMixedAndUnknownPreviews() {
        val mixed = book(
            "mixed",
            PreviewEvidence(trackPreview = listOf(true, false)),
        )
        val unknown = book("unknown", PreviewEvidence(trackPreview = listOf(null, null)))

        assertEquals(listOf(mixed, unknown), filterPreviews(listOf(mixed, unknown), true))
    }

    @Test
    fun filterDisabledKeepsEverything() {
        val preview = book("preview", PreviewEvidence(sourceMarkedPreview = true))

        assertEquals(listOf(preview), filterPreviews(listOf(preview), false))
    }

    @Test
    fun hidesByTitleMarkWithoutEvidence() {
        val preview = book("Ознакомительный фрагмент: Книга")
        val normal = book("Обычная книга")

        assertEquals(listOf(normal), filterPreviews(listOf(preview, normal), true))
    }

    @Test
    fun filtersDemoTracksInsideBook() {
        val tracks = listOf(
            AudioTrack("demo", "https://example.com/demo.mp3", isPreview = true),
            AudioTrack("full", "https://example.com/full.mp3", isPreview = false),
            AudioTrack("unknown", "https://example.com/unknown.mp3"),
        )

        assertEquals(listOf(tracks[1], tracks[2]), filterPreviewTracks(tracks, true))
        assertEquals(tracks, filterPreviewTracks(tracks, false))
    }
}
