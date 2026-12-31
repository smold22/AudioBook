package com.yourapp.audiobook.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.source.api.isPreviewCard
import com.yourapp.audiobook.ui.config.uiMetrics
import com.yourapp.audiobook.ui.isTvMode
import com.yourapp.audiobook.ui.rememberAppImageLoader
import com.yourapp.audiobook.ui.seasonal.seasonalCardDecor
import com.yourapp.audiobook.ui.tvFocus

private val CoverPlaceholder = ColorPainter(Color(0xFFE8E6E3))
private val CoverError = ColorPainter(Color(0xFFD2CFCC))

@Composable
internal fun sourceName(book: Book): String? =
    (LocalContext.current.applicationContext as? AudioBookApplication)
        ?.sourceRegistry?.get(book.sourceId)?.name

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookCard(book: Book, onClick: () -> Unit) {
    val imageLoader = rememberAppImageLoader()
    val tvMode = isTvMode
    val metrics = uiMetrics()
    var contextBook by remember { mutableStateOf<Book?>(null) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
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
            .padding(
                horizontal = metrics.listRowHorizontalPadding,
                vertical = metrics.listRowVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = book.coverUrl,
            contentDescription = book.title,
            placeholder = CoverPlaceholder,
            error = CoverError,
            imageLoader = imageLoader,
            modifier = Modifier
                .size(width = metrics.listCoverWidth, height = metrics.listCoverHeight)
                .clip(RoundedCornerShape(8.dp))
                .seasonalCardDecor(book.id.hashCode()),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(metrics.listTextGap))
        Column(Modifier.weight(1f)) {
            book.seriesTitle?.let { series ->
                Text(
                    text = series + (book.seriesIndex?.let { " · Книга $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PreviewMark(book)
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            book.genre?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            sourceName(book)?.let {
                Text(
                    text = "Источник: $it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            book.author?.let {
                Text(
                    text = "Автор: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            book.reader?.let {
                Text(
                    text = "Читает: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            book.durationText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (!tvMode) {
        BookContextMenu(contextBook) { contextBook = null }
    }
}

/** Метка демо отображается, даже если фильтр выключен. */
@Composable
fun PreviewMark(book: Book) {
    if (!book.isPreviewCard()) return
    Text(
        text = "Ознакомительный фрагмент",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.error,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}