package com.yourapp.audiobook.download

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.documentfile.provider.DocumentFile
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.LauncherActivity
import com.yourapp.audiobook.R
import com.yourapp.audiobook.player.stripRefParam
import com.yourapp.audiobook.source.api.AudioTrack
import com.yourapp.audiobook.source.extra.PatephoneSession
import com.yourapp.audiobook.source.extra.USER_AGENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Proxy
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentBookKey: String? = null
    private var currentTrackIndex: Int? = null
    private var pendingBookKey: String? = null

    /** Нейтральный клиент без Referer: CDN разных источников могут блокировать чужие referer. */
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        // Игнорируем системный HTTP-прокси (см. buildClient в source-extra).
        .proxy(Proxy.NO_PROXY)
        .addInterceptor { chain ->
            val original = chain.request()
            val request = original.newBuilder()
                .apply {
                    // Не перетираем User-Agent, если его задал источник (Patephone CDN).
                    if (original.header("User-Agent") == null) {
                        header("User-Agent", USER_AGENT)
                    }
                }
                .build()
            chain.proceed(request)
        }
        .build()

    /**
     * Отдельный клиент для HLS-сегментов: держим в пуле достаточно keep-alive соединений,
     * чтобы параллельные запросы не пересоздавали TCP-соединение каждый раз.
     */
    private val hlsClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectionPool(ConnectionPool(HLS_PARALLELISM * 2, 30, TimeUnit.SECONDS))
            .build()
    }

    /**
     * Клиент для многопоточной Range-загрузки обычных треков: короткий read timeout,
     * чтобы зависший кусок файла быстро перезапрашивался, и большой пул соединений.
     */
    private val rangeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            // На CDN с HTTP/2 часть stream'ов может зависать; по HTTP/1.1
            // каждый chunk идёт отдельным keep-alive соединением и стабильнее.
            .protocols(listOf(Protocol.HTTP_1_1))
            .readTimeout(RANGE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .connectionPool(
                ConnectionPool(HTTP_RANGE_PARALLELISM * TRACK_PARALLELISM * 2, 30, TimeUnit.SECONDS),
            )
            .build()
    }

    private val manager get() = (application as AudioBookApplication).downloadManager
    private val registry get() = (application as AudioBookApplication).sourceRegistry
    private val settings get() = (application as AudioBookApplication).settingsStore
    private val torrentManager get() = (application as AudioBookApplication).torrentManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DOWNLOAD -> {
                val bookKey = intent.getStringExtra(EXTRA_BOOK_KEY)
                if (bookKey == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (currentBookKey != null) {
                    pendingBookKey = bookKey
                    return START_STICKY
                }
                currentTrackIndex = intent.getIntExtra(EXTRA_TRACK_INDEX, -1).takeIf { it >= 0 }
                startDownload(bookKey)
            }
            ACTION_CANCEL -> {
                pendingBookKey = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun startDownload(bookKey: String) {
        currentBookKey = bookKey
        startForeground(
            DownloadManager.NOTIFICATION_ID,
            buildNotification(
                title = "Подготовка скачивания…",
                text = "Загрузка книги",
                percent = null,
                indeterminate = true,
                ongoing = true,
            ),
        )
        serviceScope.launch { runDownload(bookKey) }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        currentBookKey = null
        currentTrackIndex = null
        torrentManager.cancelAll()
        super.onDestroy()
    }

    private suspend fun runDownload(bookKey: String) {
        var bookTitle = ""
        try {
            val sourceId = bookKey.substringBefore(":")
            val bookId = bookKey.substringAfter(":")
            val source = registry.get(sourceId) ?: throw IOException("Источник скачивания не найден")
            val details = source.getBookDetails(source.urlForId(bookId))
            bookTitle = details.book.title
            val folderUri = settings.currentDownloadFolder()?.let(Uri::parse)
            val folderRef = folderUri?.toString() ?: DownloadManager.APP_FOLDER
            val torrentUrl = details.torrentUrl
            if (source.supportsTorrent() && torrentUrl != null) {
                runTorrentDownload(bookKey, source, torrentUrl, details, bookTitle, folderUri, folderRef)
                return
            }
            val storage = DownloadStorage(this, folderUri, bookTitle)
            val tracks = details.tracks
            if (tracks.isEmpty()) throw IOException("В книге нет доступных аудиофайлов")

            val trackIndex = currentTrackIndex
            if (trackIndex != null) {
                runSingleTrackDownload(bookKey, details, bookTitle, folderUri, trackIndex)
                return
            }

            val total = tracks.size
            if (manager.isCancelling(bookKey)) {
                manager.cancelFinished(bookKey)
                return
            }
            val missing = tracks.indices.filter { !storage.exists(it, tracks[it]) }
            var done = 0
            for (index in tracks.indices) {
                if (index in missing) continue
                done += 1
                manager.recordTrackDownloaded(bookKey, trackFileName(index, tracks[index]))
            }
            if (missing.isNotEmpty()) {
                downloadTracksParallel(bookKey, bookTitle, tracks, storage, missing, done)
            } else {
                manager.setState(
                    bookKey,
                    DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = 100, tracksDone = done, tracksTotal = total),
                )
            }

            manager.finishDownload(bookKey, folderRef, OfflineMeta.encode(details))
            updateNotification(
                title = "Книга скачана",
                text = bookTitle,
                percent = 100,
                indeterminate = false,
                ongoing = false,
            )
            stopForeground(STOP_FOREGROUND_DETACH)
        } catch (cancelException: CancellationException) {
            if (manager.isCancelling(bookKey)) {
                manager.cancelFinished(bookKey)
            } else {
                manager.setState(bookKey, DownloadState(bookKey, DownloadStatus.ERROR, errorMessage = "Скачивание прервано"))
            }
            throw cancelException
        } catch (e: Exception) {
            if (manager.isCancelling(bookKey)) {
                manager.cancelFinished(bookKey)
            } else {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "Не удалось скачать книгу"
                manager.setState(bookKey, DownloadState(bookKey, DownloadStatus.ERROR, errorMessage = message))
                updateNotification(
                    title = "Ошибка скачивания",
                    text = "$bookTitle ${message}".trim(),
                    percent = null,
                    indeterminate = false,
                    ongoing = false,
                )
                stopForeground(STOP_FOREGROUND_DETACH)
            }
        } finally {
            currentBookKey = null
            currentTrackIndex = null
            val next = pendingBookKey
            pendingBookKey = null
            if (next != null) {
                startDownload(next)
            } else {
                stopSelf()
            }
        }
    }

    /**
     * Параллельное скачивание недостающих треков книги (до [TRACK_PARALLELISM]
     * треков одновременно) с общим прогрессом по книге. Внутри каждого трека
     * дополнительно работает многопоточная Range-загрузка (см. [downloadHttpTrackAttempt]).
     */
    private suspend fun downloadTracksParallel(
        bookKey: String,
        bookTitle: String,
        tracks: List<AudioTrack>,
        storage: DownloadStorage,
        missing: List<Int>,
        alreadyDone: Int,
    ) {
        val total = tracks.size
        val missingSet = missing.toSet()
        val percents = IntArray(total) { if (it in missingSet) 0 else 100 }
        val lock = Any()
        val persistMutex = Mutex()
        var completed = alreadyDone
        var lastOverall = -1

        fun progressText(overall: Int): String =
            if (total == 1) "$bookTitle · $overall%"
            else "$bookTitle · готово $completed из $total · $overall%"

        fun reportProgress(index: Int, percent: Int) {
            synchronized(lock) {
                val clamped = percent.coerceIn(0, 100)
                if (clamped <= percents[index]) return
                percents[index] = clamped
                val overall = percents.sum() / total
                if (overall <= lastOverall) return
                lastOverall = overall
                manager.setState(
                    bookKey,
                    DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = overall, tracksDone = completed, tracksTotal = total, trackIndex = index),
                )
                updateNotification(
                    title = "Скачивание книги",
                    text = progressText(overall),
                    percent = overall,
                    indeterminate = false,
                    ongoing = true,
                )
            }
        }

        suspend fun reportTrackDone(index: Int) {
            persistMutex.withLock {
                manager.recordTrackDownloaded(bookKey, trackFileName(index, tracks[index]))
            }
            synchronized(lock) {
                percents[index] = 100
                completed += 1
                val overall = percents.sum() / total
                lastOverall = maxOf(lastOverall, overall)
                manager.setState(
                    bookKey,
                    DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = overall, tracksDone = completed, tracksTotal = total),
                )
                updateNotification(
                    title = "Скачивание книги",
                    text = progressText(overall),
                    percent = overall,
                    indeterminate = false,
                    ongoing = true,
                )
            }
        }

        val initialOverall = percents.sum() / total
        lastOverall = initialOverall
        manager.setState(
            bookKey,
            DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = initialOverall, tracksDone = completed, tracksTotal = total),
        )
        updateNotification(
            title = "Скачивание книги",
            text = progressText(initialOverall),
            percent = initialOverall,
            indeterminate = false,
            ongoing = true,
        )

        val semaphore = Semaphore(TRACK_PARALLELISM)
        coroutineScope {
            missing.forEach { index ->
                launch {
                    semaphore.withPermit {
                        downloadTrackFile(httpClient, storage, index, tracks[index]) { percent ->
                            reportProgress(index, percent)
                        }
                    }
                    reportTrackDone(index)
                }
            }
        }
    }

    /** Скачивание одного трека книги в её папку (без пометки книги полностью скачанной). */
    private suspend fun runSingleTrackDownload(
        bookKey: String,
        details: com.yourapp.audiobook.source.api.BookDetails,
        bookTitle: String,
        folderUri: Uri?,
        trackIndex: Int,
    ) {
        if (trackIndex !in details.tracks.indices) throw IOException("Трек недоступен")
        val track = details.tracks[trackIndex]
        val storage = DownloadStorage(this, folderUri, bookTitle)
        updateNotification(
            title = "Скачивание трека",
            text = "$bookTitle · ${track.title}",
            percent = null,
            indeterminate = true,
            ongoing = true,
        )
        downloadTrackFile(httpClient, storage, trackIndex, track) { percent ->
            manager.setState(
                bookKey,
                DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = percent, tracksDone = 1, tracksTotal = 1, trackIndex = trackIndex),
            )
            updateNotification(
                title = "Скачивание трека",
                text = "${track.title} · $percent%",
                percent = percent,
                indeterminate = false,
                ongoing = true,
            )
        }
        manager.finishTrackDownload(bookKey, trackFileName(trackIndex, track), OfflineMeta.encode(details))
        updateNotification("Трек скачан", track.title, percent = 100, indeterminate = false, ongoing = false)
        stopForeground(STOP_FOREGROUND_DETACH)
    }

    private suspend fun downloadTrackFile(
        client: OkHttpClient,
        storage: DownloadStorage,
        index: Int,
        track: AudioTrack,
        onProgress: (Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val hls = isHlsUrl(track.url)
        var attempt = 0
        while (true) {
            attempt++
            try {
                if (hls) {
                    downloadHlsTrackAttempt(hlsClient, storage, index, track, onProgress)
                } else {
                    downloadHttpTrackAttempt(client, storage, index, track, onProgress)
                }
                return@withContext
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt >= MAX_TRACK_ATTEMPTS) throw e
                delay(RETRY_BACKOFF_MS * attempt)
            }
        }
    }

    /** Скачивание HLS-трека: плейлист, затем сегменты конвейером с сохранением в один файл. */
    private suspend fun downloadHlsTrackAttempt(
        client: OkHttpClient,
        storage: DownloadStorage,
        index: Int,
        track: AudioTrack,
        onProgress: (Int) -> Unit,
    ) {
        val (mediaPlaylistUrl, playlistText) = loadHlsMediaPlaylist(client, track.url)
        val segmentUrls = parseHlsSegmentUrls(playlistText, mediaPlaylistUrl)
        if (segmentUrls.isEmpty()) throw IOException("Плейлист HLS не содержит сегментов «${track.title}»")

        // Возобновление HLS-загрузки после обрыва пока не поддерживается — начинаем с нуля.
        storage.deletePart(index, track)
        onProgress(0)
        val total = segmentUrls.size
        val parallel = minOf(HLS_PARALLELISM, total)
        val nextIndex = AtomicInteger(0)
        // ADTS-сегменты сразу упаковываем в M4A: иначе плеер не знает
        // длительность и не даёт перематывать скачанный файл.
        val muxFile = storage.createHlsOutputFile(index, track)
        val writer = AdtsM4aWriter(muxFile)
        try {
            var written = 0
            var lastPercent = -1
            // Готовые сегменты ждут записи по порядку; capacity ограничивает память.
            val ready = Channel<Pair<Int, ByteArray>>(capacity = parallel * 2)
            // Блокирующие HTTP-запросы выносим в отдельный пул потоков: Dispatchers.IO
            // ограничен 64 потоками, и 64 воркера могли бы занять их все,
            // не давая работать сборщику сегментов.
            val fetchThreadSeq = AtomicInteger(0)
            val fetchDispatcher = Executors.newFixedThreadPool(parallel) { runnable ->
                Thread(runnable, "hls-fetch-${fetchThreadSeq.getAndIncrement()}").apply { isDaemon = true }
            }.asCoroutineDispatcher()
            try {
                coroutineScope {
                    val workers = List(parallel) {
                        launch(fetchDispatcher) {
                            while (true) {
                                if (currentBookKey?.let { manager.isCancelling(it) } == true) {
                                    throw CancellationException("Скачивание отменено")
                                }
                                val segIndex = nextIndex.getAndIncrement()
                                if (segIndex >= total) break
                                val bytes = fetchHlsBytes(
                                    client,
                                    segmentUrls[segIndex],
                                    "сегмент ${segIndex + 1}/$total",
                                )
                                ready.send(segIndex to bytes)
                            }
                        }
                    }
                    launch {
                        try {
                            workers.joinAll()
                        } finally {
                            ready.close()
                        }
                    }
                    val pending = HashMap<Int, ByteArray>()
                    for ((segIndex, bytes) in ready) {
                        pending[segIndex] = bytes
                        while (true) {
                            val nextBytes = pending.remove(written) ?: break
                            writer.feed(nextBytes)
                            written += 1
                            val percent = (written * 100 / total).coerceIn(0, 99)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            } finally {
                fetchDispatcher.close()
            }
            if (written != total) {
                throw IOException("Скачано только $written из $total сегментов «${track.title}»")
            }
            writer.finish()
            storage.publishHlsOutput(index, track, muxFile)
        } catch (e: Throwable) {
            writer.abort()
            runCatching { if (muxFile.exists()) muxFile.delete() }
            throw e
        }
        onProgress(100)
    }

    /** Загружает HLS-плейлист; если это master-плейлист, переходит к первому варианту. */
    private suspend fun loadHlsMediaPlaylist(client: OkHttpClient, url: String): Pair<String, String> {
        var current = url
        var text = String(fetchHlsBytes(client, current, "HLS-плейлист"), Charsets.UTF_8)
        repeat(MAX_HLS_MASTER_DEPTH) {
            val variant = findMasterVariant(text, current) ?: return current to text
            current = variant
            text = String(fetchHlsBytes(client, current, "HLS-плейлист"), Charsets.UTF_8)
        }
        return current to text
    }

    private fun findMasterVariant(text: String, playlistUrl: String): String? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        for (i in lines.indices) {
            if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                val next = lines.drop(i + 1).firstOrNull { !it.startsWith("#") } ?: return null
                return resolveUrl(playlistUrl, next)
            }
        }
        return null
    }

    private fun parseHlsSegmentUrls(text: String, playlistUrl: String): List<String> {
        val result = mutableListOf<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                if (line.startsWith("#EXT-X-MAP")) {
                    throw IOException("HLS-поток в формате fMP4 пока не поддерживается")
                }
                if ((line.startsWith("#EXT-X-KEY") || line.startsWith("#EXT-X-SESSION-KEY")) &&
                    !line.contains("METHOD=NONE", ignoreCase = true)
                ) {
                    throw IOException("Зашифрованный HLS-поток не поддерживается")
                }
                continue
            }
            result += resolveUrl(playlistUrl, line)
        }
        return result
    }

    private fun resolveUrl(base: String, ref: String): String {
        val baseUrl = base.toHttpUrlOrNull() ?: throw IOException("Некорректный URL HLS: $base")
        return baseUrl.resolve(ref)?.toString() ?: throw IOException("Некорректная ссылка в HLS: $ref")
    }

    /** Запрос HLS-ресурса (плейлист/сегмент) с заголовками сессии Patephone и обновлением токенов. */
    private suspend fun fetchHlsBytes(client: OkHttpClient, url: String, label: String): ByteArray {
        var adRefreshed = false
        var authRefreshed = false
        while (true) {
            if (currentBookKey?.let { manager.isCancelling(it) } == true) {
                throw CancellationException("Скачивание отменено")
            }
            val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("Некорректный URL HLS: $url")
            val patephone = isPatephoneHost(httpUrl.host)
            val request = Request.Builder()
                .url(httpUrl)
                .apply {
                    if (patephone) {
                        PatephoneSession.playbackHeaders().forEach { (name, value) -> header(name, value) }
                    }
                }
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bytes = response.body?.bytes()
                    if (bytes == null || bytes.isEmpty()) throw IOException("Пустой ответ при скачивании «$label»")
                    return bytes
                }
                val code = response.code
                if (patephone && code == 400 && !adRefreshed) {
                    adRefreshed = true
                    PatephoneSession.invalidateAd()
                    continue
                }
                if (patephone && (code == 401 || code == 403) && !authRefreshed) {
                    authRefreshed = true
                    if (code == 401) PatephoneSession.invalidateAuth() else PatephoneSession.invalidateAd()
                    continue
                }
                throw IOException("HTTP $code при скачивании «$label»")
            }
        }
    }

    private fun isPatephoneHost(host: String): Boolean =
        host == "patephone.com" || host.endsWith(".patephone.com")

    /**
     * Скачивание обычного HTTP-трека (mp3 и т.п.).
     *
     * Свежий файл сначала пробуется качать частями (Range) в несколько соединений
     * через [downloadHttpParallel]; если сервер Range не поддерживает или файл
     * маленький — обычным одним потоком с докачкой через `.part`.
     */
    private suspend fun downloadHttpTrackAttempt(
        client: OkHttpClient,
        storage: DownloadStorage,
        index: Int,
        track: AudioTrack,
        onProgress: (Int) -> Unit,
    ) {
        val (cleanUrl, ref) = Uri.parse(track.url).stripRefParam()
        val url = cleanUrl.toString()
        val resumeFrom = storage.partLength(index, track)
        if (resumeFrom > 0) {
            downloadHttpSingle(client, storage, index, track, url, ref, resumeFrom, onProgress)
            return
        }
        // Короткий пробный запрос: узнаём итоговый размер и поддержку Range.
        var total = -1L
        val probe = buildAudioRequest(url, ref, range = "bytes=0-0").build()
        client.newCall(probe).execute().use { response ->
            when (response.code) {
                206 -> {
                    val range = parseContentRange(response.header("Content-Range"))
                    if (range == null || range.start != 0L || range.total <= 0L) {
                        // Непонятный Content-Range — качаем одним потоком.
                        downloadHttpSingle(client, storage, index, track, url, ref, 0L, onProgress)
                        return
                    }
                    total = range.total
                }
                200 -> {
                    // Сервер проигнорировал Range: в этом же ответе уже лежит весь файл.
                    writeBody(response, storage, index, track, 0L, response.body?.contentLength() ?: -1L, onProgress)
                    return
                }
                else -> {
                    // Пробный запрос с Range не понравился серверу — пробуем обычную загрузку.
                    downloadHttpSingle(client, storage, index, track, url, ref, 0L, onProgress)
                    return
                }
            }
        }
        if (total < HTTP_RANGE_MIN_BYTES) {
            downloadHttpSingle(client, storage, index, track, url, ref, 0L, onProgress)
            return
        }
        try {
            downloadHttpParallel(rangeClient, storage, index, track, url, ref, total, onProgress)
        } catch (e: RangeUnsupportedException) {
            downloadHttpSingle(client, storage, index, track, url, ref, 0L, onProgress)
        }
    }

    /** Одиночная загрузка трека (с докачкой через `.part` при [resumeFrom] > 0). */
    private suspend fun downloadHttpSingle(
        client: OkHttpClient,
        storage: DownloadStorage,
        index: Int,
        track: AudioTrack,
        url: String,
        ref: String?,
        resumeFrom: Long,
        onProgress: (Int) -> Unit,
    ) {
        val requestBuilder = buildAudioRequest(url, ref)
        if (resumeFrom > 0) {
            requestBuilder.header("Range", "bytes=$resumeFrom-")
        }
        client.newCall(requestBuilder.build()).execute().use { response ->
            when {
                response.code == 206 -> {
                    val rangeStart = parseContentRangeStart(response.header("Content-Range"))
                    if (rangeStart < 0) {
                        // Заголовок Content-Range неразбираем — нельзя доверять смещению, скачиваем с нуля.
                        storage.deletePart(index, track)
                        val total = response.body?.contentLength() ?: -1L
                        writeBody(response, storage, index, track, 0L, total, onProgress)
                    } else if (rangeStart != resumeFrom) {
                        // Сервер проигнорировал наш Range — скачиваем файл с нуля.
                        storage.deletePart(index, track)
                        val total = response.body?.contentLength() ?: -1L
                        writeBody(response, storage, index, track, 0L, total, onProgress)
                    } else {
                        val total = totalLength(response, resumeFrom)
                        writeBody(response, storage, index, track, resumeFrom, total, onProgress)
                    }
                }
                response.code == 416 -> {
                    // Частичный файл уже полный — обрыва не было, просто не переименовался.
                    storage.finishFile(index, track)
                }
                response.isSuccessful -> {
                    // Сервер не поддержал Range — скачиваем с нуля.
                    writeBody(response, storage, index, track, 0L, response.body?.contentLength() ?: -1L, onProgress)
                }
                else -> {
                    throw IOException("HTTP ${response.code} при скачивании «${track.title}»")
                }
            }
        }
    }

    /** Ошибка «сервер не отдаёт Range»: после неё переключаемся на один поток. */
    private class RangeUnsupportedException(message: String) : IOException(message)

    private class ContentRange(val start: Long, val end: Long, val total: Long)

    private fun parseContentRange(header: String?): ContentRange? {
        if (header.isNullOrEmpty()) return null
        var value = header.trim()
        if (value.startsWith("bytes", ignoreCase = true)) value = value.substring(5).trim()
        // Формат: "START-END/TOTAL"
        val dash = value.indexOf('-')
        val slash = value.indexOf('/')
        if (dash <= 0 || slash <= dash) return null
        val start = value.substring(0, dash).trim().toLongOrNull() ?: return null
        val end = value.substring(dash + 1, slash).trim().toLongOrNull() ?: return null
        val total = value.substring(slash + 1).trim().toLongOrNull() ?: return null
        if (start < 0L || end < start || total <= end) return null
        return ContentRange(start, end, total)
    }

    private fun buildAudioRequest(url: String, ref: String?, range: String? = null): Request.Builder {
        val builder = Request.Builder().url(url).header("Accept-Encoding", "identity")
        val referer = ref ?: hostReferer(url)
        if (referer != null) builder.header("Referer", referer)
        if (range != null) builder.header("Range", range)
        return builder
    }

    /** Доп. Referer для CDN, которые проверяют источник (как в PlayerController). */
    private fun hostReferer(url: String): String? {
        val host = Uri.parse(url).host ?: return null
        return when {
            host.contains("redirectto.cc") -> "https://book-zvuk.com/"
            host.contains("aubks.org") -> "https://m1.audiomir.xyz/"
            host.contains("fantbox.net") -> "https://lis10book.com/"
            else -> null
        }
    }

    /**
     * Многопоточная загрузка одного HTTP-файла частями по Range.
     * Части пишутся в позиции итогового размера через [FileChannel], поэтому
     * порядок прихода не важен; при ошибке/отмене временный файл удаляется.
     */
    private suspend fun downloadHttpParallel(
        client: OkHttpClient,
        storage: DownloadStorage,
        index: Int,
        track: AudioTrack,
        url: String,
        ref: String?,
        total: Long,
        onProgress: (Int) -> Unit,
    ) {
        val temp = storage.createRangeOutputFile(index, track)
        var published = false
        try {
            RandomAccessFile(temp, "rw").use { raf ->
                raf.setLength(total)
                val channel = raf.channel
                val chunkCount = ((total + HTTP_RANGE_CHUNK_BYTES - 1) / HTTP_RANGE_CHUNK_BYTES).toInt()
                val parallel = minOf(HTTP_RANGE_PARALLELISM, chunkCount)
                val nextChunk = AtomicInteger(0)
                val written = AtomicLong(0L)
                var lastPercent = -1
                val progressLock = Any()

                fun report() {
                    val percent = ((written.get() * 100) / total).toInt().coerceIn(0, 100)
                    synchronized(progressLock) {
                        if (percent <= lastPercent) return
                        lastPercent = percent
                        onProgress(percent)
                    }
                }

                coroutineScope {
                    repeat(parallel) {
                        launch {
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                if (currentBookKey?.let { manager.isCancelling(it) } == true) {
                                    throw CancellationException("Скачивание отменено")
                                }
                                val chunk = nextChunk.getAndIncrement()
                                if (chunk >= chunkCount) break
                                val start = chunk.toLong() * HTTP_RANGE_CHUNK_BYTES
                                val end = minOf(start + HTTP_RANGE_CHUNK_BYTES - 1, total - 1)
                                downloadRangeChunk(client, url, ref, start, end, channel, track)
                                written.addAndGet(end - start + 1)
                                report()
                            }
                        }
                    }
                }
                if (written.get() != total) {
                    throw IOException("Скачано ${written.get()} из $total байт «${track.title}»")
                }
            }
            storage.publishRangeOutput(index, track, temp)
            published = true
            onProgress(100)
        } finally {
            if (!published) runCatching { temp.delete() }
        }
    }

    /** Одна часть файла [start]..[end] (включительно) с повтором при сбое. */
    private suspend fun downloadRangeChunk(
        client: OkHttpClient,
        url: String,
        ref: String?,
        start: Long,
        end: Long,
        channel: FileChannel,
        track: AudioTrack,
    ) {
        val expected = end - start + 1
        var attempt = 0
        while (true) {
            attempt++
            currentCoroutineContext().ensureActive()
            if (currentBookKey?.let { manager.isCancelling(it) } == true) {
                throw CancellationException("Скачивание отменено")
            }
            try {
                val request = buildAudioRequest(url, ref, range = "bytes=$start-$end").build()
                client.newCall(request).execute().use { response ->
                    when (response.code) {
                        206 -> {
                            val range = parseContentRange(response.header("Content-Range"))
                            if (range == null || range.start != start || range.end != end) {
                                throw IOException("Некорректный Content-Range: ${response.header("Content-Range")}")
                            }
                            val input = response.body?.byteStream() ?: throw IOException("Пустой ответ")
                            val buffer = ByteArray(64 * 1024)
                            var pos = start
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                // Отмена должна срабатывать и посреди чтения большой части файла.
                                currentCoroutineContext().ensureActive()
                                if (currentBookKey?.let { manager.isCancelling(it) } == true) {
                                    throw CancellationException("Скачивание отменено")
                                }
                                val bb = ByteBuffer.wrap(buffer, 0, read)
                                var writePos = pos
                                while (bb.hasRemaining()) {
                                    writePos += channel.write(bb, writePos)
                                }
                                pos += read
                            }
                            if (pos - start != expected) {
                                throw IOException("Часть файла получена не полностью: ${pos - start} из $expected байт")
                            }
                            return
                        }
                        200, 416 -> throw RangeUnsupportedException("Сервер ответил ${response.code} на запрос части файла")
                        else -> {
                            throw IOException("HTTP ${response.code} при скачивании части «${track.title}»")
                        }
                    }
                }
            } catch (e: RangeUnsupportedException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (attempt >= HTTP_RANGE_CHUNK_ATTEMPTS) throw e
                // HTTP/2-поток, отклонённый сервером (REFUSED_STREAM), повторяем почти сразу.
                val fastRetry = e.javaClass.simpleName == "StreamResetException"
                delay(if (fastRetry) 150L * attempt else RETRY_BACKOFF_MS / 2 * attempt)
            }
        }
    }

    /** Скачивание книги через торрент: получает .torrent, качает через jlibtorrent, раскладывает файлы. */
    private suspend fun runTorrentDownload(
        bookKey: String,
        source: com.yourapp.audiobook.source.api.AudiobookSource,
        torrentUrl: String,
        details: com.yourapp.audiobook.source.api.BookDetails,
        bookTitle: String,
        folderUri: Uri?,
        folderRef: String,
    ) {
        val tm = torrentManager
        if (!tm.available()) throw IOException("Торрент-движок недоступен на этом устройстве")
        updateNotification("Подготовка торрента…", bookTitle, percent = null, indeterminate = true, ongoing = true)
        val torrentBytes = withContext(Dispatchers.IO) {
            source.fetchTorrentBytes(torrentUrl)
        } ?: throw IOException("Не удалось загрузить торрент-файл")
        val torrentsRoot = File(appDownloadsRoot(), ".torrents")
        val tempDir = File(torrentsRoot, "${bookKey.hashCode()}_${sanitize(bookTitle)}")
        tempDir.deleteRecursively()
        if (!tempDir.mkdirs()) throw IOException("Не удалось создать временную папку")
        tm.start(bookKey, torrentBytes, tempDir)
        var lastPercent = -1
        while (true) {
            if (manager.isCancelling(bookKey)) {
                tm.cancel(bookKey)
                manager.cancelFinished(bookKey)
                return
            }
            val state = tm.states.value[bookKey] ?: throw IOException("Торрент-загрузка не запустилась")
            state.error?.let { throw IOException(it) }
            val percent = state.percent
            if (percent != lastPercent) {
                lastPercent = percent
                manager.setState(
                    bookKey,
                    DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = percent, tracksDone = percent, tracksTotal = 100),
                )
                updateNotification(
                    title = "Скачивание через торрент",
                    text = "$bookTitle · $percent%",
                    percent = percent,
                    indeterminate = false,
                    ongoing = true,
                )
            }
            if (state.finished) break
            delay(1000)
        }
        manager.setState(
            bookKey,
            DownloadState(bookKey, DownloadStatus.DOWNLOADING, percent = 100, tracksDone = 100, tracksTotal = 100),
        )
        updateNotification("Скачивание через торрент", "$bookTitle · подготовка файлов…", percent = null, indeterminate = true, ongoing = true)
        val files = withContext(Dispatchers.IO) { normalizeTorrentFiles(tempDir) }
        val dirName = sanitize(bookTitle)
        if (folderUri == null) {
            val finalDir = File(appDownloadsRoot(), dirName)
            finalDir.deleteRecursively()
            if (!finalDir.mkdirs()) throw IOException("Не удалось создать папку книги")
            files.forEach { (name, file) ->
                if (!file.renameTo(File(finalDir, name))) throw IOException("Не удалось сохранить файл «$name»")
            }
        } else {
            val root = DocumentFile.fromTreeUri(this, folderUri)
            if (root == null || !root.canWrite()) throw IOException("Не удалось получить доступ к выбранной папке")
            val bookDir = root.findFile(dirName) ?: root.createDirectory(dirName)
                ?: throw IOException("Не удалось создать папку книги в выбранной папке")
            files.forEach { (name, file) ->
                val target = bookDir.createFile("audio/mpeg", name)
                    ?: throw IOException("Не удалось создать файл «$name» в выбранной папке")
                contentResolver.openOutputStream(target.uri)?.use { output ->
                    file.inputStream().use { it.copyTo(output) }
                } ?: throw IOException("Не удалось открыть файл «$name» для записи")
            }
        }
        tempDir.deleteRecursively()
        val tracks = files.mapIndexed { index, (name, _) ->
            AudioTrack(title = name.removeSuffix(".mp3").replaceFirst(Regex("""^\d{2}\s*-\s*"""), ""), url = name)
        }
        manager.finishDownload(bookKey, folderRef, OfflineMeta.encode(details.copy(tracks = tracks)))
        updateNotification("Книга скачана", bookTitle, percent = 100, indeterminate = false, ongoing = false)
        stopForeground(STOP_FOREGROUND_DETACH)
    }

    /**
     * Собирает аудиофайлы из папки раздачи (возможно, во вложенных папках),
     * сортирует по имени и переименовывает в «01 - Название.mp3» в корне [dir].
     */
    private fun normalizeTorrentFiles(dir: File): List<Pair<String, File>> {
        val audioExtensions = setOf("mp3", "ogg", "m4a", "m4b", "aac", "flac", "opus", "wav")
        val files = dir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in audioExtensions }
            .sortedBy { it.absolutePath.lowercase() }
            .toList()
        val result = mutableListOf<Pair<String, File>>()
        files.forEachIndexed { index, file ->
            val base = file.nameWithoutExtension
                .replace(Regex("""^\s*\d{1,3}[\s._\-]+"""), "")
                .trim()
            val safe = sanitize(if (base.isBlank()) "Трек ${index + 1}" else base)
            val newName = "%02d - %s.mp3".format(index + 1, safe)
            val target = File(dir, newName)
            if (file.absolutePath != target.absolutePath) {
                file.copyTo(target, overwrite = true)
                file.delete()
            }
            result.add(newName to target)
        }
        return result
    }

    private fun parseContentRangeStart(header: String?): Long {
        if (header.isNullOrEmpty()) return -1L
        // Формат: "bytes START-END/TOTAL"
        val start = header.substringAfter("bytes ", "").substringBefore("-").trim()
        return start.toLongOrNull() ?: -1L
    }

    private fun totalLength(response: okhttp3.Response, resumeFrom: Long): Long {
        val contentRange = response.header("Content-Range")
        contentRange?.let { range ->
            val total = range.substringAfter('/', "").toLongOrNull()
            if (total != null && total > 0) return total
        }
        val remaining = response.body?.contentLength() ?: -1L
        return if (remaining >= 0 && resumeFrom > 0) resumeFrom + remaining else remaining
    }

    private suspend fun writeBody(
        response: okhttp3.Response,
        storage: DownloadStorage,
        index: Int,
        track: AudioTrack,
        startOffset: Long,
        totalBytes: Long,
        onProgress: (Int) -> Unit,
    ) {
        val body = response.body ?: throw IOException("Пустой ответ при скачивании «${track.title}»")
        storage.openOutput(index, track, append = startOffset > 0).use { output ->
            val input = body.byteStream()
            val buffer = ByteArray(64 * 1024)
            var readCount = startOffset
            var lastPercent = -1
            var iterations = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                // Отмена должна срабатывать и посреди долгой однопоточной загрузки.
                if ((++iterations and 3) == 0) {
                    currentCoroutineContext().ensureActive()
                    if (currentBookKey?.let { manager.isCancelling(it) } == true) {
                        throw CancellationException("Скачивание отменено")
                    }
                }
                output.write(buffer, 0, read)
                readCount += read
                if (totalBytes > 0) {
                    val percent = ((readCount * 100) / totalBytes).toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        onProgress(percent)
                    }
                }
            }
            output.flush()
        }
        storage.finishFile(index, track)
    }

    private fun updateNotification(title: String, text: String, percent: Int?, indeterminate: Boolean, ongoing: Boolean) {
        NotificationManagerCompat.from(this)
            .notify(DownloadManager.NOTIFICATION_ID, buildNotification(title, text, percent, indeterminate, ongoing))
    }

    private fun buildNotification(title: String, text: String, percent: Int?, indeterminate: Boolean, ongoing: Boolean): Notification =
        NotificationCompat.Builder(this, DownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .apply {
                if (percent != null) setProgress(100, percent, false) else setProgress(0, 0, indeterminate)
            }
            .build()

    private val contentIntent: PendingIntent by lazy {
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, LauncherActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private class DownloadStorage(
        private val context: Context,
        folderUri: Uri?,
        bookTitle: String,
    ) {
        private val bookDirName = sanitize(bookTitle)
        private val bookFile: File? =
            if (folderUri == null) File(context.appDownloadsRoot(), bookDirName) else null
        private val bookDoc: DocumentFile? = if (folderUri == null) null else {
            val root = DocumentFile.fromTreeUri(context, folderUri)
            if (root == null || !root.canWrite()) {
                throw IOException("Не удалось получить доступ к выбранной папке")
            }
            root.findFile(bookDirName) ?: root.createDirectory(bookDirName)
        }

        init {
            if (folderUri != null && bookDoc == null) {
                throw IOException("Не удалось создать папку книги в выбранной папке")
            }
            if (bookFile != null && !bookFile.exists()) {
                bookFile.mkdirs()
            }
        }

        fun exists(index: Int, track: AudioTrack): Boolean {
            val name = fileName(index, track)
            val legacyName = legacyAacName(name)
            if (bookDoc != null) {
                if (bookDoc.findFile(name)?.takeIf { it.length() > 0 } != null) return true
                if (legacyName != null && bookDoc.findFile(legacyName)?.takeIf { it.length() > 0 } != null) return true
                return false
            }
            val dir = bookFile ?: return false
            if (File(dir, name).let { it.exists() && it.length() > 0 }) return true
            if (legacyName != null) {
                val legacy = File(dir, legacyName)
                if (legacy.exists() && legacy.length() > 0) return true
            }
            return false
        }

        private fun legacyAacName(name: String): String? =
            if (name.endsWith(".m4a", ignoreCase = true)) name.dropLast(4) + ".aac" else null

        /**
         * Файл, в который [AdtsM4aWriter] пишет HLS-трек.
         * В папке приложения — сразу «name.m4a.part»; для SAF — временный
         * файл в кэше (MediaMuxer работает с файловым путём), затем
         * [publishHlsOutput] копирует его в выбранную папку.
         */
        fun createHlsOutputFile(index: Int, track: AudioTrack): File {
            val name = fileName(index, track)
            val dir = bookFile
            if (dir != null) {
                if (!dir.exists() && !dir.mkdirs()) throw IOException("Не удалось создать папку для книги")
                val part = File(dir, "$name.part")
                if (part.exists()) part.delete()
                return part
            }
            val tmp = File(context.cacheDir, "hls_${index}_${System.nanoTime()}.m4a")
            tmp.parentFile?.mkdirs()
            if (tmp.exists()) tmp.delete()
            return tmp
        }

        /** Публикует готовый M4A: копирует из кэша в SAF (если нужно) и переименовывает в итоговое имя. */
        fun publishHlsOutput(index: Int, track: AudioTrack, temp: File) {
            if (bookDoc != null) {
                val name = fileName(index, track)
                val part = findPart(name) ?: bookDoc.createFile(audioMime(name), "$name.part")
                    ?: throw IOException("Не удалось создать файл в выбранной папке")
                try {
                    val out = context.contentResolver.openOutputStream(part.uri, "w")
                        ?: throw IOException("Не удалось открыть файл для записи")
                    out.use { target ->
                        temp.inputStream().use { input -> input.copyTo(target, 256 * 1024) }
                    }
                } catch (e: Exception) {
                    runCatching { part.delete() }
                    throw e
                }
            }
            finishFile(index, track)
            runCatching { temp.delete() }
        }

        /**
         * Временный файл для многопоточной Range-загрузки обычного трека.
         * Не использует `.part`: такую загрузку нельзя возобновить с середины,
         * поэтому оставшийся после сбоя файл не должен выглядеть как докачиваемый.
         * В папке приложения — «name.dl»; для SAF — файл в кэше, который
         * [publishRangeOutput] перенесёт в выбранную папку.
         */
        fun createRangeOutputFile(index: Int, track: AudioTrack): File {
            val name = fileName(index, track)
            val dir = bookFile
            if (dir != null) {
                if (!dir.exists() && !dir.mkdirs()) throw IOException("Не удалось создать папку для книги")
                val temp = File(dir, "$name.dl")
                if (temp.exists()) temp.delete()
                return temp
            }
            val tmp = File(context.cacheDir, "http_${index}_${System.nanoTime()}.tmp")
            tmp.parentFile?.mkdirs()
            if (tmp.exists()) tmp.delete()
            return tmp
        }

        /** Публикует готовый файл Range-загрузки: копирует в SAF (если нужно) и переименовывает в итоговое имя. */
        fun publishRangeOutput(index: Int, track: AudioTrack, temp: File) {
            val name = fileName(index, track)
            if (bookDoc != null) {
                val part = findPart(name) ?: bookDoc.createFile(audioMime(name), "$name.part")
                    ?: throw IOException("Не удалось создать файл в выбранной папке")
                try {
                    val out = context.contentResolver.openOutputStream(part.uri, "w")
                        ?: throw IOException("Не удалось открыть файл для записи")
                    out.use { target ->
                        temp.inputStream().use { input -> input.copyTo(target, 256 * 1024) }
                    }
                } catch (e: Exception) {
                    runCatching { part.delete() }
                    throw e
                }
                finishFile(index, track)
                runCatching { temp.delete() }
                return
            }
            val dir = bookFile ?: throw IOException("Не удалось создать папку для книги")
            val target = File(dir, name)
            if (target.exists() && target.length() > 0) {
                temp.delete()
                return
            }
            if (target.exists()) target.delete()
            runCatching { File(dir, "$name.part").delete() }
            if (!temp.renameTo(target)) {
                throw IOException("Не удалось переименовать файл «$name»")
            }
        }

        fun partLength(index: Int, track: AudioTrack): Long {
            val name = fileName(index, track)
            if (bookDoc != null) {
                return findPart(name)?.length() ?: 0L
            }
            val dir = bookFile ?: return 0L
            return runCatching { File(dir, "$name.part").length() }.getOrDefault(0L)
        }

        fun openOutput(index: Int, track: AudioTrack, append: Boolean): OutputStream {
            val name = fileName(index, track)
            if (bookDoc != null) {
                val part = findPart(name) ?: bookDoc.createFile(audioMime(name), "$name.part")
                if (part == null) throw IOException("Не удалось создать файл в выбранной папке")
                val mode = if (append) "wa" else "w"
                return BufferedOutputStream(
                    context.contentResolver.openOutputStream(part.uri, mode)
                        ?: throw IOException("Не удалось открыть файл для записи"),
                )
            }
            val dir = bookFile ?: throw IOException("Не удалось создать папку для книги")
            if (!dir.exists() && !dir.mkdirs()) throw IOException("Не удалось создать папку для книги")
            return BufferedOutputStream(FileOutputStream(File(dir, "$name.part"), append))
        }

        fun deletePart(index: Int, track: AudioTrack) {
            val name = fileName(index, track)
            val doc = findPart(name)
            if (doc != null) {
                doc.delete()
                return
            }
            val dir = bookFile ?: return
            runCatching { File(dir, "$name.part").delete() }
        }

        fun finishFile(index: Int, track: AudioTrack) {
            val name = fileName(index, track)
            if (bookDoc != null) {
                val part = findPart(name) ?: return
                val existing = bookDoc.findFile(name)
                if (existing != null) {
                    if (existing.length() == 0L) existing.delete() else { part.delete(); return }
                }
                if (!part.renameTo(name)) {
                    throw IOException("Не удалось переименовать файл «$name» в выбранной папке")
                }
                return
            }
            val dir = bookFile ?: return
            val target = File(dir, name)
            if (target.exists()) {
                if (target.length() == 0L) target.delete() else return
            }
            val part = File(dir, "$name.part")
            if (part.exists() && !part.renameTo(target)) {
                throw IOException("Не удалось переименовать файл «$name»")
            }
        }

        /** Ищет part-файл книги. Провайдер может дописать расширение по MIME (например, "...part.mp3"). */
        private fun findPart(name: String): DocumentFile? {
            val partName = "$name.part"
            val exact = bookDoc?.findFile(partName)
            if (exact != null) return exact
            return bookDoc?.listFiles()?.firstOrNull { doc ->
                val docName = doc.name ?: return@firstOrNull false
                docName.startsWith(partName) && docName.length > partName.length
            }
        }

        private fun audioMime(name: String): String = when {
            name.endsWith(".m4a", ignoreCase = true) -> "audio/mp4"
            name.endsWith(".aac", ignoreCase = true) -> "audio/aac"
            else -> "audio/mpeg"
        }

        private fun fileName(index: Int, track: AudioTrack): String =
            trackFileName(index, track)
    }

    companion object {
        const val ACTION_DOWNLOAD = "com.yourapp.audiobook.action.DOWNLOAD"
        const val ACTION_CANCEL = "com.yourapp.audiobook.action.CANCEL"
        const val EXTRA_BOOK_KEY = "bookKey"
        const val EXTRA_TRACK_INDEX = "trackIndex"

        private val FORBIDDEN = Regex("""[\\/:*?"<>|\r\n\t]""")

        private const val MAX_TRACK_ATTEMPTS = 3
        private const val RETRY_BACKOFF_MS = 2_000L
        private const val READ_TIMEOUT_SECONDS = 60L
        private const val RANGE_READ_TIMEOUT_SECONDS = 20L
        private const val HLS_PARALLELISM = 64
        private const val HTTP_RANGE_PARALLELISM = 8
        private const val HTTP_RANGE_CHUNK_BYTES = 1L * 1024 * 1024
        private const val HTTP_RANGE_MIN_BYTES = 2L * 1024 * 1024
        private const val HTTP_RANGE_CHUNK_ATTEMPTS = 4
        private const val TRACK_PARALLELISM = 4
        private const val MAX_HLS_MASTER_DEPTH = 3

        fun sanitize(name: String): String {
            val cleaned = name.replace(FORBIDDEN, " ").replace(Regex("""\s+"""), " ").trim()
            return if (cleaned.isEmpty()) "book" else cleaned.take(80)
        }

        /** HLS-плейлист (m3u8) скачивается иначе: ADTS-сегменты упаковываются в M4A. */
        fun isHlsUrl(url: String): Boolean =
            url.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true)

        /** Имя файла трека в папке книги, например "01 - Глава.mp3" (или ".m4a" для HLS). */
        fun trackFileName(index: Int, track: AudioTrack): String =
            "%02d - %s.%s".format(
                index + 1,
                sanitize(track.title),
                if (isHlsUrl(track.url)) "m4a" else "mp3",
            )
    }
}