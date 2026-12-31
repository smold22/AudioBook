package com.yourapp.audiobook.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.data.UserLibraryCollection
import com.yourapp.audiobook.download.DownloadService
import com.yourapp.audiobook.download.DownloadStatus
import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.ui.components.BookSectionRow
import com.yourapp.audiobook.ui.components.DownloadButton
import com.yourapp.audiobook.ui.components.rememberDownloadStarter
import com.yourapp.audiobook.ui.components.rememberTrackDownloadStarter
import com.yourapp.audiobook.ui.config.uiMetrics
import com.yourapp.audiobook.ui.seasonal.seasonalButtonDecor
import com.yourapp.audiobook.ui.seasonal.seasonalCardDecor
import com.yourapp.audiobook.ui.theme.nowPlayingColor
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val MAX_DESCRIPTION_WORDS = 10

class BookViewModelFactory(
    private val app: AudioBookApplication,
    private val bookKey: String,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        BookViewModel(app, bookKey) as T
}

@Composable
fun BookScreen(bookKey: String, navController: NavHostController) {
    val app = LocalContext.current.applicationContext as AudioBookApplication
    val viewModel: BookViewModel = viewModel(
        key = bookKey,
        factory = BookViewModelFactory(app, bookKey),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tvMode = isTvMode
    val scope = rememberCoroutineScope()
    val cachedBook = remember(bookKey) { app.bookCache.get(bookKey) }
    val openEffectSetting by remember {
        app.settingsStore.bookOpenEffect.map<Boolean, Boolean?> { it }
    }.collectAsStateWithLifecycle(initialValue = null)
    var openEffectDone by rememberSaveable(bookKey) { mutableStateOf(false) }
    val favoriteKeys by app.favoritesStore.favoriteKeys.collectAsStateWithLifecycle(initialValue = emptySet())
    val isFavorite = bookKey in favoriteKeys
    val watchlistKeys by app.watchlistStore.watchlistKeys.collectAsStateWithLifecycle(initialValue = emptySet())
    val isInWatchlist = bookKey in watchlistKeys
    val downloadStates by app.downloadManager.states.collectAsStateWithLifecycle()
    val downloadedKeys by app.downloadManager.downloadedKeys.collectAsStateWithLifecycle()
    val downloadedTracks by app.downloadManager.downloadedTracks.collectAsStateWithLifecycle()
    val finishedKeys by app.libraryStore.finishedKeys.collectAsStateWithLifecycle(initialValue = emptySet())
    val isFinished = bookKey in finishedKeys
    val updatesState by app.libraryUpdatesStore.state.collectAsStateWithLifecycle(
        initialValue = com.yourapp.audiobook.data.LibraryUpdatesState(),
    )
    val collections by app.libraryStore.collections.collectAsStateWithLifecycle(initialValue = emptyList())
    val collectionIdsWithBook = remember(collections, bookKey) {
        collections.filter { c -> c.books.any { "${it.sourceId}:${it.id}" == bookKey } }.map { it.id }.toSet()
    }
    val startDownload = rememberDownloadStarter(app, bookKey)
    val startTrackDownload = rememberTrackDownloadStarter(app, bookKey)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {

        when {
        state.error != null && state.details == null -> {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                Button(onClick = { viewModel.load() }, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Повторить")
                }
            }
        }

        state.details == null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        else -> {
            val details = state.details ?: return@Box
            val screenBook = state.book ?: details.book
            LazyColumn(
                contentPadding = PaddingValues(top = GlassHeaderHeight + 4.dp, bottom = GlassBottomClearance),
                modifier = Modifier.fillMaxSize(),
            ) {
                // На TV страница начинается сразу с серии и глав: обложка, название
                // и описание занимают пол-экрана, а пролистывать их с пульта неудобно.
                if (!tvMode) {
                    item { BookHeader(
                        state = state,
                        fallbackTitle = details.book.title,
                        onAuthorClick = { author ->
                            navController.navigate("person/${Uri.encode(author)}?mode=author")
                        },
                        onReaderClick = { reader ->
                            navController.navigate("person/${Uri.encode(reader)}?mode=reader")
                        },
                    ) }
                }
                if (!tvMode) {
                    item(key = "similar") {
                        BookSectionRow(
                            title = "Похожие книги",
                            books = state.similarBooks.take(8),
                            onBookClick = { book ->
                                app.bookCache.put(book)
                                navController.navigate("book/${Uri.encode("${book.sourceId}:${book.id}")}")
                            },
                            onShowAll = { navController.navigate("similar/${Uri.encode(bookKey)}") },
                            showAllLabel = "Ещё",
                            loading = state.similarLoading,
                            emptyHint = "Не найдено похожих книг",
                        )
                    }
                }
                val series = screenBook.seriesTitle
                val seriesUrl = screenBook.seriesUrl
                if (series != null && seriesUrl != null) {
                    item(key = "seriesTitle") {
                        Text(
                            text = "Серия: $series",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    navController.navigate(
                                        "series/${Uri.encode(app.bookCache.keyOf(screenBook))}?url=${Uri.encode(seriesUrl)}&title=${Uri.encode(series)}",
                                    )
                                }
                                .tvFocus()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                item(key = "libraryActions") {
                    LibraryActions(
                        book = screenBook,
                        details = details,
                        seriesTitle = series,
                        seriesUrl = seriesUrl,
                        isFinished = isFinished,
                        updatesState = updatesState,
                        collections = collections,
                        collectionIdsWithBook = collectionIdsWithBook,
                        onToggleFinished = {
                            val b = state.book ?: details.book
                            scope.launch { app.libraryStore.toggleFinished(b) }
                        },
                        onToggleSeries = {
                            val b = state.book ?: details.book
                            val su = b.seriesUrl ?: return@LibraryActions
                            val st = b.seriesTitle ?: series ?: "Серия"
                            val seed = (state.details?.seriesBooks.orEmpty() + b).map { "${it.sourceId}:${it.id}" }.toSet()
                            scope.launch { app.libraryUpdatesStore.toggleSeries(b.sourceId, su, st, seed) }
                        },
                        onToggleAuthor = {
                            val author = (state.book ?: details.book).author ?: return@LibraryActions
                            scope.launch { app.libraryUpdatesStore.toggleAuthor(author, "author") }
                        },
                        onToggleReader = {
                            val reader = (state.book ?: details.book).reader ?: return@LibraryActions
                            scope.launch { app.libraryUpdatesStore.toggleAuthor(reader, "reader") }
                        },
                        onToggleBookUpdates = {
                            val b = state.book ?: details.book
                            scope.launch { app.libraryUpdatesStore.toggleBook(b, details.tracks.size) }
                        },
                        onSetBookInCollection = { collectionId, inCollection ->
                            val b = state.book ?: details.book
                            scope.launch {
                                if (inCollection) {
                                    app.libraryStore.addBookToCollection(collectionId, b)
                                } else {
                                    app.libraryStore.removeBookFromCollection(collectionId, "${b.sourceId}:${b.id}")
                                }
                            }
                        },
                    )
                }
                if (details.tracks.isNotEmpty()) {
                    state.progress?.let { progress ->
                        item {
                            Button(
                                onClick = { viewModel.continuePlayback() },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .seasonalButtonDecor(),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Text(
                                    "Продолжить с главы ${progress.trackIndex + 1} — ${formatMs(progress.positionMs)}",
                                )
                            }
                        }
                    }
                }
                item {
                    Text(
                        if (details.tracks.isEmpty() && details.torrentUrl != null && downloadsAvailable) {
                            "Скачать и слушать"
                        } else {
                            "Главы (${details.tracks.size})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                if (details.tracks.isEmpty()) {
                    item {
                        if (details.torrentUrl != null && !downloadsAvailable) {
                            Text(
                                "Скачивание книг недоступно в ТВ-интерфейсе",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        } else if (details.torrentUrl != null) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    "Книга распространяется через торрент. После завершения загрузки книга станет доступна для прослушивания.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(12.dp))
                                val state = downloadStates[bookKey]
                                val downloaded = bookKey in downloadedKeys
                                Button(
                                    onClick = startDownload,
                                    enabled = !downloaded && state?.status != DownloadStatus.DOWNLOADING,
                                    // На планшете не растягиваем кнопку на всю ширину:
                                    // на узком экране она по-прежнему занимает весь ряд.
                                    modifier = Modifier
                                        .widthIn(max = 420.dp)
                                        .fillMaxWidth()
                                        .seasonalButtonDecor(),
                                ) {
                                    when {
                                        downloaded -> Text("Книга скачана")
                                        state?.status == DownloadStatus.DOWNLOADING -> {
                                            CircularProgressIndicator(
                                                progress = { (state?.percent ?: 0) / 100f },
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Text("Скачивание ${state?.percent ?: 0}%")
                                        }
                                        state?.status == DownloadStatus.ERROR -> Text("Повторить скачивание")
                                        else -> Text("Скачать и слушать")
                                    }
                                }
                            }
                        } else {
                            Text(
                                "Треки недоступны: книга удалена или доступен только ознакомительный фрагмент",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                itemsIndexed(details.tracks, key = { index, track -> "${track.url}#$index" }) { index, track ->
                    val downloadState = downloadStates[bookKey]
                    TrackRow(
                        track = track,
                        index = index,
                        isCurrent = index == state.currentTrackIndex,
                        onClick = { viewModel.playTrack(index) },
                        downloaded = bookKey in downloadedKeys ||
                            DownloadService.trackFileName(index, track) in downloadedTracks[bookKey].orEmpty(),
                        downloading = downloadState?.status == DownloadStatus.DOWNLOADING &&
                            downloadState.trackIndex == index,
                        downloadEnabled = downloadStates[bookKey]?.status != DownloadStatus.DOWNLOADING,
                        onDownload = { startTrackDownload(index) },
                    )
                }
            }
        }
    }
        }
        GlassHeader(
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Книга", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.width(4.dp))
                state.book?.let { book ->
                    IconButton(onClick = { scope.launch { app.favoritesStore.toggle(book) } }) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "В избранное",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { scope.launch { app.watchlistStore.toggle(book) } }) {
                        Icon(
                            imageVector = if (isInWatchlist) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = "В список",
                            tint = if (isInWatchlist) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { scope.launch { app.libraryStore.toggleFinished(book) } }) {
                        Icon(
                            imageVector = if (isFinished) Icons.Filled.CheckCircle else Icons.Filled.Check,
                            contentDescription = if (isFinished) "Убрать из прочитанных" else "Отметить прочитанным",
                            tint = if (isFinished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (downloadsAvailable) {
                        DownloadButton(app, bookKey)
                    }
                }
            }
        }
        if (!openEffectDone && openEffectSetting == true) {
            val overlayBook = state.book ?: cachedBook
            BookOpenOverlay(
                coverUrl = overlayBook?.coverUrl,
                title = overlayBook?.title.orEmpty(),
                onFinished = { openEffectDone = true },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun BookHeader(
    state: BookScreenState,
    fallbackTitle: String,
    onAuthorClick: (String) -> Unit,
    onReaderClick: (String) -> Unit,
) {
    val book = state.book
    val imageLoader = rememberAppImageLoader()
    val metrics = uiMetrics()
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = book?.coverUrl,
                contentDescription = book?.title,
                imageLoader = imageLoader,
                modifier = Modifier
                    .size(
                        width = metrics.bookHeaderCoverWidth,
                        height = metrics.bookHeaderCoverHeight,
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .seasonalCardDecor((book?.id ?: fallbackTitle).hashCode()),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                book?.seriesTitle?.let { series ->
                    Text(
                        text = series + (book.seriesIndex?.let { " · Книга $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = book?.title ?: fallbackTitle,
                    style = MaterialTheme.typography.headlineSmall,
                )
                book?.genre?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                book?.author?.let { author ->
                    Text(
                        text = "Автор: $author",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onAuthorClick(author) }.tvFocus(),
                    )
                }
                book?.reader?.let { reader ->
                    Text(
                        text = "Читает: $reader",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onReaderClick(reader) }.tvFocus(),
                    )
                }
                book?.durationText?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        state.details?.description?.let { description ->
            Spacer(Modifier.height(16.dp))
            val words = description.split(Regex("\\s+")).filter { it.isNotBlank() }
            val truncated = !isTvMode && words.size > MAX_DESCRIPTION_WORDS
            val collapsed = truncated && !descriptionExpanded
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = if (collapsed) words.take(MAX_DESCRIPTION_WORDS).joinToString(" ") + "…" else description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (truncated) {
                    Text(
                        text = if (descriptionExpanded) "Свернуть" else "Ещё",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable { descriptionExpanded = !descriptionExpanded }
                            .tvFocus(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryActions(
    book: com.yourapp.audiobook.source.api.Book,
    details: com.yourapp.audiobook.source.api.BookDetails,
    seriesTitle: String?,
    seriesUrl: String?,
    isFinished: Boolean,
    updatesState: com.yourapp.audiobook.data.LibraryUpdatesState,
    collections: List<UserLibraryCollection>,
    collectionIdsWithBook: Set<String>,
    onToggleFinished: () -> Unit,
    onToggleSeries: () -> Unit,
    onToggleAuthor: () -> Unit,
    onToggleReader: () -> Unit,
    onToggleBookUpdates: () -> Unit,
    onSetBookInCollection: (collectionId: String, inCollection: Boolean) -> Unit,
) {
    val bookKey = "${book.sourceId}:${book.id}"
    val seriesFollowed = seriesUrl != null && updatesState.series.any {
        it.sourceId == book.sourceId && it.seriesUrl == seriesUrl
    }
    val authorFollowed = book.author?.let { name ->
        updatesState.authors.any { it.name.equals(name, ignoreCase = true) && it.mode == "author" }
    } == true
    val readerFollowed = book.reader?.let { name ->
        updatesState.authors.any { it.name.equals(name, ignoreCase = true) && it.mode == "reader" }
    } == true
    val bookFollowed = updatesState.books.any { it.bookKey == bookKey }
    var showCollectionsDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            "Библиотека и обновления",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier
                .padding(top = 8.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = isFinished,
                onClick = onToggleFinished,
                label = { Text(if (isFinished) "Прочитано" else "В прочитанные") },
            )
            FilterChip(
                selected = collectionIdsWithBook.isNotEmpty(),
                onClick = { showCollectionsDialog = true },
                label = {
                    val label = when {
                        collections.isEmpty() -> "В мои библиотеки"
                        collectionIdsWithBook.isEmpty() -> "В мои библиотеки"
                        collectionIdsWithBook.size == 1 -> "В библиотеке (1)"
                        else -> "В библиотеках (${collectionIdsWithBook.size})"
                    }
                    Text(label)
                },
            )
            if (!seriesUrl.isNullOrBlank()) {
                FilterChip(
                    selected = seriesFollowed,
                    onClick = onToggleSeries,
                    label = { Text(if (seriesFollowed) "Серия: слежу" else "Следить за серией") },
                )
            }
            if (!book.author.isNullOrBlank()) {
                FilterChip(
                    selected = authorFollowed,
                    onClick = onToggleAuthor,
                    label = { Text(if (authorFollowed) "Автор: слежу" else "Следить за автором") },
                )
            }
            if (!book.reader.isNullOrBlank()) {
                FilterChip(
                    selected = readerFollowed,
                    onClick = onToggleReader,
                    label = { Text(if (readerFollowed) "Чтец: слежу" else "Следить за чтецом") },
                )
            }
            if (details.tracks.isNotEmpty()) {
                FilterChip(
                    selected = bookFollowed,
                    onClick = onToggleBookUpdates,
                    label = { Text(if (bookFollowed) "Главы: слежу" else "Следить за главами") },
                )
            }
        }
        Text(
            "Обновления проверяются в «Библиотеке» → «Обновления». Свои библиотеки (вкладки) создаются в «Библиотеке».",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }

    if (showCollectionsDialog) {
        AlertDialog(
            onDismissRequest = { showCollectionsDialog = false },
            title = { Text("Мои библиотеки") },
            text = {
                if (collections.isEmpty()) {
                    Text("У вас пока нет своих библиотек. Создайте вкладку в «Библиотеке» (кнопка «Новая»).")
                } else {
                    Column {
                        collections.forEach { collection ->
                            val inCollection = collection.id in collectionIdsWithBook
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSetBookInCollection(collection.id, !inCollection) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = inCollection,
                                    onCheckedChange = { checked ->
                                        onSetBookInCollection(collection.id, checked)
                                    },
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = collection.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCollectionsDialog = false }) { Text("Готово") }
            },
        )
    }
}

@Composable
private fun TrackRow(
    track: AudioTrack,
    index: Int,
    isCurrent: Boolean,
    onClick: () -> Unit,
    downloaded: Boolean,
    downloading: Boolean,
    downloadEnabled: Boolean,
    onDownload: () -> Unit,
) {
    val currentColor = if (isCurrent) nowPlayingColor() else MaterialTheme.colorScheme.onSurfaceVariant
    val metrics = uiMetrics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .tvFocus()
            .padding(
                horizontal = metrics.trackHorizontalPadding,
                vertical = metrics.trackVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = (index + 1).toString(),
            style = MaterialTheme.typography.labelLarge,
            color = if (isCurrent) currentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) currentColor else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            track.durationSeconds?.let { duration ->
                Text(
                    text = formatSeconds(duration),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (downloadsAvailable) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                when {
                    downloading -> CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    downloaded -> Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Трек скачан",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    else -> IconButton(onClick = onDownload, enabled = downloadEnabled) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "Скачать трек",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
