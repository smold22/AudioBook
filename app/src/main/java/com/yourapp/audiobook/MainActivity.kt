package com.yourapp.audiobook

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.yourapp.audiobook.data.SettingsStore
import com.yourapp.audiobook.player.PlaybackService
import kotlinx.coroutines.launch

/**
 * Активность для смартфона/планшета (сенсорный экран, вертикальная ориентация).
 * Запускается из [LauncherActivity] автоматически или при ручном выборе режима.
 */
class MainActivity : ComponentActivity() {

    private var closeOnBackLongPress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(
                Color.argb(0xE6, 0xFF, 0xFB, 0xFE),
                Color.argb(0xE6, 0x1C, 0x1B, 0x1F),
            ),
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = true
        }
        lifecycleScope.launch {
            (application as AudioBookApplication).settingsStore.closeOnBackLongPress
                .collect { closeOnBackLongPress = it }
        }
        setContent {
            AppRoot(uiMode = SettingsStore.UI_MODE_TOUCH, onExitApp = ::closeApp)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (closeOnBackLongPress &&
            keyCode == KeyEvent.KEYCODE_BACK &&
            (event.isLongPress || event.repeatCount > 0)
        ) {
            closeApp()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    fun closeApp() {
        val app = application as AudioBookApplication
        app.playerController.stopAndClear()
        stopService(Intent(this, PlaybackService::class.java))
        finishAffinity()
    }
}