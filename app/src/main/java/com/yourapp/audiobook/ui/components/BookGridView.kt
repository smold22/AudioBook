package com.yourapp.audiobook.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.PreviewEvidence
import com.yourapp.audiobook.ui.config.uiMetrics
import com.yourapp.audiobook.ui.isGridView
import com.yourapp.audiobook.ui.isTvMode
import com.yourapp.audiobook.ui.rememberAppImageLoader
import com.yourapp.audiobook.ui.seasonal.seasonalCardDecor
import com.yourapp.audiobook.ui.tvFocus

/**
 * Выводит список книг в ленивом контейнере списком или сеткой
 * (в [spanCount] столбцов в режиме сетки)
 * в зависимости от настройки «Вид».
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.bookItems(
    books: List<Book>,
    viewMode: String,
    spanCount: Int,
    onBookClick: (Book) -> Unit,
    key: (Book) -> Any = { "${it.sourceId}:${it.id}" },
    action: (@Composable (Book) -> Unit)? = null,
) {
    val uniqueBooks = books.distinctBy { key(it) }
    if (isGridView(viewMode)) {
        val rows = uniqueBooks.chunked(spanCount)
        rows.forEachIndexed { rowIndex, row ->
            item(key = "grid-row-" + row.joinToString("|") { key(it).toString() }) {
                BookGridRow(
                    books = row,
                    spanCount = spanCount,
                    prefetchBooks = uniqueBooks.drop((rowIndex + 1) * spanCount).take(PREFETCH_COUNT),
                    onBookClick = onBookClick,
                    action = action,
                )
            }
        }
    } else {
        items(uniqueBooks, key = key) { book ->
            if (action != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        BookCard(book = book, onClick = { onBookClick(book) })
                    }
                    action(book)
                }
            } else {
                BookCard(book = book, onClick = { onBookClick(book) })
            }
        }
    }
}

@Composable
private fun BookGridRow(
    books: List<Book>,
    spanCount: Int,
    prefetchBooks: List<Book>,
    onBookClick: (Book) -> Unit,
    action: (@Composable (Book) -> Unit)? = null,
) {
    val context = LocalPlatformContext.current
    val imageLoader = rememberAppImageLoader()
    val metrics = uiMetrics()
    val prefetchUrls = remember(prefetchBooks) {
        prefetchBooks.mapNotNull { it.coverUrl }.joinToString("\u0001")
    }
    LaunchedEffect(prefetchUrls) {
        prefetchUrls.split('\u0001').filter { it.isNotEmpty() }.forEach { url ->
            imageLoader.enqueue(ImageRequest.Builder(context).data(url).build())
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.gridHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(metrics.gridSpacing),
    ) {
        books.forEach { book ->
            BookGridItem(
                book = book,
                onClick = { onBookClick(book) },
                modifier = Modifier.weight(1f),
            ) {
                action?.invoke(book)
            }
        }
        // Добиваем неполный последний ряд пустыми ячейками, чтобы книги
        // сохраняли ширину колонки и не растягивались на весь экран.
        repeat((spanCount - books.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridItem(
    book: Book,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val imageLoader = rememberAppImageLoader()
    val tvMode = isTvMode
    val metrics = uiMetrics()
    var contextBook by remember { mutableStateOf<Book?>(null) }
    Column(
        modifier = modifier
            .then(
                if (tvMode) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClickLabel = "Действия книги",
                        onLongClick = { contextBook = book },
                    )
                },
            )
            .tvFocus()
            .padding(bottom = metrics.gridItemBottomPadding),
    ) {
        Box {
            AsyncImage(
                model = book.coverUrl,
                contentDescription = book.title,
                placeholder = CoverPlaceholder,
                error = CoverError,
                imageLoader = imageLoader,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(11f / 15f)
                    .clip(RoundedCornerShape(8.dp))
                    .seasonalCardDecor(book.id.hashCode()),
                contentScale = ContentScale.Crop,
            )
            if (action != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
                ) {
                    action()
                }
            }
        }
        book.genre?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        PreviewMark(book)
        book.author?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        sourceName(book)?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (!tvMode) {
        BookContextMenu(contextBook) { contextBook = null }
    }
}

private const val PREFETCH_COUNT = 4

private val CoverPlaceholder = ColorPainter(Color(0xFFE8E6E3))
private val CoverError = ColorPainter(Color(0xFFD2CFCC))