package com.yourapp.audiobook.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator

import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.codekidlabs.storagechooser.Content
import com.codekidlabs.storagechooser.StorageChooser
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.UiModeRouter
import com.yourapp.audiobook.data.HomeGenre
import com.yourapp.audiobook.data.IgnoreSection

import com.yourapp.audiobook.data.SettingsStore
import com.yourapp.audiobook.source.api.Genre
import com.yourapp.audiobook.ui.config.UiConfigSettingsSection
import com.yourapp.audiobook.ui.seasonal.SeasonalTheme
import com.yourapp.audiobook.ui.seasonal.rememberSeasonalTheme
import com.yourapp.audiobook.update.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AnixartSettingsRowSpec(
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val trailing: (@Composable () -> Unit)? = null,
)

private val themeOptions = listOf(
    SettingsStore.THEME_SYSTEM to "Системная",
    SettingsStore.THEME_LIGHT to "Светлая",
    SettingsStore.THEME_DARK to "Тёмная",
)

private val viewOptions = listOf(
    SettingsStore.VIEW_LIST to "Список",
    SettingsStore.VIEW_GRID to "Сетка в 2 столбца",
    SettingsStore.VIEW_GRID3 to "Сетка в 3 столбца",
    SettingsStore.VIEW_GRID4 to "Сетка в 4 столбца",
    SettingsStore.VIEW_GRID5 to "Сетка в 5 столбцов",
    SettingsStore.VIEW_GRID6 to "Сетка в 6 столбцов",
)

private val fontOptions = listOf(
    SettingsStore.FONT_SMALL to "Маленький",
    SettingsStore.FONT_MEDIUM to "Средний",
    SettingsStore.FONT_LARGE to "Большой",
    SettingsStore.FONT_VERY_LARGE to "Очень большой",
)

private val holidayOptions = listOf(
    SettingsStore.HOLIDAY_AUTO to "Автоматически по дате",
    SettingsStore.HOLIDAY_NEW_YEAR to "Новый год",
    SettingsStore.HOLIDAY_HALLOWEEN to "Хэллоуин",
    SettingsStore.HOLIDAY_NONE to "Выключено",
)

private val wordClippingOptions = listOf(
    SettingsStore.WORD_CLIPPING_OFF to "Выключено",
    SettingsStore.WORD_CLIPPING_QUIET to "Тихо (7%)",
    SettingsStore.WORD_CLIPPING_MEDIUM to "Средне (14%)",
    SettingsStore.WORD_CLIPPING_LOUD to "Громко (28%)",
    SettingsStore.WORD_CLIPPING_VERY_LOUD to "Очень громко (56%)",
)

private enum class BackupAction { BACKUP, RESTORE }

@Composable
fun SettingsScreen(navController: NavHostController) {
    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    val scope = rememberCoroutineScope()
    var showClearConfirm by remember { mutableStateOf(false) }
    var clearDone by remember { mutableStateOf(false) }
    var showCacheConfirm by remember { mutableStateOf(false) }
    var cacheCleared by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showHolidayDialog by remember { mutableStateOf(false) }
    var showViewDialog by remember { mutableStateOf(false) }
    var showHomeGenreDialog by remember { mutableStateOf(false) }
    var showFontDialog by remember { mutableStateOf(false) }
    var showWordClippingDialog by remember { mutableStateOf(false) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var pendingRestorePath by remember { mutableStateOf<String?>(null) }
    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<BackupAction?>(null) }
    var showHiddenGenresDialog by remember { mutableStateOf(false) }
    val ignoredGenres by app.settingsStore.ignoredFlow(IgnoreSection.GENRE)
        .collectAsStateWithLifecycle(initialValue = emptySet())
    val themeMode by app.settingsStore.themeMode.collectAsStateWithLifecycle(initialValue = SettingsStore.THEME_SYSTEM)
    val holidayTheme by app.settingsStore.holidayTheme.collectAsStateWithLifecycle(initialValue = SettingsStore.HOLIDAY_AUTO)
    val halloweenForcedDark = rememberSeasonalTheme() == SeasonalTheme.HALLOWEEN
    val tvDevice = remember(context) { UiModeRouter.isTvDevice(context) }
    val isTvMode = tvDevice
    val resumeOnLaunch by app.settingsStore.resumeOnLaunch.collectAsStateWithLifecycle(initialValue = false)
    val openPlayerOnLaunch by app.settingsStore.openPlayerOnLaunch.collectAsStateWithLifecycle(initialValue = false)
    val viewModeRaw by app.settingsStore.viewMode.collectAsStateWithLifecycle(initialValue = SettingsStore.VIEW_LIST)
    // Сетки в 3+ столбцов доступны на планшетах, в горизонтальном режиме и на
    // Android TV; на узком портретном экране они показываются как сетка в 2 столбца.
    val wideView = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE || isTvMode
    val tablet = isTablet
    val viewMode = effectiveViewMode(viewModeRaw)
    val homeGenres by app.settingsStore.homeGenres.collectAsStateWithLifecycle(initialValue = emptyList())
    val fontMode by app.settingsStore.fontScale.collectAsStateWithLifecycle(initialValue = SettingsStore.FONT_MEDIUM)
    val wordClippingLevel by app.settingsStore.preventWordClipping.collectAsStateWithLifecycle(
        initialValue = SettingsStore.WORD_CLIPPING_OFF,
    )
    val hideFemaleAuthors by app.settingsStore.hideFemaleAuthors.collectAsStateWithLifecycle(initialValue = false)
    val hidePreviews by app.settingsStore.hidePreviews.collectAsStateWithLifecycle(initialValue = false)
    val closeOnBackLongPress by app.settingsStore.closeOnBackLongPress.collectAsStateWithLifecycle(initialValue = false)
    val bookOpenEffect by app.settingsStore.bookOpenEffect.collectAsStateWithLifecycle(initialValue = true)
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
    }
    val folderUri by app.settingsStore.downloadFolder.collectAsStateWithLifecycle(initialValue = null)
    val updateStatus by app.updateManager.status.collectAsStateWithLifecycle()
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            scope.launch { app.settingsStore.setDownloadFolder(uri.toString()) }
            app.downloadManager.scanFolder(uri.toString()) { count ->
                val message = when {
                    count == 0 -> "Книг в папке не найдено"
                    count == 1 -> "Найдена 1 книга"
                    else -> "Найдено книг: $count"
                }
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun showBackupChooser() {
        val activity = context as? Activity ?: return
        val content = Content().apply {
            cancelLabel = "Отмена"
            selectLabel = "Выбрать"
            overviewHeading = "Выбор папки"
            createLabel = "Создать"
            folderCreatedToastText = "Папка создана"
            folderErrorToastText = "Ошибка создания папки"
            newFolderLabel = "Новая папка"
            textfieldHintText = "Новая папка"
            textfieldErrorText = "Не может быть пустым"
        }
        @Suppress("DEPRECATION")
        val chooser = StorageChooser.Builder()
            .withContent(content)
            .allowAddFolder(true)
            .withActivity(activity)
            .withMemoryBar(true)
            .withFragmentManager(activity.fragmentManager)
            .withPredefinedPath(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path,
            )
            .allowCustomPath(true)
            .setType(StorageChooser.DIRECTORY_CHOOSER)
            .build()
        chooser.setOnSelectListener { path ->
            scope.launch {
                backupBusy = true
                backupMessage = runCatching {
                    val favorites = app.favoritesStore.snapshot()
                    val watchlist = app.watchlistStore.snapshot()
                    val history = app.historyStore.snapshot()
                    val progress = app.progressStore.snapshot()
                    val theme = app.settingsStore.themeMode.first()
                    val filePath = app.backupManager.backup(
                        path, favorites, watchlist, history, progress, theme,
                    ) ?: throw java.io.IOException("Копия не создана")
                    "Резервная копия создана: избранное ${favorites.size}, " +
                        "отложено ${watchlist.size}, история ${history.size}, позиций ${progress.size}. $filePath"
                }.getOrElse { "Ошибка: ${it.message}" }
                backupBusy = false
            }
        }
        chooser.show()
    }

    fun showRestoreChooser() {
        val activity = context as? Activity ?: return
        val content = Content().apply {
            cancelLabel = "Отмена"
            selectLabel = "Выбрать"
            overviewHeading = "Выбор файла"
        }
        @Suppress("DEPRECATION")
        val chooser = StorageChooser.Builder()
            .withContent(content)
            .withActivity(activity)
            .withMemoryBar(false)
            .withFragmentManager(activity.fragmentManager)
            .allowCustomPath(true)
            .setType(StorageChooser.FILE_PICKER)
            .build()
        chooser.setOnSelectListener { path ->
            if (path.contains(".json")) {
                pendingRestorePath = path
                showRestoreConfirm = true
            } else {
                backupMessage = "Выберите JSON-файл резервной копии"
            }
        }
        chooser.show()
    }

    fun runPendingAction() {
        when (pendingAction) {
            BackupAction.BACKUP -> showBackupChooser()
            BackupAction.RESTORE -> showRestoreChooser()
            null -> Unit
        }
        pendingAction = null
    }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()
        ) {
            runPendingAction()
        } else {
            backupMessage = "Доступ ко всем файлам не выдан"
        }
    }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) {
            runPendingAction()
        } else {
            backupMessage = "Разрешение на доступ к хранилищу не выдано"
        }
    }

    fun launchManageStorage() {
        pendingAction?.let {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.addCategory("android.intent.category.DEFAULT")
                intent.data = Uri.parse("package:${context.packageName}")
                manageStorageLauncher.launch(intent)
            } catch (e: Exception) {
                val intent = Intent()
                intent.action = Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                manageStorageLauncher.launch(intent)
            }
        }
    }

    fun requestStoragePermission() {
        pendingAction?.let {
            val permission = if (it == BackupAction.BACKUP) {
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            requestPermissionLauncher.launch(permission)
        }
    }

    fun onBackupClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pendingAction = BackupAction.BACKUP
            if (Environment.isExternalStorageManager()) {
                runPendingAction()
            } else {
                launchManageStorage()
            }
        } else {
            pendingAction = BackupAction.BACKUP
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED
            ) {
                runPendingAction()
            } else {
                requestStoragePermission()
            }
        }
    }

    fun onRestoreClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pendingAction = BackupAction.RESTORE
            if (Environment.isExternalStorageManager()) {
                runPendingAction()
            } else {
                launchManageStorage()
            }
        } else {
            pendingAction = BackupAction.RESTORE
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED
            ) {
                runPendingAction()
            } else {
                requestStoragePermission()
            }
        }
    }

    val folderName = remember(folderUri) {
        folderUri?.let {
            runCatching {
                DocumentFile.fromTreeUri(context.applicationContext, Uri.parse(it))?.name
            }.getOrNull()
        }
    }
    val themeLabel = if (halloweenForcedDark) {
        "Тёмная (включён Хэллоуин)"
    } else {
        themeOptions.firstOrNull { it.first == themeMode }?.second ?: "Системная"
    }
    val viewLabel = when {
        viewMode == SettingsStore.VIEW_GRID && isTvMode -> "Сетка в 2 столбца"
        viewMode == SettingsStore.VIEW_GRID3 && isTvMode -> "Столбцы"
        else -> viewOptions.firstOrNull { it.first == viewMode }?.second ?: "Список"
   }
    val fontLabel = fontOptions.firstOrNull { it.first == fontMode }?.second ?: "Средний"
    val holidayLabel = holidayOptions.firstOrNull { it.first == holidayTheme }?.second ?: "Автоматически по дате"
    val wordClippingLabel = wordClippingOptions
        .firstOrNull { it.first == wordClippingLevel }?.second ?: "Выключено"
    val settingsDark = if (halloweenForcedDark) {
        true
    } else {
        when (themeMode) {
            SettingsStore.THEME_DARK -> true
            SettingsStore.THEME_LIGHT -> false
            else -> isSystemInDarkTheme()
        }
    }
    val settingsColors = AnixartSettingsColors(settingsDark)
    val updateSubtitle = when (val s = updateStatus) {
        is UpdateStatus.Idle -> "Проверить наличие новой версии"
        is UpdateStatus.Checking -> "Проверка обновлений…"
        is UpdateStatus.UpToDate -> "У вас последняя версия"
        is UpdateStatus.Available -> "Доступна версия ${s.info.versionName} — нажмите"
        is UpdateStatus.Downloading -> if (s.percent >= 0) "Скачивание… ${s.percent}%" else "Скачивание…"
        is UpdateStatus.Ready -> "Обновление скачано — нажмите, чтобы установить"
        is UpdateStatus.Failed -> s.message
    }

    fun restoreNow(path: String) {
        scope.launch {
            backupBusy = true
            backupMessage = runCatching {
                val data = app.backupManager.restore(path)
                app.favoritesStore.restore(data.favorites.orEmpty())
                app.watchlistStore.restore(data.watchlist.orEmpty())
                app.historyStore.restore(data.history.orEmpty())
                app.progressStore.import(data.progress.orEmpty())
                data.theme?.let { app.settingsStore.setThemeMode(it) }
                "Восстановлено: избранное ${data.favorites?.size ?: 0}, " +
                    "отложено ${data.watchlist?.size ?: 0}, " +
                    "история ${data.history?.size ?: 0}, позиций ${data.progress?.size ?: 0}"
            }.getOrElse { "Ошибка: ${it.message}" }
            backupBusy = false
        }
    }

    val generalRows = ArrayList<AnixartSettingsRowSpec>()
    if (downloadsAvailable) {
        generalRows += AnixartSettingsRowSpec(
            icon = Icons.Filled.Folder,
            title = "Папка для скачанных книг",
            summary = folderName ?: "По умолчанию — папка Audiobook",
            onClick = { pickFolder.launch(null) },
        )
    }
    generalRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.ViewModule,
        title = "Вид",
        summary = viewLabel,
        onClick = { showViewDialog = true },
    )
    generalRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Celebration,
        title = "Праздники",
        summary = holidayLabel,
        onClick = { showHolidayDialog = true },
    )
    generalRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Category,
        title = "Жанр на главной",
        summary = homeGenres.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name } ?: "Все книги",
        onClick = { showHomeGenreDialog = true },
    )
    generalRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.TextFields,
        title = "Шрифт",
        summary = fontLabel,
        onClick = { showFontDialog = true },
    )
    generalRows += AnixartSettingsRowSpec(
        icon = Icons.AutoMirrored.Filled.VolumeUp,
        title = "Предотвращение обрезания слов",
        summary = wordClippingLabel,
        onClick = { showWordClippingDialog = true },
    )

    val behaviorRows = ArrayList<AnixartSettingsRowSpec>()
    behaviorRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.PlayCircle,
        title = "Воспроизводить последнюю книгу при запуске",
        summary = "При открытии приложения автоматически продолжится прослушивание последней книги",
        onClick = {
            scope.launch { app.settingsStore.setResumeOnLaunch(!resumeOnLaunch) }
        },
        trailing = { SettingsToggleIndicator(resumeOnLaunch, isTvMode, settingsColors) },
    )
    behaviorRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.PlayArrow,
        title = "Открывать окно плеера при запуске",
        summary = "При открытии приложения сразу откроется экран плеера с последней книгой",
        onClick = {
            scope.launch { app.settingsStore.setOpenPlayerOnLaunch(!openPlayerOnLaunch) }
        },
        trailing = { SettingsToggleIndicator(openPlayerOnLaunch, isTvMode, settingsColors) },
    )
    behaviorRows += AnixartSettingsRowSpec(
        icon = Icons.AutoMirrored.Filled.MenuBook,
        title = "Анимация открытия книги",
        summary = "Плавно раскрывать обложку при переходе на экран книги",
        onClick = {
            scope.launch { app.settingsStore.setBookOpenEffect(!bookOpenEffect) }
        },
        trailing = { SettingsToggleIndicator(bookOpenEffect, isTvMode, settingsColors) },
    )
    if (!tvDevice) {
        behaviorRows += AnixartSettingsRowSpec(
            icon = Icons.Filled.Close,
            title = "Закрывать приложение нажатием «Назад»",
            summary = "Нажатие «Назад» на главных экранах полностью закроет приложение",
            onClick = {
                scope.launch { app.settingsStore.setCloseOnBackLongPress(!closeOnBackLongPress) }
            },
            trailing = { SettingsToggleIndicator(closeOnBackLongPress, isTvMode, settingsColors) },
        )
    }
    behaviorRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.FilterAltOff,
        title = "Скрывать жанры",
        summary = if (ignoredGenres.isEmpty()) {
            "Книги таких жанров не показывать"
        } else {
            "В списке: ${ignoredGenres.size}"
        },
        onClick = { showHiddenGenresDialog = true },
    )
    behaviorRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Person,
        title = "Скрывать авторов-женщин",
        summary = "Определяется по имени и фамилии (например, Анна Иванова). Возможны ошибки на редких именах",
        onClick = {
            scope.launch { app.settingsStore.setHideFemaleAuthors(!hideFemaleAuthors) }
        },
        trailing = { SettingsToggleIndicator(hideFemaleAuthors, isTvMode, settingsColors) },
    )
    behaviorRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.FilterAltOff,
        title = "Скрывать демо-фрагменты",
        summary = "Книги, помеченные источником как фрагмент, и книги только с демозаписями",
        onClick = {
            scope.launch { app.settingsStore.setHidePreviews(!hidePreviews) }
        },
        trailing = { SettingsToggleIndicator(hidePreviews, isTvMode, settingsColors) },
    )

    val updateTrailing: (@Composable () -> Unit)? = when (val s = updateStatus) {
        is UpdateStatus.Checking -> {
            {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
        is UpdateStatus.Downloading -> {
            {
                if (s.percent >= 0) {
                    Text(
                        "${s.percent}%",
                        color = settingsColors.summary,
                        fontSize = 14.sp,
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
        else -> null
    }
    val dataRows = ArrayList<AnixartSettingsRowSpec>()
    dataRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Backup,
        title = "Создать резервную копию",
        summary = "Сохранить избранное, историю и прогресс в JSON-файл",
        enabled = !backupBusy,
        onClick = { onBackupClick() },
    )
    dataRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Restore,
        title = "Восстановить из файла",
        summary = "Загрузить избранное, историю и позиции из копии",
        enabled = !backupBusy,
        onClick = { onRestoreClick() },
    )
    dataRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Send,
        title = "Связаться в Telegram",
        summary = "@listen_everyone — поддержка и обратная связь по приложению",
        onClick = {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/listen_everyone"))
                context.startActivity(intent)
            }
        },
    )
    dataRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.CleaningServices,
        title = "Очистить кеш",
        summary = "Удалить временные файлы обложек и страниц",
        onClick = { showCacheConfirm = true },
    )
    dataRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.Delete,
        title = "Очистить прогресс прослушивания",
        summary = "Удалить сохранённые позиции всех книг",
        onClick = { showClearConfirm = true },
    )
    dataRows += AnixartSettingsRowSpec(
        icon = Icons.Filled.SystemUpdate,
        title = "Обновление приложения",
        summary = updateSubtitle,
        onClick = {
            when (val s = app.updateManager.status.value) {
                is UpdateStatus.Ready -> app.updateManager.requestInstallPrompt()
                else -> app.updateManager.checkForUpdates(auto = false)
            }
        },
        trailing = updateTrailing,
    )

    Box(Modifier.fillMaxSize().background(settingsColors.screen)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // 64.dp app bar + 16.dp top padding, как в fragment_preference.xml.
            Spacer(Modifier.height(80.dp))

            AnixartPreferenceGroup(count = 1) { index ->
                AnixartPreferenceRow(
                    icon = { AnixartPreferenceIcon(Icons.Filled.Palette, settingsColors) },
                    title = "Тема оформления",
                    summary = themeLabel,
                    index = index,
                    count = 1,
                    colors = settingsColors,
                    enabled = !halloweenForcedDark,
                    onClick = { showThemeDialog = true },
                )
            }
            Spacer(Modifier.height(16.dp))

            AnixartPreferenceGroup(count = generalRows.size) { index ->
                val row = generalRows[index]
                AnixartPreferenceRow(
                    icon = { AnixartPreferenceIcon(row.icon, settingsColors) },
                    title = row.title,
                    summary = row.summary,
                    index = index,
                    count = generalRows.size,
                    colors = settingsColors,
                    enabled = row.enabled,
                    onClick = row.onClick,
                    trailing = row.trailing,
                )
            }
            Spacer(Modifier.height(16.dp))

            if (!tvDevice) {
                UiConfigSettingsSection(
                    colors = settingsColors,
                )
                Spacer(Modifier.height(16.dp))
            }

            AnixartPreferenceGroup(count = behaviorRows.size) { index ->
                val row = behaviorRows[index]
                AnixartPreferenceRow(
                    icon = { AnixartPreferenceIcon(row.icon, settingsColors) },
                    title = row.title,
                    summary = row.summary,
                    index = index,
                    count = behaviorRows.size,
                    colors = settingsColors,
                    enabled = row.enabled,
                    onClick = row.onClick,
                    trailing = row.trailing,
                )
            }
            Spacer(Modifier.height(16.dp))

            AnixartPreferenceGroup(count = dataRows.size) { index ->
                val row = dataRows[index]
                AnixartPreferenceRow(
                    icon = { AnixartPreferenceIcon(row.icon, settingsColors) },
                    title = row.title,
                    summary = row.summary,
                    index = index,
                    count = dataRows.size,
                    colors = settingsColors,
                    enabled = row.enabled,
                    onClick = row.onClick,
                    trailing = row.trailing,
                )
            }

            backupMessage?.let {
                Text(
                    it,
                    color = settingsColors.summary,
                    fontSize = 13.sp,
                    letterSpacing = 0.02.em,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            if (cacheCleared || clearDone) {
                Text(
                    if (cacheCleared) "Кэш очищен" else "История очищена",
                    color = settingsColors.summary,
                    fontSize = 13.sp,
                    letterSpacing = 0.02.em,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            versionName?.let {
                Text(
                    "Версия $it",
                    color = settingsColors.summary,
                    fontSize = 13.sp,
                    letterSpacing = 0.02.em,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                )
            }
            Spacer(Modifier.height(GlassBottomClearance))
        }

        AnixartSettingsHeader(
            title = "Настройки",
            colors = settingsColors,
            onBack = { navController.popBackStack() },
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Тема оформления") },
            text = {
                Column {
                    if (halloweenForcedDark) {
                        Text(
                            "На время Хэллоуина тема всегда тёмная. После его отключения вернётся выбранная ранее тема.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    themeOptions.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !halloweenForcedDark) {
                                    scope.launch { app.settingsStore.setThemeMode(mode) }
                                }
                                .tvFocus()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            RadioButton(
                                selected = themeMode == mode,
                                enabled = !halloweenForcedDark,
                                onClick = { scope.launch { app.settingsStore.setThemeMode(mode) } },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Готово")
                }
            },
        )
    }

    if (showHolidayDialog) {
        AlertDialog(
            onDismissRequest = { showHolidayDialog = false },
            title = { Text("Праздники") },
            text = {
                Column {
                    Text(
                        "Выберите праздничную анимацию, которая будет показываться в приложении.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    holidayOptions.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { app.settingsStore.setHolidayTheme(mode) }
                                    showHolidayDialog = false
                                }
                                .tvFocus()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            RadioButton(
                                selected = holidayTheme == mode,
                                onClick = {
                                    scope.launch { app.settingsStore.setHolidayTheme(mode) }
                                    showHolidayDialog = false
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHolidayDialog = false }) {
                    Text("Готово")
                }
            },
        )
    }

    if (showViewDialog) {
        AlertDialog(
            onDismissRequest = { showViewDialog = false },
            title = { Text("Вид") },
            text = {
                Column {
                    val options = when {
                        isTvMode -> viewOptions
                            .filter { it.first == SettingsStore.VIEW_LIST || it.first == SettingsStore.VIEW_GRID3 }
                            .map {
                                if (it.first == SettingsStore.VIEW_GRID3) {
                                    it.copy(second = "Столбцы")
                                } else {
                                    it
                                }
                            }
                        tablet -> viewOptions
                        wideView -> viewOptions.filter {
                            it.first == SettingsStore.VIEW_LIST ||
                                it.first == SettingsStore.VIEW_GRID ||
                                it.first == SettingsStore.VIEW_GRID3
                        }
                        else -> viewOptions.filter {
                            it.first == SettingsStore.VIEW_LIST || it.first == SettingsStore.VIEW_GRID
                        }
                    }
                    options.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { app.settingsStore.setViewMode(mode) }
                                }
                                .tvFocus()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            RadioButton(
                                selected = viewMode == mode,
                                onClick = { scope.launch { app.settingsStore.setViewMode(mode) } },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showViewDialog = false }) {
                    Text("Готово")
                }
            },
        )
    }

    if (showHomeGenreDialog) {
        HomeGenreDialog(
            current = homeGenres,
            colors = settingsColors,
            onDismiss = { showHomeGenreDialog = false },
            onCommit = { genres ->
                scope.launch { app.settingsStore.setHomeGenres(genres) }
            },
        )
    }

    if (showFontDialog) {
        AlertDialog(
            onDismissRequest = { showFontDialog = false },
            title = { Text("Шрифт") },
            text = {
                Column {
                    fontOptions.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { app.settingsStore.setFontScale(mode) }
                                }
                                .tvFocus()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            RadioButton(
                                selected = fontMode == mode,
                                onClick = { scope.launch { app.settingsStore.setFontScale(mode) } },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFontDialog = false }) {
                    Text("Готово")
                }
            },
        )
    }

    if (showWordClippingDialog) {
        AlertDialog(
            onDismissRequest = { showWordClippingDialog = false },
            title = { Text("Предотвращение обрезания слов") },
            text = {
                Column {
                    Text(
                        "Тихий шум не даёт Bluetooth-устройствам обрывать начало слов. " +
                            "Включается, когда громкость ниже выбранного уровня.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    wordClippingOptions.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { app.settingsStore.setPreventWordClipping(mode) }
                                }
                                .tvFocus()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            RadioButton(
                                selected = wordClippingLevel == mode,
                                onClick = { scope.launch { app.settingsStore.setPreventWordClipping(mode) } },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWordClippingDialog = false }) {
                    Text("Готово")
                }
            },
        )
    }

    if (showCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showCacheConfirm = false },
            title = { Text("Очистить кеш?") },
            text = { Text("Временные файлы будут удалены. Скачанные книги и настройки не пострадают.") },
            confirmButton = {
                TextButton(onClick = {
                    showCacheConfirm = false
                    cacheCleared = false
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        }
                        cacheCleared = true
                    }
                }) {
                    Text("Очистить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCacheConfirm = false }) {
                    Text("Отмена")
                }
            },
        )
    }

    pendingRestorePath?.let { path ->
        AlertDialog(
            onDismissRequest = {
                pendingRestorePath = null
                showRestoreConfirm = false
            },
            title = { Text("Восстановить из копии?") },
            text = { Text("Текущие избранное, история и прогресс прослушивания будут заменены данными из выбранного файла.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestorePath = null
                    showRestoreConfirm = false
                    restoreNow(path)
                }) {
                    Text("Восстановить")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingRestorePath = null
                    showRestoreConfirm = false
                }) {
                    Text("Отмена")
                }
            },
        )
    }

    if (showHiddenGenresDialog) {
        HiddenGenresDialog(
            ignoredGenres = ignoredGenres,
            colors = settingsColors,
            onToggle = { name ->
                scope.launch {
                    val existing = ignoredGenres.firstOrNull {
                        app.normalizeGenreName(it) == app.normalizeGenreName(name)
                    }
                    if (existing != null) {
                        app.settingsStore.removeIgnored(IgnoreSection.GENRE, existing)
                    } else {
                        app.settingsStore.addIgnored(IgnoreSection.GENRE, name)
                    }
                }
            },
            onDismiss = { showHiddenGenresDialog = false },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Очистить прогресс?") },
            text = { Text("Сохранённые позиции прослушивания будут удалены безвозвратно.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    scope.launch { app.progressStore.clear() }
                    clearDone = true
                }) {
                    Text("Очистить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

/**
 * Индикатор переключателя внутри строки Anixart: нажатие обрабатывает вся
 * строка, сам виджет остаётся только индикатором и не забирает фокус.
 */
@Composable
private fun SettingsToggleIndicator(
    checked: Boolean,
    isTvMode: Boolean,
    colors: AnixartSettingsColors,
) {
    if (isTvMode) {
        AnixartCheckbox(checked = checked, colors = colors)
    } else {
        AnixartSwitch(checked = checked, colors = colors)
    }
}

/**
 * Выбор жанра, книги которого показываются на главном экране.
 * «Все книги» сбрасывает выбор; жанры берутся из текущего источника.
 */
@Composable
private fun HomeGenreDialog(
    current: List<HomeGenre>,
    colors: AnixartSettingsColors,
    onDismiss: () -> Unit,
    onCommit: (List<HomeGenre>) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    var sourceId by remember { mutableStateOf<String?>(null) }
    var genres by remember { mutableStateOf<List<Genre>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        genres = null
        error = null
        runCatching {
            val source = app.activeSource()
            sourceId = source?.id
            source?.genres()?.distinctBy { it.url }.orEmpty()
        }.onSuccess { genres = it }
            .onFailure { error = it.message ?: "Ошибка загрузки жанров" }
    }
    fun toggle(genre: Genre) {
        val sid = sourceId ?: return
        val key = app.normalizeGenreName(genre.name)
        val updated = if (current.any { app.normalizeGenreName(it.name) == key }) {
            current.filterNot { app.normalizeGenreName(it.name) == key }
        } else {
            current + HomeGenre(sourceId = sid, url = genre.url, name = genre.name)
        }
        onCommit(updated)
    }
    fun removeByName(name: String) {
        val key = app.normalizeGenreName(name)
        onCommit(current.filterNot { app.normalizeGenreName(it.name) == key })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Жанр на главной") },
        text = {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCommit(emptyList()) }
                        .tvFocus()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnixartCheckbox(
                        checked = current.isEmpty(),
                        colors = colors,
                        onCheckedChange = { onCommit(emptyList()) },
                    )
                    Text("Все книги", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
                
                val items = genres
                when {
                    items == null && error == null -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    items != null && items.isEmpty() -> {
                        Text(
                            "Список жанров пуст",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items != null -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            items.forEach { genre ->
                                val checked = current.any { app.normalizeGenreName(it.name) == app.normalizeGenreName(genre.name) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { toggle(genre) }
                                        .tvFocus()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AnixartCheckbox(
                                        checked = checked,
                                        colors = colors,
                                        onCheckedChange = { toggle(genre) },
                                    )
                                    Text(
                                        genre.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            val extra = current.filter { entry ->
                                items.none { app.normalizeGenreName(it.name) == app.normalizeGenreName(entry.name) }
                            }.distinctBy { app.normalizeGenreName(it.name) }
                            if (extra.isNotEmpty()) {
                                
                                Text(
                                    "Выбранные, но отсутствующие в этом источнике",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                extra.forEach { entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { removeByName(entry.name) }
                                            .tvFocus()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AnixartCheckbox(
                                            checked = true,
                                            colors = colors,
                                            onCheckedChange = { removeByName(entry.name) },
                                        )
                                        Text(
                                            entry.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(
                    "Книги отмеченных жанров будут показываться на главном экране вместо всех книг",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        },
    )
}

/**
 * Выбор жанров для скрытия: чекбоксы для множественного выбора.
 * Жанры загружаются из текущего источника (как в [HomeGenreDialog]).
 */
@Composable
private fun HiddenGenresDialog(
    ignoredGenres: Set<String>,
    colors: AnixartSettingsColors,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    var genres by remember { mutableStateOf<List<Genre>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        genres = null
        error = null
        runCatching {
            val source = app.activeSource()
            source?.genres()?.distinctBy { it.url }?.sortedBy { it.name }.orEmpty()
        }.onSuccess { genres = it }
            .onFailure { error = it.message ?: "Ошибка загрузки жанров" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Скрывать жанры") },
        text = {
            Column {
                val items = genres
                when {
                    items == null && error == null -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    items != null && items.isEmpty() -> {
                        Text(
                            "Список жанров пуст",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items != null -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            items.forEach { genre ->
                                val checked = ignoredGenres.any { app.normalizeGenreName(it) == app.normalizeGenreName(genre.name) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggle(genre.name) }
                                        .tvFocus()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AnixartCheckbox(
                                        checked = checked,
                                        colors = colors,
                                        onCheckedChange = { onToggle(genre.name) },
                                    )
                                    Text(
                                        genre.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            val extra = ignoredGenres.filter { name ->
                                items.none { app.normalizeGenreName(it.name) == app.normalizeGenreName(name) }
                            }.sorted()
                            if (extra.isNotEmpty()) {
                                
                                Text(
                                    "Скрытые, но отсутствующие в этом источнике",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                extra.forEach { name ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onToggle(name) }
                                            .tvFocus()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AnixartCheckbox(
                                            checked = true,
                                            colors = colors,
                                            onCheckedChange = { onToggle(name) },
                                        )
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(
                    "Книги отмеченных жанров не будут отображаться",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        },
    )
}
