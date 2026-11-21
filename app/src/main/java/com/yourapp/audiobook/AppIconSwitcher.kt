package com.yourapp.audiobook

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Поддержка иконки лаунчера в корректном состоянии. Выбор иконки из настроек
 * убран: всегда используется стандартная. Сама [LauncherActivity] (цель
 * activity-alias) остаётся включённой.
 */
object AppIconSwitcher {

    private const val DEFAULT_ALIAS = "LauncherIconDefault"

    private val aliases = listOf(
        "LauncherIconDefault",
        "LauncherIconAlt1",
        "LauncherIconAlt2",
        "LauncherIconAlt3",
        "LauncherIconAlt4",
        "LauncherIconAlt5",
    )

    fun applyDefault(context: Context) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(
            ComponentName(context, LauncherActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        // Сначала отключаем все алиасы, затем включаем стандартный — чтобы
        // у лаунчера не было окна с двумя активными иконками одновременно.
        aliases.forEach { alias ->
            pm.setComponentEnabledSetting(
                ComponentName(context, "com.yourapp.audiobook.$alias"),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        pm.setComponentEnabledSetting(
            ComponentName(context, "com.yourapp.audiobook.$DEFAULT_ALIAS"),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}
