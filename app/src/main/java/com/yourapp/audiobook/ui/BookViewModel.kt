package com.yourapp.audiobook.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.data.AuthorGender
import com.yourapp.audiobook.data.TrackPosition
import com.yourapp.audiobook.data.filterPreviewTracks
import com.yourapp.audiobook.data.filterPreviews

import com.yourapp.audiobook.player.PlaybackService
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.BookDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BookScreenState(
    val book: Book? = null,
    val details: BookDetails? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val progress: TrackPosition? = null,
    val currentTrackIndex: Int? = null,
    val seriesBooks: List<Book> = emptyList(),
    val similarBooks: List<Book> = emptyList(),
    val similarLoading: Boolean = false,
)

class BookViewModel(app: Application, private val bookKey: String) : AndroidViewModel(app) {

    private val appContext = app as AudioBookApplication

    private fun bookKey(book: Book): String = "${book.sourceId}:${book.id}"

    private val _state = MutableStateFlow(BookScreenState())
    val state: StateFlow<BookScreenState> = _state.asStateFlow()

    init {
        val cached = appContext.bookCache.get(bookKey)
        _state.update { it.copy(book = cached) }
        load()
        viewModelScope.launch {
            while (true) {
                delay(1000)
                updateLiveProgress()
            }
        }
    }

    private fun updateLiveProgress() {
        val book = _state.value.book ?: return
        val controller = appContext.playerController
        val nowPlaying = controller.nowPlaying.value ?: return
        if (bookKey(nowPlaying.book) != bookKey) return
        val position = controller.player.currentPosition.coerceAtLeast(0L)
        val track = controller.player.currentMediaItemIndex
        if (position <= 0 && !controller.player.isPlaying) return
        val trackId = nowPlaying.tracks.getOrNull(track)?.url
        _state.update {
            it.copy(progress = TrackPosition(track, position, trackId), currentTrackIndex = track)
        }
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val hideFemale = appContext.settingsStore.hideFemaleAuthors.first()
            val hidePreviews = appContext.settingsStore.hidePreviews.first()
            val offline = runCatching { appContext.downloadManager.offlineDetails(bookKey) }.getOrNull()
            if (offline != null) {
                val book = offline.book.copy(title = offline.book.title.ifBlank { _state.value.book?.title.orEmpty() })
                appContext.bookCache.put(book)
                val progress = appContext.progressStore.load(bookKey)
                val currentIndex = appContext.playerController.player.currentMediaItemIndex
                    .takeIf {
                        appContext.playerController.player.mediaItemCount > 0 &&
                            appContext.playerController.nowPlaying.value?.book?.id == book.id
                    }
                _state.update {
                    it.copy(
                        book = book,
                        details = offline,
                        loading = false,
                        progress = progress,
                        currentTrackIndex = currentIndex,
                        seriesBooks = filterPreviews(
                            AuthorGender.filterFemale(offline.seriesBooks, hideFemale),
                            hidePreviews,
                        ),
                    )
                }
                loadSimilar()
                return@launch
            }
            try {
                val sourceId = bookKey.substringBefore(":")
                val source = appContext.sourceRegistry.get(sourceId)
                val book = _state.value.book ?: source?.let { s ->
                    Book(
                        sourceId = s.id,
                        id = bookKey.substringAfter(":"),
                        title = "",
                        url = s.urlForId(bookKey.substringAfter(":")),
                    )
                }
                if (source == null || book == null) {
                    _state.update { it.copy(loading = false, error = "Источник не найден") }
                    return@launch
                }
                val details = source.getBookDetails(book.url)
                val merged = details.book.copy(
                    title = details.book.title.ifBlank { book.title },
                    coverUrl = details.book.coverUrl?.takeIf { it.isNotBlank() } ?: book.coverUrl,
                    genre = details.book.genre ?: book.genre,
                    author = details.book.author ?: book.author,
                    seriesTitle = details.book.seriesTitle ?: book.seriesTitle,
                    seriesIndex = details.book.seriesIndex ?: book.seriesIndex,
                    seriesUrl = details.book.seriesUrl ?: book.seriesUrl,
                )
                val visibleTracks = filterPreviewTracks(details.tracks, hidePreviews)
                val newDetails = details.copy(book = merged, tracks = visibleTracks)
                appContext.bookCache.put(merged)
                val seriesBooks = filterPreviews(
                    AuthorGender.filterFemale(
                        newDetails.seriesBooks.filterNot { it.url == merged.url }
                            .sortedWith(compareBy<Book> { it.seriesIndex == null }.thenBy { it.seriesIndex }),
                        hideFemale,
                    ),
                    hidePreviews,
                ).onEach { appContext.bookCache.put(it) }
                val progress = appContext.progressStore.load(bookKey)
                val currentIndex = appContext.playerController.player.currentMediaItemIndex
                    .takeIf { appContext.playerController.player.mediaItemCount > 0 && appContext.playerController.nowPlaying.value?.book?.id == merged.id }
                _state.update {
                    it.copy(
                        book = merged,
                        details = newDetails,
                        loading = false,
                        progress = progress,
                        currentTrackIndex = currentIndex,
                        seriesBooks = seriesBooks,
                    )
                }
                loadSimilar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "Ошибка загрузки"
                if (message.contains("удалена") || message.contains("фрагмент") || message.contains("правообладател")) {
                    appContext.deadBooksStore.markDead(bookKey)
                }
                _state.update { it.copy(loading = false, error = message) }
            }
        }
    }

    fun playTrack(index: Int, startPositionMs: Long = 0L) {
        val details = _state.value.details ?: return
        viewModelScope.launch {
            val trackNames = com.yourapp.audiobook.download.trackFileNames(details)
            // Качаем локальные файлы напрямую из хранилища: offlineTrackUris сам
            // вернёт null, если книги нет на устройстве (тогда пойдём по сети).
            val localUris = withContext(kotlinx.coroutines.Dispatchers.IO) {
                appContext.downloadManager.offlineTrackUris(bookKey, trackNames)
            }
            appContext.playerController.play(details, index, startPositionMs, localUris)
            ContextCompat.startForegroundService(
                getApplication(),
                Intent(getApplication(), PlaybackService::class.java),
            )
        }
    }

    fun continuePlayback() {
        val progress = _state.value.progress ?: return
        val tracks = _state.value.details?.tracks ?: return
        val index = progress.trackId?.let { id -> tracks.indexOfFirst { it.url == id } }
            ?.takeIf { it >= 0 }
            ?: progress.trackIndex
        if (index !in tracks.indices) return
        playTrack(index, progress.positionMs)
    }

    /** Подбирает похожие книги из своих источников в фоне и кладёт в состояние. */
    private fun loadSimilar() {
        viewModelScope.launch {
            _state.update { it.copy(similarLoading = true) }
            try {
                val cached = appContext.similarBooks.similar(
                    bookKey,
                    _state.value.details?.description,
                )
                if (cached.isNullOrEmpty()) return@launch
                val hideFemale = appContext.settingsStore.hideFemaleAuthors.first()
                val hidePreviews = appContext.settingsStore.hidePreviews.first()
                _state.update {
                    it.copy(
                        similarBooks = filterPreviews(
                            AuthorGender.filterFemale(cached, hideFemale),
                            hidePreviews,
                        ),
                        similarLoading = false,
                    )
                }
            } finally {
                _state.update { it.copy(similarLoading = false) }
            }
        }
    }
}