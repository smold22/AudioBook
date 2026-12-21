package com.yourapp.audiobook.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first

private val Context.progressDataStore by preferencesDataStore(name = "progress")

data class TrackPosition(
    val trackIndex: Int,
    val positionMs: Long,
    /** Стабильный идентификатор главы (обычно URL), если он известен. */
    val trackId: String? = null,
)

class ProgressStore(context: Context) {

    private val appContext = context.applicationContext

    private val changeSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 64)

    /** Поток сигналов об изменении данных (для автосинхронизации). */
    val changes: Flow<Unit> = changeSignal.asSharedFlow()

    suspend fun save(bookId: String, trackIndex: Int, positionMs: Long, trackId: String? = null) {
        appContext.progressDataStore.edit { prefs ->
            prefs[stringPreferencesKey("book:$bookId")] =
                "$trackIndex;$positionMs;${System.currentTimeMillis()};${trackId.orEmpty()}"
        }
        changeSignal.emit(Unit)
    }

    suspend fun load(bookId: String): TrackPosition? {
        val raw = appContext.progressDataStore.data.first()[stringPreferencesKey("book:$bookId")]
            ?: return null
        val parts = raw.split(";")
        if (parts.size < 2) return null
        val track = parts[0].toIntOrNull() ?: return null
        val position = parts[1].toLongOrNull() ?: return null
        return TrackPosition(track, position, parts.getOrNull(3)?.takeIf { it.isNotBlank() })
    }

    suspend fun clear() {
        appContext.progressDataStore.edit { it.clear() }
        changeSignal.emit(Unit)
    }

    suspend fun snapshot(): Map<String, String> {
        val prefs = appContext.progressDataStore.data.first()
        return prefs.asMap().entries
            .filter { it.key.name.startsWith(PROGRESS_PREFIX) }
            .associate { key ->
                key.key.name to prefs[stringPreferencesKey(key.key.name)].orEmpty()
            }
    }

    suspend fun import(snapshot: Map<String, String>) {
        if (snapshot.isEmpty()) return
        appContext.progressDataStore.edit { prefs ->
            snapshot.forEach { (name, value) ->
                if (name.startsWith(PROGRESS_PREFIX)) {
                    prefs[stringPreferencesKey(name)] = value
                }
            }
        }
        changeSignal.emit(Unit)
    }

    suspend fun restore(snapshot: Map<String, String>) {
        appContext.progressDataStore.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith(PROGRESS_PREFIX) }
                .forEach { prefs.remove(it) }
            snapshot.forEach { (name, value) ->
                if (name.startsWith(PROGRESS_PREFIX)) {
                    prefs[stringPreferencesKey(name)] = value
                }
            }
        }
        changeSignal.emit(Unit)
    }

    companion object {
        const val PROGRESS_PREFIX = "book:"
    }
}