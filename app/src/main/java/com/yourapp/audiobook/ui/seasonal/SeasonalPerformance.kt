package com.yourapp.audiobook.ui.seasonal

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MinOverlayTotalMemBytes = 1_610_612_736L
private const val SeasonalFrameMillis = 33L

private val DefaultSeasonalClock = mutableLongStateOf(0L)

val LocalSeasonalClock = compositionLocalOf<State<Long>> { DefaultSeasonalClock }

@Composable
fun rememberSeasonalOverlayEnabled(): Boolean {
    val context = LocalContext.current
    val animationsEnabled = remember(context.contentResolver) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) != 0f
    }
    val powerSaveMode by rememberPowerSaveMode()
    val lowMemory = remember(context) {
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val totalMem = ActivityManager.MemoryInfo()
            .also { activityManager?.getMemoryInfo(it) }
            .totalMem
        activityManager?.isLowRamDevice == true || (totalMem in 1 until MinOverlayTotalMemBytes)
    }
    return animationsEnabled && !powerSaveMode && !lowMemory
}

@Composable
fun rememberSeasonalAnimationsRunning(): Boolean {
    val overlayEnabled = rememberSeasonalOverlayEnabled()
    val theme = rememberSeasonalTheme()
    val resumed = rememberLifecycleResumed()
    return overlayEnabled && theme != SeasonalTheme.NONE && resumed
}

/**
 * Единые часы для всех сезонных анимаций: один таймер на 30 fps вместо
 * отдельного цикла в каждом декоративном элементе. В фоне, при выключенном
 * экране и при энергосбережении часы останавливаются.
 */
@Composable
fun rememberSeasonalClock(): State<Long> {
    val running = rememberSeasonalAnimationsRunning()
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val base = System.nanoTime() - clock.longValue
        while (true) {
            delay(SeasonalFrameMillis)
            clock.longValue = System.nanoTime() - base
        }
    }
    return clock
}

@Composable
private fun rememberLifecycleResumed(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

@Composable
private fun rememberPowerSaveMode(): State<Boolean> {
    val context = LocalContext.current
    val flow = remember(context) { PowerSaveModeSource.observe(context) }
    return flow.collectAsState()
}

private object PowerSaveModeSource {
    @Volatile
    private var state: StateFlow<Boolean>? = null

    fun observe(context: Context): StateFlow<Boolean> =
        state ?: synchronized(this) { state ?: register(context.applicationContext).also { state = it } }

    private fun register(appContext: Context): StateFlow<Boolean> {
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val flow = MutableStateFlow(powerManager?.isPowerSaveMode == true)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                flow.value = powerManager?.isPowerSaveMode == true
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return flow.asStateFlow()
    }
}
