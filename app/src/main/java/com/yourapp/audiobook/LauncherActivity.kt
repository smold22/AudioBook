package com.yourapp.audiobook

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.yourapp.audiobook.data.SettingsStore

/**
 * Точка входа приложения. Режим управления выбирается автоматически
 * по типу устройства: смартфон/планшет — сенсорный экран ([MainActivity]),
 * Android TV — пульт ДУ ([TvActivity]).
 */
class LauncherActivity : ComponentActivity() {

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.argb(0xE6, 0xFF, 0xFB, 0xFE),
                android.graphics.Color.argb(0xE6, 0x1C, 0x1B, 0x1F),
            ),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        (application as AudioBookApplication).prepareLastBookOnLaunch()
        UiModeRouter.launchForMode(this, SettingsStore.UI_MODE_AUTO)
    }
}
