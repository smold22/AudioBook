package com.yourapp.audiobook.ui

import android.app.Activity

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.R
import com.yourapp.audiobook.data.AuthorGender
import com.yourapp.audiobook.data.LibraryUpdateEvent
import com.yourapp.audiobook.data.UpdateTargetType
import com.yourapp.audiobook.data.UserLibraryCollection
import com.yourapp.audiobook.source.api.Book
import com.yourapp.audiobook.ui.components.IBooksShelf
import com.yourapp.audiobook.ui.components.ShelfTile
import com.yourapp.audiobook.ui.seasonal.SeasonalEmptyIllustration
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAB_IN_PROGRESS = "in_progress"
private const val TAB_FINISHED = "finished"
private const val TAB_UPDATES = "updates"
private const val TAB_SUBSCRIPTIONS = "subscriptions"
private const val TAB_COLLECTION_PREFIX = "col:"

private val Cream = Color(0xFFFFF8E1)
private val CreamDim = Color(0xCCFFF8E1)
private val TabBase = Color(0xFF3E2723)
private val TabActive = Color(0xFF5D4037)

@Composable
fun LibraryScreen(navController: NavHostController) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view) {
            val window = (view.context as? Activity)?.window ?: return@DisposableEffect onDispose {}
            val controller = WindowCompat.getInsetsController(window, view)
            val prevLightStatus = controller.isAppearanceLightStatusBars
            val prevLightNav = controller.isAppearanceLightNavigationBars
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            onDispose {
                controller.isAppearanceLightStatusBars = prevLightStatus
                controller.isAppearanceLightNavigationBars = prevLightNav
            }
        }
    }

    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    val scope = rememberCoroutineScope()
    var selectedTabKey by rememberSaveable { mutableStateOf(TAB_IN_PROGRESS) }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameCollection by remember { mutableStateOf<UserLibraryCollection?>(null) }
    var deleteCollection by remember { mutableStateOf<UserLibraryCollection?>(null) }

    val history by app.historyStore.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val finishedEntries by app.libraryStore.finishedEntries.collectAsStateWithLifecycle(initialValue = emptyList())
    val collections by app.libraryStore.collections.collectAsStateWithLifecycle(initialValue = emptyList())
    val updatesState by app.libraryUpdatesStore.state.collectAsStateWithLifecycle(
        initialValue = com.yourapp.audiobook.data.LibraryUpdatesState(),
    )
    val deadKeys by app.deadBooksStore.deadKeys.collectAsStateWithLifecycle(initialValue = emptySet())
    val hideFemaleAuthors by app.settingsStore.hideFemaleAuthors.collectAsStateWithLifecycle(initialValue = false)

    val selectedCollection = remember(selectedTabKey, collections) {
        if (selectedTabKey.startsWith(TAB_COLLECTION_PREFIX)) {
            val id = selectedTabKey.removePrefix(TAB_COLLECTION_PREFIX)
            collections.firstOrNull { it.id == id }
        } else {
            null
        }
    }

    LaunchedEffect(selectedTabKey, collections) {
        if (selectedTabKey.startsWith(TAB_COLLECTION_PREFIX) && selectedCollection == null) {
            selectedTabKey = TAB_IN_PROGRESS
        }
    }

    val finishedKeys = remember(finishedEntries) {
        finishedEntries.map { "${it.book.sourceId}:${it.book.id}" }.toSet()
    }
    val inProgressBooks = remember(history, finishedKeys, deadKeys, hideFemaleAuthors) {
        val seen = linkedSetOf<String>()
        val ordered = history.map { it.book }.filter { book ->
            val key = "${book.sourceId}:${book.id}"
            if (key in seen) return@filter false
            seen += key
            key !in finishedKeys && key !in deadKeys
        }
        AuthorGender.filterFemale(ordered, hideFemaleAuthors)
    }
    val finishedBooks = remember(finishedEntries, deadKeys, hideFemaleAuthors) {
        AuthorGender.filterFemale(
            finishedEntries.map { it.book }.filterNot { "${it.sourceId}:${it.id}" in deadKeys },
            hideFemaleAuthors,
        )
    }
    val unseenCount = updatesState.events.count { !it.seen }

    Box(modifier = Modifier.fillMaxSize()) {
        // Общий фон (деревянная текстура)
        Image(
            painter = painterResource(id = R.drawable.bookshelf_bg_pattern),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        // Затемняющий оверлей для читаемости книг и текста
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.30f),
                            Color.Black.copy(alpha = 0.45f),
                            Color.Black.copy(alpha = 0.40f),
                        ),
                    ),
                ),
        )

        Column(modifier = Modifier.fillMaxSize()) {
            LibraryHeader(onBack = { navController.popBackStack() })

            LibraryTabsRow(
                selectedKey = selectedTabKey,
                collections = collections,
                unseenCount = unseenCount,
                onSelect = { selectedTabKey = it },
                onCreate = { showCreateDialog = true },
            )

            when {
                selectedTabKey == TAB_IN_PROGRESS -> {
                    if (inProgressBooks.isEmpty()) {
                        EmptyLibraryState("Пока нет книг в процессе.\nНачните слушать книгу — она появится здесь.")
                    } else {
                        IBooksShelf(
                            tiles = authorShelfTiles(
                                books = inProgressBooks,
                                onOpenAuthor = { name ->
                                    navController.navigate("person/${Uri.encode(name)}?mode=author")
                                },
                                onOpenBook = { book ->
                                    navController.navigate("book/${Uri.encode(app.bookCache.keyOf(book))}")
                                },
                            ),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = GlassBottomClearance),
                        )
                    }
                }

                selectedTabKey == TAB_FINISHED -> {
                    if (finishedBooks.isEmpty()) {
                        EmptyLibraryState("Пока нет прочитанных книг.\nОтметьте книгу как прочитанную на её странице или здесь, когда дослушаете до конца.")
                    } else {
                        IBooksShelf(
                            tiles = authorShelfTiles(
                                books = finishedBooks,
                                onOpenAuthor = { name ->
                                    navController.navigate("person/${Uri.encode(name)}?mode=author")
                                },
                                onOpenBook = { book ->
                                    navController.navigate("book/${Uri.encode(app.bookCache.keyOf(book))}")
                                },
                            ),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = GlassBottomClearance),
                        )
                    }
                }

                selectedTabKey == TAB_UPDATES -> {
                    UpdatesTab(
                        events = updatesState.events,
                        checking = checking,
                        checkResult = checkResult,
                        onCheck = {
                            if (checking) return@UpdatesTab
                            checking = true
                            checkResult = null
                            scope.launch {
                                val found = runCatching { app.libraryUpdatesChecker.checkAll() }.getOrElse { -1 }
                                checking = false
                                checkResult = when {
                                    found < 0 -> "Не удалось проверить обновления"
                                    found == 0 -> "Новых обновлений не найдено"
                                    else -> "Найдено обновлений: $found"
                                }
                            }
                        },
                        onMarkSeen = { scope.launch { app.libraryUpdatesStore.markAllSeen() } },
                        onClear = { scope.launch { app.libraryUpdatesStore.clearEvents() } },
                        onOpenBook = { book ->
                            app.bookCache.put(book)
                            navController.navigate("book/${Uri.encode("${book.sourceId}:${book.id}")}")
                        },
                    )
                }

                selectedTabKey == TAB_SUBSCRIPTIONS -> {
                    SubscriptionsTab(
                        state = updatesState,
                        onUnfollowSeries = { s ->
                            scope.launch { app.libraryUpdatesStore.toggleSeries(s.sourceId, s.seriesUrl, s.title) }
                        },
                        onUnfollowAuthor = { a ->
                            scope.launch { app.libraryUpdatesStore.toggleAuthor(a.name, a.mode) }
                        },
                        onUnfollowBook = { b ->
                            scope.launch { app.libraryUpdatesStore.removeBook(b.bookKey) }
                        },
                        onOpenBook = { b ->
                            navController.navigate("book/${Uri.encode(b.bookKey)}")
                        },
                        onOpenSeries = { s ->
                            navController.navigate(
                                "series/${Uri.encode("${s.sourceId}:series")}?url=${Uri.encode(s.seriesUrl)}&title=${Uri.encode(s.title)}"
                            )
                        },
                        onOpenAuthor = { a ->
                            navController.navigate("person/${Uri.encode(a.name)}?mode=${a.mode}")
                        },
                    )
                }

                selectedCollection != null -> {
                    val collectionBooks = remember(selectedCollection, deadKeys, hideFemaleAuthors) {
                        AuthorGender.filterFemale(
                            selectedCollection.books.filterNot { "${it.sourceId}:${it.id}" in deadKeys },
                            hideFemaleAuthors,
                        )
                    }
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TabActionButton(
                                text = "Переименовать",
                                onClick = { renameCollection = selectedCollection },
                                active = true,
                                leading = {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = null,
                                        tint = Cream,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                            TabActionButton(
                                text = "Удалить",
                                onClick = { deleteCollection = selectedCollection },
                                active = false,
                                leading = {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = null,
                                        tint = Cream.copy(alpha = 0.70f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                        if (collectionBooks.isEmpty()) {
                            EmptyLibraryState("В этой библиотеке пока нет книг.\nОткройте книгу и добавьте её сюда.")
                        } else {
                            IBooksShelf(
                                tiles = authorShelfTiles(
                                    books = collectionBooks,
                                    onOpenAuthor = { name ->
                                        navController.navigate("person/${Uri.encode(name)}?mode=author")
                                    },
                                    onOpenBook = { book ->
                                        navController.navigate("book/${Uri.encode(app.bookCache.keyOf(book))}")
                                    },
                                ),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 4.dp, bottom = GlassBottomClearance),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        NameInputDialog(
            title = "Новая библиотека",
            confirmText = "Создать",
            initialValue = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                scope.launch {
                    val id = app.libraryStore.createCollection(name)
                    selectedTabKey = "$TAB_COLLECTION_PREFIX$id"
                }
            },
        )
    }

    renameCollection?.let { collection ->
        NameInputDialog(
            title = "Переименовать библиотеку",
            confirmText = "Сохранить",
            initialValue = collection.name,
            onDismiss = { renameCollection = null },
            onConfirm = { name ->
                renameCollection = null
                scope.launch { app.libraryStore.renameCollection(collection.id, name) }
            },
        )
    }

    deleteCollection?.let { collection ->
        AlertDialog(
            onDismissRequest = { deleteCollection = null },
            title = { Text("Удалить библиотеку?") },
            text = { Text("Библиотека «${collection.name}» будет удалена. Книги из неё не удаляются из приложения.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteCollection = null
                        if (selectedTabKey == "$TAB_COLLECTION_PREFIX${collection.id}") {
                            selectedTabKey = TAB_IN_PROGRESS
                        }
                        scope.launch { app.libraryStore.deleteCollection(collection.id) }
                    },
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCollection = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun NameInputDialog(
    title: String,
    confirmText: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by rememberSaveable(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text("Название") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value.trim()) },
                enabled = value.trim().isNotEmpty(),
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun LibraryHeader(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onBack,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Назад",
                tint = Cream,
            )
        }
        Text(
            text = "Библиотека",
            color = Cream,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.65f),
                    offset = Offset(1f, 2f),
                    blurRadius = 4f,
                ),
            ),
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun LibraryTabsRow(
    selectedKey: String,
    collections: List<UserLibraryCollection>,
    unseenCount: Int,
    onSelect: (String) -> Unit,
    onCreate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        TabPill(
            label = "В процессе",
            selected = selectedKey == TAB_IN_PROGRESS,
            onClick = { onSelect(TAB_IN_PROGRESS) },
        )
        TabPill(
            label = "Прочитано",
            selected = selectedKey == TAB_FINISHED,
            onClick = { onSelect(TAB_FINISHED) },
        )
        TabPill(
            label = if (unseenCount > 0) "Обновления ($unseenCount)" else "Обновления",
            selected = selectedKey == TAB_UPDATES,
            onClick = { onSelect(TAB_UPDATES) },
        )
        TabPill(
            label = "Подписки",
            selected = selectedKey == TAB_SUBSCRIPTIONS,
            onClick = { onSelect(TAB_SUBSCRIPTIONS) },
        )
        collections.forEach { collection ->
            val key = "$TAB_COLLECTION_PREFIX${collection.id}"
            TabPill(
                label = collection.name,
                selected = selectedKey == key,
                onClick = { onSelect(key) },
            )
        }
        // Кнопка создания новой библиотеки (вкладки)
        val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
        Box(
            modifier = Modifier
                .clip(shape)
                .background(TabBase.copy(alpha = 0.28f))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onCreate,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Новая библиотека",
                    tint = Cream.copy(alpha = 0.70f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Новая",
                    color = Cream.copy(alpha = 0.70f),
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun TabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) TabActive.copy(alpha = 0.72f) else TabBase.copy(alpha = 0.28f)
    val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            color = if (selected) Cream else Cream.copy(alpha = 0.70f),
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyLibraryState(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SeasonalEmptyIllustration(Modifier.size(140.dp))
            Text(
                text = text,
                color = Cream.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }
    }
}

@Composable
private fun UpdatesTab(
    events: List<LibraryUpdateEvent>,
    checking: Boolean,
    checkResult: String?,
    onCheck: () -> Unit,
    onMarkSeen: () -> Unit,
    onClear: () -> Unit,
    onOpenBook: (com.yourapp.audiobook.source.api.Book) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TabActionButton(
                text = if (checking) "Проверяю..." else "Проверить",
                enabled = !checking,
                onClick = onCheck,
                active = true,
                leading = {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Cream,
                        )
                    } else {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = Cream,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
            )
            if (events.any { !it.seen }) {
                TabActionButton(text = "Прочитано", onClick = onMarkSeen)
            }
            if (events.isNotEmpty()) {
                TabActionButton(text = "Очистить", onClick = onClear)
            }
        }
        if (checkResult != null) {
            Text(
                checkResult,
                color = CreamDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        if (events.isEmpty()) {
            EmptyLibraryState("Пока нет обновлений.\nПодпишитесь на серию, автора или книгу, а затем нажмите «Проверить».")
        } else {
            val fmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
            LazyColumn(
                contentPadding = PaddingValues(bottom = GlassBottomClearance),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(events, key = { it.id }) { event ->
                    UpdateEventRow(
                        event = event,
                        timeLabel = fmt.format(Date(event.detectedAtMs)),
                        onOpenBook = onOpenBook,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val bg = if (active) TabActive.copy(alpha = 0.72f) else TabBase.copy(alpha = 0.28f)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
            .background(bg)
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leading != null) leading()
        Text(
            text = text,
            color = if (enabled) {
                if (active) Cream else Cream.copy(alpha = 0.70f)
            } else {
                Cream.copy(alpha = 0.45f)
            },
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun UpdateEventRow(
    event: LibraryUpdateEvent,
    timeLabel: String,
    onOpenBook: (com.yourapp.audiobook.source.api.Book) -> Unit,
) {
    val bg = if (event.seen) Color.Transparent else Cream.copy(alpha = 0.06f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(enabled = event.book != null) { event.book?.let(onOpenBook) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = event.book?.coverUrl,
            contentDescription = null,
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF3A2A22)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = event.book?.title ?: event.targetTitle,
                color = Cream,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val typeLabel = when (event.type) {
                UpdateTargetType.SERIES -> "Серия: ${event.targetTitle}"
                UpdateTargetType.AUTHOR -> "Автор: ${event.targetTitle}"
                UpdateTargetType.READER -> "Чтец: ${event.targetTitle}"
                UpdateTargetType.BOOK -> "Книга"
            }
            Text(
                text = listOfNotNull(event.detail, typeLabel).joinToString(" · "),
                color = CreamDim,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = timeLabel,
                color = Cream.copy(alpha = 0.55f),
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun SubscriptionsTab(
    state: com.yourapp.audiobook.data.LibraryUpdatesState,
    onUnfollowSeries: (com.yourapp.audiobook.data.SeriesSubscription) -> Unit,
    onUnfollowAuthor: (com.yourapp.audiobook.data.AuthorSubscription) -> Unit,
    onUnfollowBook: (com.yourapp.audiobook.data.BookSubscription) -> Unit,
    onOpenBook: (com.yourapp.audiobook.data.BookSubscription) -> Unit,
    onOpenSeries: (com.yourapp.audiobook.data.SeriesSubscription) -> Unit,
    onOpenAuthor: (com.yourapp.audiobook.data.AuthorSubscription) -> Unit,
) {
    val empty = state.series.isEmpty() && state.authors.isEmpty() && state.books.isEmpty()
    if (empty) {
        EmptyLibraryState("Нет подписок.\nОткройте книгу и подпишитесь на серию, автора, чтеца или обновления книги.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = GlassBottomClearance),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.series.isNotEmpty()) {
            item { SectionHeader("Серии") }
            items(state.series, key = { "s:${it.sourceId}:${it.seriesUrl}" }) { s ->
                SubscriptionRow(
                    title = s.title,
                    subtitle = "Серия · ${s.sourceId}",
                    onClick = { onOpenSeries(s) },
                    onRemove = { onUnfollowSeries(s) },
                )
            }
        }
        if (state.authors.isNotEmpty()) {
            item { SectionHeader("Авторы и чтецы") }
            items(state.authors, key = { "a:${it.mode}:${it.name}" }) { a ->
                SubscriptionRow(
                    title = a.name,
                    subtitle = if (a.mode == "reader") "Чтец" else "Автор",
                    onClick = { onOpenAuthor(a) },
                    onRemove = { onUnfollowAuthor(a) },
                )
            }
        }
        if (state.books.isNotEmpty()) {
            item { SectionHeader("Книги") }
            items(state.books, key = { "b:${it.bookKey}" }) { b ->
                SubscriptionRow(
                    title = b.title,
                    subtitle = "Книга · глав известно: ${b.knownTrackCount}",
                    onClick = { onOpenBook(b) },
                    onRemove = { onUnfollowBook(b) },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        color = Cream,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun SubscriptionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    showRemove: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Cream, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = CreamDim, fontSize = 13.sp)
        }
        if (showRemove) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onRemove,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Отписаться", tint = CreamDim)
            }
        }
    }
}

private fun authorShelfTiles(
    books: List<Book>,
    onOpenAuthor: (String) -> Unit,
    onOpenBook: (Book) -> Unit,
): List<ShelfTile> {
    val groups = linkedMapOf<String, Pair<String?, MutableList<Book>>>()
    books.forEach { book ->
        val authorName = book.author?.trim()?.takeIf { it.isNotBlank() }
        val key = authorName?.lowercase() ?: "book:${book.sourceId}:${book.id}"
        val entry = groups.getOrPut(key) { authorName to mutableListOf() }
        entry.second += book
    }
    return groups.values.map { (authorName, groupBooks) ->
        val rep = groupBooks.first()
        ShelfTile(
            book = rep,
            label = authorName ?: rep.title,
            badgeCount = groupBooks.size,
            onClick = {
                if (authorName != null) onOpenAuthor(authorName) else onOpenBook(rep)
            },
        )
    }
}
