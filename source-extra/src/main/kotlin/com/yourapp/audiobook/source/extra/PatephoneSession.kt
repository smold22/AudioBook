package com.yourapp.audiobook.source.extra

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Сессия Patephone: анонимная регистрация устройства и получение токенов.
 *
 * Схема такая же, как в официальном Android-приложении:
 *  - POST `/auth/createNewUser` выдаёт `auth_token` (живёт 24 часа);
 *  - GET `/ad/token` выдаёт короткоживущий `ad_token` (50 минут);
 *  - CDN отдаёт HLS-поток только с актуальными `X-AUTH-TOKEN`,
 *    `X-AD-TOKEN`, `X-DEVICE-ID`, `X-CLIENT-IDENTIFIER`, `X-FEATURES`
 *    и User-Agent вида `PatephoneAndroid/...`.
 *
 * Состояние (device_id и токены) сохраняется в файл: API ограничивает
 * частоту регистраций, поэтому при каждом запуске создавать нового
 * пользователя нельзя. Токены обновляются по мере истечения срока.
 */
object PatephoneSession {

    const val API_BASE = "https://api.patephone.com/client-api"
    const val CLIENT_IDENTIFIER = "patephone_unlim_android"
    const val FEATURES =
        "F_SHARD,FREE_BOOKS,V2_CATALOG,JWT_AUTH,SUB_ONEDAY,SHOW_UNPUBLISHED,-DESC_AGE"
    const val API_USER_AGENT = "okhttp/4.12.0"
    const val DEFAULT_PLAYBACK_USER_AGENT =
        "PatephoneAndroid/14.10.1(598) (Android; Android 14)"

    private const val AUTH_LIFETIME_MS = 86_400_000L
    private const val AD_LIFETIME_MS = 3_000_000L
    private const val REFRESH_THRESHOLD_MS = 300_000L

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val lock = Any()

    private var client: OkHttpClient? = null
    private var storageFile: File? = null
    private var playbackUserAgent: String = DEFAULT_PLAYBACK_USER_AGENT

    private var loaded = false
    private var deviceId: String = UUID.randomUUID().toString()
    private var authToken: String? = null
    private var authExpiresAt: Long = 0L
    private var adToken: String? = null
    private var adExpiresAt: Long = 0L

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Настраивает сессию. Вызывается при создании источника Patephone.
     *
     * @param client клиент для запросов авторизации;
     * @param storageFile файл для сохранения токенов между запусками;
     * @param playbackUserAgent UA для запросов к CDN (плеер).
     */
    fun configure(
        client: OkHttpClient,
        storageFile: File?,
        playbackUserAgent: String = DEFAULT_PLAYBACK_USER_AGENT,
    ) {
        synchronized(lock) {
            this.client = client
            this.storageFile = storageFile
            this.playbackUserAgent = playbackUserAgent.ifBlank { DEFAULT_PLAYBACK_USER_AGENT }
            loaded = false
            deviceId = UUID.randomUUID().toString()
            authToken = null
            authExpiresAt = 0L
            adToken = null
            adExpiresAt = 0L
        }
    }

    /**
     * Заголовки для запросов к API Patephone. При необходимости лениво
     * регистрирует устройство и получает токены.
     *
     * @param ad нужен ли также `X-AD-TOKEN` (для получения URL потока).
     */
    fun apiHeaders(ad: Boolean = false): Map<String, String> = synchronized(lock) {
        ensureAuthLocked()
        if (ad) ensureAdLocked()
        buildMap {
            put("X-CLIENT-IDENTIFIER", CLIENT_IDENTIFIER)
            put("X-FEATURES", FEATURES)
            put("X-DEVICE-ID", deviceId)
            authToken?.takeIf { it.isNotBlank() }?.let {
                put("X-AUTH-TOKEN", it)
                put("Authorization", "Bearer $it")
            }
            if (ad) adToken?.takeIf { it.isNotBlank() }?.let { put("X-AD-TOKEN", it) }
        }
    }

    /**
     * Заголовки для CDN: используются и для плейлиста HLS, и для каждого
     * сегмента. Перед каждым запросом проверяют срок жизни токенов, поэтому
     * `ad_token` обновляется сам по ходу длительного воспроизведения.
     */
    fun playbackHeaders(): Map<String, String> = synchronized(lock) {
        try {
            ensureAuthLocked()
            ensureAdLocked()
        } catch (_: Exception) {
            // Даём плееру то, что есть; если токенов нет, CDN вернёт ошибку.
        }
        buildMap {
            put("User-Agent", playbackUserAgent)
            put("Accept", "application/json")
            put("X-CLIENT-IDENTIFIER", CLIENT_IDENTIFIER)
            put("X-FEATURES", FEATURES)
            put("X-DEVICE-ID", deviceId)
            authToken?.takeIf { it.isNotBlank() }?.let { put("X-AUTH-TOKEN", it) }
            adToken?.takeIf { it.isNotBlank() }?.let { put("X-AD-TOKEN", it) }
        }
    }

    /** Обновляет `ad_token`, если сервер вернул его в ответе деталей книги. */
    fun updateAdToken(token: String?) {
        if (token.isNullOrBlank()) return
        synchronized(lock) {
            ensureLoadedLocked()
            val now = System.currentTimeMillis()
            if (token == adToken && now < adExpiresAt - REFRESH_THRESHOLD_MS) return
            adToken = token
            adExpiresAt = now + AD_LIFETIME_MS
            saveLocked()
        }
    }

    /** Сбрасывает оба токена: следующий запрос выполнит полный bootstrap. */
    fun invalidateAuth() {
        synchronized(lock) {
            ensureLoadedLocked()
            authToken = null
            authExpiresAt = 0L
            adToken = null
            adExpiresAt = 0L
            saveLocked()
        }
    }

    /** Сбрасывает только ad-токен. */
    fun invalidateAd() {
        synchronized(lock) {
            ensureLoadedLocked()
            adToken = null
            adExpiresAt = 0L
            saveLocked()
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val file = storageFile ?: return
        if (!file.isFile) return
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return
        val root = parseObject(text) ?: return
        root.str("device_id").takeIf { it.isNotBlank() }?.let { deviceId = it }
        root.str("auth_token").takeIf { it.isNotBlank() }?.let { authToken = it }
        root.long("auth_token_expires_at")?.let { authExpiresAt = it }
        root.str("ad_token").takeIf { it.isNotBlank() }?.let { adToken = it }
        root.long("ad_token_expires_at")?.let { adExpiresAt = it }
    }

    private fun ensureAuthLocked() {
        ensureLoadedLocked()
        val now = System.currentTimeMillis()
        if (!authToken.isNullOrBlank() && now < authExpiresAt - REFRESH_THRESHOLD_MS) return
        registerLocked(now)
    }

    private fun registerLocked(now: Long) {
        val newDeviceId = UUID.randomUUID().toString()
        val request = Request.Builder()
            .url("$API_BASE/auth/createNewUser")
            .header("User-Agent", API_USER_AGENT)
            .header("Accept", "application/json")
            .header("X-CLIENT-IDENTIFIER", CLIENT_IDENTIFIER)
            .header("X-FEATURES", FEATURES)
            .header("X-DEVICE-ID", newDeviceId)
            .post("""{"reason":"install","source":"android"}""".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val (code, text) = execute(request)
        if (code !in 200..299) {
            throw IOException("Patephone: не удалось зарегистрировать устройство (HTTP $code)")
        }
        val root = parseObject(text)
            ?: throw IOException("Patephone: некорректный ответ регистрации")
        val token = root.str("token")
        if (token.isBlank()) {
            throw IOException("Patephone: сервер не вернул auth_token")
        }
        deviceId = newDeviceId
        authToken = token
        authExpiresAt = now + AUTH_LIFETIME_MS
        adToken = null
        adExpiresAt = 0L
        saveLocked()
    }

    private fun ensureAdLocked() {
        ensureAuthLocked()
        val now = System.currentTimeMillis()
        if (!adToken.isNullOrBlank() && now < adExpiresAt - REFRESH_THRESHOLD_MS) return
        val request = Request.Builder()
            .url("$API_BASE/ad/token")
            .header("User-Agent", API_USER_AGENT)
            .header("Accept", "application/json")
            .header("X-CLIENT-IDENTIFIER", CLIENT_IDENTIFIER)
            .header("X-FEATURES", FEATURES)
            .header("X-DEVICE-ID", deviceId)
            .header("X-AUTH-TOKEN", authToken.orEmpty())
            .header("Authorization", "Bearer ${authToken.orEmpty()}")
            .get()
            .build()
        val (code, text) = execute(request)
        if (code !in 200..299) {
            throw IOException("Patephone: не удалось получить ad_token (HTTP $code)")
        }
        val root = parseObject(text)
            ?: throw IOException("Patephone: некорректный ответ ad_token")
        val token = root.str("ad_token")
        if (token.isBlank()) {
            throw IOException("Patephone: сервер не вернул ad_token")
        }
        adToken = token
        adExpiresAt = now + AD_LIFETIME_MS
        saveLocked()
    }

    private fun execute(request: Request): Pair<Int, String> {
        val httpClient = client ?: defaultClient
        httpClient.newCall(request).execute().use { response ->
            return response.code to response.body?.string().orEmpty()
        }
    }

    private fun saveLocked() {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val root = JsonObject().apply {
                addProperty("device_id", deviceId)
                authToken?.let { addProperty("auth_token", it) }
                addProperty("auth_token_expires_at", authExpiresAt)
                adToken?.let { addProperty("ad_token", it) }
                addProperty("ad_token_expires_at", adExpiresAt)
            }
            val text = root.toString()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun parseObject(text: String): JsonObject? =
        runCatching {
            JsonParser.parseString(text).takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull()

    private fun JsonObject.str(name: String): String {
        val el = get(name) ?: return ""
        return if (el.isJsonPrimitive) el.asString.trim() else ""
    }

    private fun JsonObject.long(name: String): Long? {
        val el = get(name) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asLong }.getOrNull()
    }
}
