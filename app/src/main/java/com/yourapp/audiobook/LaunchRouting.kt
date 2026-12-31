package com.yourapp.audiobook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yourapp.audiobook.data.SettingsStore
import com.yourapp.audiobook.ui.AppNavHost
import com.yourapp.audiobook.ui.FocusBorderIndication
import com.yourapp.audiobook.ui.LocalUiMode
import com.yourapp.audiobook.ui.UpdateDialogs
import com.yourapp.audiobook.ui.config.LocalUiConfig
import com.yourapp.audiobook.ui.config.LocalUiConfigViewModel
import com.yourapp.audiobook.ui.config.UiConfig
import com.yourapp.audiobook.ui.config.UiConfigViewModel
import com.yourapp.audiobook.ui.seasonal.LocalSeasonalDecorationsEnabled
import com.yourapp.audiobook.ui.seasonal.LocalSeasonalThemeSetting
import com.yourapp.audiobook.ui.seasonal.SeasonalTheme
import com.yourapp.audiobook.ui.seasonal.rememberSeasonalThemeFor
import com.yourapp.audiobook.ui.theme.AudioBookTheme

/**
 * Маршрутизация между активностями: смартфон (вертикальная ориентация)
 * и Android TV (горизонтальная ориентация).
 */
object UiModeRouter {

    /** Определяет тип устройства: Android TV (пульт ДУ) или сенсорный экран. */
    fun isTvDevice(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return mode == Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /** Разрешает режим [SettingsStore.UI_MODE_AUTO] в конкретный по типу устройства. */
    fun resolveUiMode(context: Context, mode: String): String =
        if (mode == SettingsStore.UI_MODE_AUTO) {
            if (isTvDevice(context)) SettingsStore.UI_MODE_TV else SettingsStore.UI_MODE_TOUCH
        } else {
            mode
        }

    fun activityForMode(context: Context, mode: String): Class<out Activity> =
        if (resolveUiMode(context, mode) == SettingsStore.UI_MODE_TV) TvActivity::class.java else MainActivity::class.java

    fun launchForMode(context: Context, mode: String) {
        val activity = context as? Activity
        val intent = Intent(context, activityForMode(context, mode))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        activity?.finish()
    }
}

/**
 * Корневое содержимое приложения: тема, шрифт и интерфейс
 * для выбранного режима управления ([SettingsStore.UI_MODE_TOUCH] или [SettingsStore.UI_MODE_TV]).
 */
@Composable
fun AppRoot(uiMode: String, onExitApp: () -> Unit) {
    val context = LocalContext.current
    val settings = (context.applicationContext as AudioBookApplication).settingsStore
    val themeMode by settings.themeMode.collectAsStateWithLifecycle(initialValue = SettingsStore.THEME_SYSTEM)
    val holidayTheme by settings.holidayTheme.collectAsStateWithLifecycle(initialValue = SettingsStore.HOLIDAY_AUTO)
    val seasonalTheme = rememberSeasonalThemeFor(holidayTheme)
    val halloweenForcedDark = seasonalTheme == SeasonalTheme.HALLOWEEN
    val darkTheme = if (halloweenForcedDark) {
        true
    } else {
        when (themeMode) {
            SettingsStore.THEME_DARK -> true
            SettingsStore.THEME_LIGHT -> false
            else -> null
        }
    }
    val fontMode by settings.fontScale.collectAsStateWithLifecycle(initialValue = SettingsStore.FONT_MEDIUM)
    val fontScale = when (fontMode) {
        SettingsStore.FONT_SMALL -> 0.85f
        SettingsStore.FONT_LARGE -> 1.2f
        SettingsStore.FONT_VERY_LARGE -> 1.5f
        else -> 1f
    }
    // Кастомизация интерфейса (форма обложек, плотность, разделы, элементы плеера)
    // приходит одним объектом из UiConfigViewModel и раздаётся через LocalUiConfig.
    val uiConfigViewModel: UiConfigViewModel = viewModel()
    val uiConfig by uiConfigViewModel.config.collectAsStateWithLifecycle(initialValue = UiConfig.Default)
    val uiConfigLoaded by uiConfigViewModel.loaded.collectAsStateWithLifecycle()
    // Режим определяется типом устройства: Android TV получает ТВ-интерфейс,
    // смартфоны и планшеты — сенсорный. Поворот экрана режим не меняет.
    val isTv = uiMode == SettingsStore.UI_MODE_TV
    val effectiveUiMode = uiMode
    CompositionLocalProvider(
        LocalUiMode provides effectiveUiMode,
        LocalSeasonalDecorationsEnabled provides true,
        LocalSeasonalThemeSetting provides holidayTheme,
        LocalIndication provides if (isTv) FocusBorderIndication() else LocalIndication.current,
        LocalUiConfig provides uiConfig,
        LocalUiConfigViewModel provides uiConfigViewModel,
    ) {
        AudioBookTheme(
            darkTheme = darkTheme,
            fontScale = fontScale,
        ) {
            val app = context.applicationContext as AudioBookApplication
            LaunchedEffect(Unit) {
                app.updateManager.checkForUpdates(auto = true)
            }
            // Граф навигации строится один раз, поэтому ждём сохранённую
            // конфигурацию: иначе стартовый раздел и порядок вкладок зафиксируют
            // значения по умолчанию до того, как DataStore вернёт данные.
            if (uiConfigLoaded) {
                AppNavHost(onExitApp = onExitApp)
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                )
            }
            UpdateDialogs(app.updateManager)
        }
    }
}

/** Продолжает прослушивание последней книги при запуске, если включено в настройках. */
