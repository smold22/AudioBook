package com.yourapp.audiobook.ui.components

import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.yourapp.audiobook.R
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.ui.isTablet
import com.yourapp.audiobook.ui.seasonal.seasonalCardDecor

private val CreamText = Color(0xFFFFF8E1)

data class ShelfTile(
    val book: Book,
    val label: String? = null,
    val badgeCount: Int = 0,
    val onClick: () -> Unit = {},
)

/**
 * Премиальная книжная полка в стиле Apple iBooks.
 *
 * - Фон экрана задаётся снаружи (изображение + затемнение).
 * - Для каждой строки книг используется отдельная полка (9-patch с тенью).
 * - Книги (плоские обложки с объёмной тенью) стоят на верхней части полки.
 */
@Composable
fun IBooksShelf(
    books: List<Book>,
    onBookClick: (Book) -> Unit = {},
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    IBooksShelf(
        tiles = books.map { ShelfTile(book = it, onClick = { onBookClick(it) }) },
        modifier = modifier,
        contentPadding = contentPadding,
    )
}

@Composable
fun IBooksShelf(
    tiles: List<ShelfTile>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPadding = 16.dp
        val bookWidth = 100.dp
        val spacing = 16.dp
        val available = maxWidth - horizontalPadding * 2
        val columns = ((available + spacing) / (bookWidth + spacing)).toInt().coerceIn(2, 6)
        val rows = remember(tiles, columns) {
            if (tiles.isEmpty()) emptyList() else tiles.chunked(columns)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            items(rows) { rowTiles ->
                ShelfRow(
                    tiles = rowTiles,
                    horizontalPadding = horizontalPadding,
                    bookWidth = bookWidth,
                    spacing = spacing,
                )
            }
            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

/** Совместимая обёртка для существующих вызовов. */
@Composable
fun BookShelf(
    books: List<Book>,
    onBookClick: (Book) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    shelfRowHeight: Dp = 240.dp,
    minCellWidth: Dp = 150.dp,
) {
    IBooksShelf(
        books = books,
        onBookClick = onBookClick,
        modifier = modifier,
        contentPadding = contentPadding,
    )
}

@Composable
private fun ShelfRow(
    tiles: List<ShelfTile>,
    horizontalPadding: Dp,
    bookWidth: Dp,
    spacing: Dp,
) {
    val bookHeight = 160.dp
    val shelfHeight = 40.dp
    // На планшете полку опускаем чуть ниже, на телефоне оставляем исходную высоту.
    val shelfOffset = if (isTablet) 12.dp else 0.dp
    // Отступ снизу, чтобы книга стояла на доске полки, не «утопая» в ней
    val shelfContactPadding = 29.dp
    val rowBoxHeight = bookHeight + shelfContactPadding

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowBoxHeight),
        ) {
            NinePatchShelf(
                resId = R.drawable.book_shelf_divider,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(shelfHeight)
                    .offset(y = shelfOffset),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = horizontalPadding, end = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom,
            ) {
                tiles.forEach { tile ->
                    ShelfBook(
                        tile = tile,
                        width = bookWidth,
                        height = bookHeight,
                        bottomOffset = shelfContactPadding,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfBook(
    tile: ShelfTile,
    width: Dp,
    height: Dp,
    bottomOffset: Dp = 29.dp,
) {
    val book = tile.book
    val bookShape = RoundedCornerShape(4.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(targetValue = if (pressed) 0.97f else 1f, label = "bookPress")

    Column(
        modifier = Modifier
            .width(width)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Плоская обложка с объёмной тенью, опущена к полке
        Box(
            modifier = Modifier.padding(bottom = bottomOffset),
        ) {
            Box(
                modifier = Modifier
                    .size(width = width, height = height)
                    .shadow(
                        elevation = 8.dp,
                        shape = bookShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.25f),
                        spotColor = Color.Black.copy(alpha = 0.35f),
                    )
                    .clip(bookShape)
                    .background(Color(0xFF5D4037))
                    .seasonalCardDecor(book.id.hashCode())
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = tile.onClick,
                    ),
            ) {
                CoverPlaceholder(title = book.title, modifier = Modifier.matchParentSize())
                if (!book.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = book.coverUrl,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                if (!tile.label.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color(0x99000000))
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = tile.label,
                            color = CreamText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            lineHeight = 12.sp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (tile.badgeCount > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .background(Color(0xCC3E2723), RoundedCornerShape(10.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = tile.badgeCount.toString(),
                            color = CreamText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverPlaceholder(
    title: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(Color(0xFF6D4C41)),
        contentAlignment = Alignment.Center,
    ) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                modifier = Modifier.padding(8.dp),
                color = CreamText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 13.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Рисует 9-patch (или любой Drawable) через Canvas, сохраняя корректное
 * растяжение 9-patch. painterResource не поддерживает NinePatchDrawable и падает
 * с ClassCastException, поэтому используем системный Drawable напрямую.
 */
@Composable
private fun NinePatchShelf(
    @DrawableRes resId: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val drawable = remember(resId, context) {
        AppCompatResources.getDrawable(context, resId)?.mutate()?.constantState?.newDrawable()?.mutate()
            ?: AppCompatResources.getDrawable(context, resId)?.mutate()
    }
    Canvas(modifier = modifier) {
        val d = drawable ?: return@Canvas
        d.setBounds(0, 0, size.width.toInt().coerceAtLeast(0), size.height.toInt().coerceAtLeast(0))
        drawIntoCanvas { canvas ->
            d.draw(canvas.nativeCanvas)
        }
    }
}
