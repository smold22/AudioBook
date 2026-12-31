package com.yourapp.audiobook.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.yourapp.audiobook.UiModeRouter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

class SettingsStore(context: Context) {

    private val appContext = context.applicationContext

    private val gson = Gson()

    private val changeSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    /** Поток сигналов об изменении настроек (для автосинхронизации). */
    val changes: Flow<Unit> = changeSignal.asSharedFlow()

    private val folderKey = stringPreferencesKey("download_folder")
    private val themeKey = stringPreferencesKey("theme")
    private val sourceKey = stringPreferencesKey("source_id")
    private val resumeOnLaunchKey = booleanPreferencesKey("resume_on_launch")
    private val openPlayerOnLaunchKey = booleanPreferencesKey("open_player_on_launch")
    private val viewModeKey = stringPreferencesKey("view_mode")
    private val fontScaleKey = stringPreferencesKey("font_scale")
    private val hideFemaleAuthorsKey = booleanPreferencesKey("hide_female_authors")
    private val hidePreviewsKey = booleanPreferencesKey("hide_previews")
    private val closeOnBackLongPressKey = booleanPreferencesKey("close_on_back_long_press")
    private val bookOpenEffectKey = booleanPreferencesKey("book_open_effect")
    private val holidayThemeKey = stringPreferencesKey("holiday_theme")
    private val hiddenSourcesKey = stringSetPreferencesKey("hidden_sources")
    private val homeGenresKey = stringPreferencesKey("home_genres")
    private val homeGenreSourceKey = stringPreferencesKey("home_genre_source")
    private val homeGenreUrlKey = stringPreferencesKey("home_genre_url")
    private val homeGenreNameKey = stringPreferencesKey("home_genre_name")
    private val playbackSpeedKey = floatPreferencesKey("playback_speed")

    // Кастомизация интерфейса. Строки (а не числа и не множества) — чтобы
    // snapshotAll/restoreAll переносили их в облако без потери типа.
    private val listDensityKey = stringPreferencesKey("list_density")
    private val playerShowCoverKey = booleanPreferencesKey("player_show_cover")
    private val playerShowTrackTitleKey = booleanPreferencesKey("player_show_track_title")
    private val playerShowRemainingKey = booleanPreferencesKey("player_show_remaining")
    private val navOrderKey = stringPreferencesKey("nav_order")
    private val hiddenSectionsKey = stringPreferencesKey("hidden_sections")
    private val startSectionKey = stringPreferencesKey("start_section")
    private val sleepTimerFadeKey = intPreferencesKey("sleep_timer_fade_seconds")
    private val preventWordClippingKey = intPreferencesKey("prevent_word_clipping")

    val downloadFolder: Flow<String?> =
        appContext.settingsDataStore.data.map { it[folderKey] }

    val themeMode: Flow<String> =
        appContext.settingsDataStore.data.map { it[themeKey] ?: THEME_SYSTEM }

    val selectedSourceId: Flow<String?> =
        appContext.settingsDataStore.data.map { it[sourceKey] }

    val resumeOnLaunch: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[resumeOnLaunchKey] ?: false }

    val openPlayerOnLaunch: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[openPlayerOnLaunchKey] ?: false }

    val viewMode: Flow<String> =
        appContext.settingsDataStore.data.map { it[viewModeKey] ?: VIEW_LIST }

    val fontScale: Flow<String> =
        appContext.settingsDataStore.data.map { it[fontScaleKey] ?: FONT_MEDIUM }

    val hideFemaleAuthors: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[hideFemaleAuthorsKey] ?: false }

    val hidePreviews: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[hidePreviewsKey] ?: false }

    val closeOnBackLongPress: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[closeOnBackLongPressKey] ?: false }

    /** Анимация раскрытия книги при переходе на экран книги. */
    val bookOpenEffect: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[bookOpenEffectKey] ?: true }

    /** Праздничная тема: авто по дате, Новый год, Хэллоуин или выключено. */
    val holidayTheme: Flow<String> =
        appContext.settingsDataStore.data.map { it[holidayThemeKey] ?: HOLIDAY_AUTO }

    /** Режим управления всегда определяется типом устройства, без ручной настройки. */
    val uiMode: Flow<String> = flowOf(
        if (UiModeRouter.isTvDevice(appContext)) UI_MODE_TV else UI_MODE_TOUCH,
    )

    /** Идентификаторы скрытых источников. */
    val hiddenSources: Flow<Set<String>> =
        appContext.settingsDataStore.data.map { it[hiddenSourcesKey].orEmpty() }

    /** Жанры, книги которых показываются на главном экране (пустой список — все книги). */
    val homeGenres: Flow<List<HomeGenre>> =
        appContext.settingsDataStore.data.map { prefs ->
            prefs[homeGenresKey]?.let { raw ->
                runCatching {
                    gson.fromJson<List<HomeGenre>>(
                        raw,
                        object : TypeToken<List<HomeGenre>>() {}.type,
                    )
                }.getOrNull()
            } ?: prefs[homeGenreSourceKey]?.let { sourceId ->
                prefs[homeGenreUrlKey]?.let { url ->
                    prefs[homeGenreNameKey]?.let { name ->
                        listOf(HomeGenre(sourceId = sourceId, url = url, name = name))
                    }
                }
            } ?: emptyList()
        }

    /** Запомненная скорость воспроизведения (по умолчанию 1x). */
    val playbackSpeed: Flow<Float> =
        appContext.settingsDataStore.data.map { it[playbackSpeedKey] ?: 1f }

    suspend fun setPlaybackSpeed(speed: Float) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[playbackSpeedKey] = speed
        }
        changeSignal.emit(Unit)
    }

    suspend fun setResumeOnLaunch(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[resumeOnLaunchKey] = enabled
        }
        changeSignal.emit(Unit)
    }

    suspend fun setOpenPlayerOnLaunch(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[openPlayerOnLaunchKey] = enabled
        }
        changeSignal.emit(Unit)
    }

    suspend fun setViewMode(mode: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[viewModeKey] = mode
        }
        changeSignal.emit(Unit)
    }

    /** Плотность списков: [DENSITY_COMPACT], [DENSITY_NORMAL], [DENSITY_SPACIOUS]. */
    val listDensity: Flow<String> =
        appContext.settingsDataStore.data.map { it[listDensityKey] ?: DENSITY_NORMAL }

    val playerShowCover: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[playerShowCoverKey] ?: true }

    val playerShowTrackTitle: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[playerShowTrackTitleKey] ?: true }

    val playerShowRemaining: Flow<Boolean> =
        appContext.settingsDataStore.data.map { it[playerShowRemainingKey] ?: true }

    /** Порядок разделов нижней навигации, маршруты через [SECTION_SEPARATOR]. */
    val navOrder: Flow<String> =
        appContext.settingsDataStore.data.map { it[navOrderKey] ?: "" }

    /** Скрытые разделы нижней навигации, маршруты через [SECTION_SEPARATOR]. */
    val hiddenSections: Flow<String> =
        appContext.settingsDataStore.data.map { it[hiddenSectionsKey] ?: "" }

    /** Маршрут раздела, открываемого при запуске. */
    val startSection: Flow<String> =
        appContext.settingsDataStore.data.map { it[startSectionKey] ?: "" }

    /** Длина затухания перед остановкой по таймеру сна, секунды. 0 — выключено. */
    val sleepTimerFadeSeconds: Flow<Int> =
        appContext.settingsDataStore.data.map { it[sleepTimerFadeKey] ?: 0 }

    suspend fun setSleepTimerFadeSeconds(seconds: Int) {
        appContext.settingsDataStore.edit { prefs -> prefs[sleepTimerFadeKey] = seconds }
        changeSignal.emit(Unit)
    }

    /**
     * Уровень фонового шума, предотвращающего обрезание слов на некоторых
     * Bluetooth-устройствах. 0 — выключено; остальные значения 7/14/28/56
     * задают громкость шума в процентах (как в Smart Audio Book Player).
     */
    val preventWordClipping: Flow<Int> =
        appContext.settingsDataStore.data.map { it[preventWordClippingKey] ?: WORD_CLIPPING_OFF }

    suspend fun setPreventWordClipping(level: Int) {
        appContext.settingsDataStore.edit { prefs -> prefs[preventWordClippingKey] = level }
        changeSignal.emit(Unit)
    }

    suspend fun setListDensity(density: String) {
        appContext.settingsDataStore.edit { prefs -> prefs[listDensityKey] = density }
        changeSignal.emit(Unit)
    }

    suspend fun setPlayerShowCover(show: Boolean) {
        appContext.settingsDataStore.edit { prefs -> prefs[playerShowCoverKey] = show }
        changeSignal.emit(Unit)
    }

    suspend fun setPlayerShowTrackTitle(show: Boolean) {
        appContext.settingsDataStore.edit { prefs -> prefs[playerShowTrackTitleKey] = show }
        changeSignal.emit(Unit)
    }

    suspend fun setPlayerShowRemaining(show: Boolean) {
        appContext.settingsDataStore.edit { prefs -> prefs[playerShowRemainingKey] = show }
        changeSignal.emit(Unit)
    }

    suspend fun setNavOrder(routes: List<String>) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[navOrderKey] = routes.joinToString(SECTION_SEPARATOR)
        }
        changeSignal.emit(Unit)
    }

    suspend fun setHiddenSections(routes: Set<String>) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[hiddenSectionsKey] = routes.sorted().joinToString(SECTION_SEPARATOR)
        }
        changeSignal.emit(Unit)
    }

    suspend fun setStartSection(route: String) {
        appContext.settingsDataStore.edit { prefs -> prefs[startSectionKey] = route }
        changeSignal.emit(Unit)
    }

    suspend fun setFontScale(mode: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[fontScaleKey] = mode
        }
        changeSignal.emit(Unit)
    }

    suspend fun setHideFemaleAuthors(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[hideFemaleAuthorsKey] = enabled
        }
        changeSignal.emit(Unit)
    }

    suspend fun setHidePreviews(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[hidePreviewsKey] = enabled
        }
        changeSignal.emit(Unit)
    }

    suspend fun setCloseOnBackLongPress(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[closeOnBackLongPressKey] = enabled
        }
        changeSignal.emit(Unit)
    }

    suspend fun setBookOpenEffect(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[bookOpenEffectKey] = enabled
        }
        changeSignal.emit(Unit)
    }

    suspend fun setHolidayTheme(mode: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[holidayThemeKey] = mode
        }
        changeSignal.emit(Unit)
    }

    suspend fun hiddenSourceIds(): Set<String> =
        appContext.settingsDataStore.data.first()[hiddenSourcesKey].orEmpty()

    suspend fun setHomeGenres(genres: List<HomeGenre>) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[homeGenresKey] = gson.toJson(genres)
            prefs.remove(homeGenreSourceKey)
            prefs.remove(homeGenreUrlKey)
            prefs.remove(homeGenreNameKey)
        }
        changeSignal.emit(Unit)
    }

    suspend fun currentSourceId(): String? =
        appContext.settingsDataStore.data.first()[sourceKey]

    suspend fun setSourceId(id: String?) {
        appContext.settingsDataStore.edit { prefs ->
            if (id == null) prefs.remove(sourceKey) else prefs[sourceKey] = id
        }
        changeSignal.emit(Unit)
    }

    suspend fun currentDownloadFolder(): String? =
        appContext.settingsDataStore.data.first()[folderKey]

    suspend fun setDownloadFolder(uri: String?) {
        appContext.settingsDataStore.edit { prefs ->
            if (uri == null) prefs.remove(folderKey) else prefs[folderKey] = uri
        }
    }

    suspend fun saveDownloadedBook(bookKey: String, folder: String, metaJson: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[stringPreferencesKey("$bookFolderPrefix$bookKey")] = folder
            prefs[stringPreferencesKey("$bookMetaPrefix$bookKey")] = metaJson
        }
    }

    suspend fun downloadedBooks(): Map<String, String> {
        val prefs = appContext.settingsDataStore.data.first()
        val bookKeys = prefs.asMap().keys
            .mapNotNull { it.name.takeIf { name -> name.startsWith(bookFolderPrefix) } }
            .map { it.removePrefix(bookFolderPrefix) }
        return buildMap {
            bookKeys.forEach { bookKey ->
                prefs[stringPreferencesKey("$bookFolderPrefix$bookKey")]?.let { folder ->
                    put(bookKey, folder)
                }
            }
        }
    }

    suspend fun bookMeta(bookKey: String): String? =
        appContext.settingsDataStore.data.first()[stringPreferencesKey("$bookMetaPrefix$bookKey")]

    suspend fun legacyDownloadedKeys(): Set<String> {
        val prefs = appContext.settingsDataStore.data.first()
        return buildSet {
            prefs.asMap().forEach { (key, _) ->
                val name = key.name
                if (name.startsWith("downloaded:") && prefs[booleanPreferencesKey(name)] == true) {
                    add(name.removePrefix("downloaded:"))
                }
            }
        }
    }

    suspend fun removeLegacyDownloadedKey(bookKey: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs.remove(booleanPreferencesKey("downloaded:$bookKey"))
        }
    }

    suspend fun removeDownloadedBook(bookKey: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs.remove(stringPreferencesKey("$bookFolderPrefix$bookKey"))
            prefs.remove(stringPreferencesKey("$bookMetaPrefix$bookKey"))
            prefs.remove(stringPreferencesKey("$bookTracksPrefix$bookKey"))
        }
    }

    suspend fun saveBookMeta(bookKey: String, metaJson: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[stringPreferencesKey("$bookMetaPrefix$bookKey")] = metaJson
        }
    }

    /** Имена файлов треков, скачанных отдельно (по одному). */
    suspend fun downloadedTrackNames(): Map<String, Set<String>> {
        val prefs = appContext.settingsDataStore.data.first()
        return buildMap {
            prefs.asMap().keys.forEach { key ->
                val name = key.name
                if (name.startsWith(bookTracksPrefix)) {
                    val bookKey = name.removePrefix(bookTracksPrefix)
                    put(
                        bookKey,
                        prefs[stringPreferencesKey(name)]
                            .orEmpty()
                            .split(SET_ITEM_SEPARATOR)
                            .filter { it.isNotEmpty() }
                            .toSet(),
                    )
                }
            }
        }
    }

    suspend fun saveDownloadedTracks(bookKey: String, names: Set<String>) {
        appContext.settingsDataStore.edit { prefs ->
            if (names.isEmpty()) {
                prefs.remove(stringPreferencesKey("$bookTracksPrefix$bookKey"))
            } else {
                prefs[stringPreferencesKey("$bookTracksPrefix$bookKey")] =
                    names.joinToString(SET_ITEM_SEPARATOR)
            }
        }
    }

    suspend fun setThemeMode(mode: String) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[themeKey] = mode
        }
        changeSignal.emit(Unit)
    }

    fun ignoredFlow(section: IgnoreSection): Flow<Set<String>> =
        appContext.settingsDataStore.data.map { it[stringSetPreferencesKey(section.key)].orEmpty() }

    suspend fun ignored(section: IgnoreSection): Set<String> =
        appContext.settingsDataStore.data.first()[stringSetPreferencesKey(section.key)].orEmpty()

    suspend fun addIgnored(section: IgnoreSection, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return
        val key = stringSetPreferencesKey(section.key)
        appContext.settingsDataStore.edit { prefs ->
            prefs[key] = prefs[key].orEmpty() + trimmed
        }
        changeSignal.emit(Unit)
    }

    suspend fun removeIgnored(section: IgnoreSection, value: String) {
        val key = stringSetPreferencesKey(section.key)
        appContext.settingsDataStore.edit { prefs ->
            prefs[key] = prefs[key].orEmpty() - value
        }
        changeSignal.emit(Unit)
    }

    /** Настройки, которые являются локальными для устройства и НЕ должны синхронизироваться через облако. */
    private val localOnlyKeys = setOf(
        downloadFolderName,
        sourceKey.name,
        hiddenSourcesKey.name,
        homeGenresKey.name,
        homeGenreSourceKey.name,
        homeGenreUrlKey.name,
        homeGenreNameKey.name,
        IgnoreSection.GENRE.key,
        IgnoreSection.AUTHOR.key,
        IgnoreSection.READER.key,
    )

    /** Снимок всех синхронизируемых настроек (без путей к скачанным файлам и локальных источников/жанров). */
    suspend fun snapshotAll(): Map<String, String> {
        val prefs = appContext.settingsDataStore.data.first()
        val result = mutableMapOf<String, String>()
        prefs.asMap().forEach { (key, value) ->
            val name = key.name
            if (name in localOnlyKeys || name.startsWith(bookFolderPrefix) ||
                name.startsWith(bookMetaPrefix) || name.startsWith(bookTracksPrefix)
            ) {
                return@forEach
            }
            when (value) {
                is String -> result[name] = value
                is Boolean -> result[name] = value.toString()
                is Set<*> -> result[name] = value.joinToString(SET_ITEM_SEPARATOR)
                else -> Unit
            }
        }
        return result
    }

    /** Применяет снимок настроек, пропуская ключи, специфичные для устройства. */
    suspend fun restoreAll(snapshot: Map<String, String>) {
        if (snapshot.isEmpty()) return
        appContext.settingsDataStore.edit { prefs ->
            snapshot.forEach { (name, value) ->
                if (name in localOnlyKeys || name.startsWith(bookFolderPrefix) ||
                    name.startsWith(bookMetaPrefix) || name.startsWith(bookTracksPrefix)
                ) {
                    return@forEach
                }
                when (name) {
                    resumeOnLaunchKey.name, openPlayerOnLaunchKey.name, hideFemaleAuthorsKey.name, hidePreviewsKey.name,
                    closeOnBackLongPressKey.name, bookOpenEffectKey.name,
                    playerShowCoverKey.name, playerShowTrackTitleKey.name,
                    playerShowRemainingKey.name ->
                        prefs[booleanPreferencesKey(name)] = value.toBooleanStrictOrNull() ?: false
                    // Иначе число ляжет в строковый ключ, и при чтении
                    // DataStore посчитает типы несовместимыми.
                    sleepTimerFadeKey.name, preventWordClippingKey.name ->
                        prefs[intPreferencesKey(name)] = value.toIntOrNull() ?: 0
                    else -> prefs[stringPreferencesKey(name)] = value
                }
            }
        }
        changeSignal.emit(Unit)
    }

    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"

        const val VIEW_LIST = "list"
        const val VIEW_GRID = "grid"
        const val VIEW_GRID3 = "grid3"
        const val VIEW_GRID4 = "grid4"
        const val VIEW_GRID5 = "grid5"
        const val VIEW_GRID6 = "grid6"

        const val FONT_SMALL = "small"
        const val FONT_MEDIUM = "medium"
        const val FONT_LARGE = "large"
        const val FONT_VERY_LARGE = "very_large"

        const val UI_MODE_AUTO = "auto"
        const val UI_MODE_TOUCH = "touch"
        const val UI_MODE_TV = "tv"

        const val HOLIDAY_AUTO = "auto"
        const val HOLIDAY_NEW_YEAR = "new_year"
        const val HOLIDAY_HALLOWEEN = "halloween"
        const val HOLIDAY_NONE = "none"

        /** Уровни предотвращения обрезания слов (соответствуют Smart Audio Book Player). */
        const val WORD_CLIPPING_OFF = 0
        const val WORD_CLIPPING_QUIET = 7
        const val WORD_CLIPPING_MEDIUM = 14
        const val WORD_CLIPPING_LOUD = 28
        const val WORD_CLIPPING_VERY_LOUD = 56
        val WORD_CLIPPING_LEVELS = listOf(
            WORD_CLIPPING_OFF,
            WORD_CLIPPING_QUIET,
            WORD_CLIPPING_MEDIUM,
            WORD_CLIPPING_LOUD,
            WORD_CLIPPING_VERY_LOUD,
        )

        const val DENSITY_COMPACT = "density_compact"
        const val DENSITY_NORMAL = "density_normal"
        const val DENSITY_SPACIOUS = "density_spacious"

        private const val SET_ITEM_SEPARATOR = "\u0001"

        /** Разделитель маршрутов в списках разделов нижней навигации. */
        const val SECTION_SEPARATOR = ","

        const val downloadFolderName = "download_folder"
        const val bookFolderPrefix = "bookFolder:"
        const val bookMetaPrefix = "bookMeta:"
        const val bookTracksPrefix = "bookTracks:"
    }
}

enum class IgnoreSection(val key: String, val label: String) {
    GENRE("ignored_genres", "Жанры"),
    AUTHOR("ignored_authors", "Авторы"),
    READER("ignored_readers", "Чтецы"),
}

/** Жанр, отображаемый на главном экране: источник, ссылка и название. */
data class HomeGenre(
    val sourceId: String,
    val url: String,
    val name: String,
)
