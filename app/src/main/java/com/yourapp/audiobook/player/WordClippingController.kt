package com.yourapp.audiobook.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.yourapp.audiobook.R
import com.yourapp.audiobook.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Предотвращение обрезания слов на некоторых Bluetooth-устройствах.
 *
 * Такие устройства засыпают во время пауз и «съедают» начало следующего
 * слова. Тихой фоновый шум не даёт потоку стать полностью беззвучным.
 * Логика и levels (0/7/14/28/56) повторяют Smart Audio Book Player:
 * шум включается, когда громкость потока ниже выбранного уровня, и
 * выключается при паузе или когда громкость стала достаточно высокой.
 */
class WordClippingController(
    context: Context,
    private val player: ExoPlayer,
    settingsStore: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var soundPool: SoundPool? = null
    private var soundId = 0
    private var streamId = 0
    private var noiseVolume = -1f

    private var level = SettingsStore.WORD_CLIPPING_OFF
    private var playing = player.isPlaying

    init {
        scope.launch {
            settingsStore.preventWordClipping
                .distinctUntilChanged()
                .collect { value ->
                    level = value
                    update()
                }
        }
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                update()
            }
        })
    }

    /** Вызывается с каждого тика плеера (500 мс) для реакции на громкость. */
    fun tick() = update()

    private fun update() {
        val threshold = level / 100f
        val shouldPlay = level > SettingsStore.WORD_CLIPPING_OFF &&
            playing &&
            normalizedStreamVolume() < threshold

        if (!shouldPlay) {
            stopNoise()
            return
        }

        ensureSoundPool()
        val pool = soundPool ?: return
        if (soundId == 0) return
        if (streamId != 0 && noiseVolume == threshold) return

        stopNoise()
        streamId = pool.play(soundId, threshold, threshold, 1, -1, 1f)
        noiseVolume = threshold
    }

    private fun ensureSoundPool() {
        if (soundPool != null) return
        val pool = SoundPool.Builder()
            .setMaxStreams(1)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        pool.setOnLoadCompleteListener { soundPool, sampleId, status ->
            if (status == 0 && sampleId == soundId) update()
        }
        soundPool = pool
        soundId = pool.load(appContext, R.raw.background_noise, 1)
    }

    private fun stopNoise() {
        if (streamId != 0) {
            soundPool?.stop(streamId)
            streamId = 0
        }
        noiseVolume = -1f
    }

    /** Громкость STREAM_MUSIC в диапазоне 0..1. */
    private fun normalizedStreamVolume(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 1f
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max.toFloat()
    }

    fun release() {
        stopNoise()
        soundPool?.release()
        soundPool = null
        soundId = 0
    }
}
