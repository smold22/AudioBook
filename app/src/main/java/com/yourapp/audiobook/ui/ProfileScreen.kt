package com.yourapp.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.yourapp.audiobook.AudioBookApplication
import com.yourapp.audiobook.data.SettingsStore
import com.yourapp.audiobook.data.sync.BackupInfo
import com.yourapp.audiobook.ui.seasonal.SeasonalTheme
import com.yourapp.audiobook.ui.seasonal.rememberSeasonalTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ProfileRowSpec(
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val onClick: () -> Unit,
)

@Composable
fun ProfileScreen(navController: NavHostController) {
    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    val themeMode by app.settingsStore.themeMode.collectAsStateWithLifecycle(
        initialValue = SettingsStore.THEME_SYSTEM,
    )
    val halloweenForcedDark = rememberSeasonalTheme() == SeasonalTheme.HALLOWEEN
    val colors = AnixartSettingsColors(
        dark = if (halloweenForcedDark) {
            true
        } else {
            when (themeMode) {
                SettingsStore.THEME_DARK -> true
                SettingsStore.THEME_LIGHT -> false
                else -> isSystemInDarkTheme()
            }
        },
    )

    Box(Modifier.fillMaxSize().background(colors.screen)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // 64.dp panel + 16.dp top padding, как в fragment_preference.xml.
            Spacer(Modifier.height(80.dp))

            if (!isTvMode) {
                AnixartCategoryLabel("Как пройти в библиотеку ↓", colors)
                AnixartPreferenceGroup(count = 1) { index ->
                    AnixartPreferenceRow(
                        icon = { AnixartPreferenceIcon(Icons.AutoMirrored.Filled.List, colors) },
                        title = "Библиотека",
                        summary = "Прочитанные книги и обновления",
                        index = index,
                        count = 1,
                        colors = colors,
                        onClick = { navController.navigate("library") },
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
            AnixartCategoryLabel("Разделы", colors)
            val rows = listOf(
                ProfileRowSpec(
                    icon = Icons.Filled.Favorite,
                    title = "Избранное",
                    summary = "Отмеченные книги",
                    onClick = { navController.navigate("favorites") },
                ),
                ProfileRowSpec(
                    icon = Icons.Filled.WatchLater,
                    title = "Буду слушать",
                    summary = "Отложенные книги",
                    onClick = { navController.navigate("watchlist") },
                ),
                ProfileRowSpec(
                    icon = Icons.Filled.Paid,
                    title = "Донаты",
                    summary = "Поддержать разработку",
                    onClick = { navController.navigate("donate") },
                ),
                ProfileRowSpec(
                    icon = Icons.Filled.Settings,
                    title = "Настройки",
                    summary = "Тема, кеш, бэкап",
                    onClick = { navController.navigate("settings") },
                ),
            )
            AnixartPreferenceGroup(count = rows.size) { index ->
                val row = rows[index]
                AnixartPreferenceRow(
                    icon = { AnixartPreferenceIcon(row.icon, colors) },
                    title = row.title,
                    summary = row.summary,
                    index = index,
                    count = rows.size,
                    colors = colors,
                    onClick = row.onClick,
                )
            }

            Spacer(Modifier.height(16.dp))
            AnixartCategoryLabel("Синхронизация", colors)
            GoogleSyncSection(colors = colors)

            Spacer(Modifier.height(GlassBottomClearance))
        }
        AnixartTabHeader(title = "Я", colors = colors)
    }
}

@Composable
private fun GoogleSyncSection(colors: AnixartSettingsColors) {
    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    val syncState by app.syncManager.state.collectAsStateWithLifecycle()
    val googleSignIn = rememberGoogleSignInController()
    val lastSyncLabel = remember(syncState.lastSyncAtMs) {
        syncState.lastSyncAtMs?.let { ts ->
            val format = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
            "Последняя синхронизация: ${format.format(Date(ts))}"
        }
    }
    var showBackupsDialog by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf<BackupInfo?>(null) }

    val syncSummary = when {
        !googleSignIn.available -> "Google Play Services не обнаружены на устройстве"
        syncState.syncing -> "Синхронизирую..."
        syncState.signedIn -> lastSyncLabel ?: "Синхронизация ещё не выполнялась"
        else -> "Избранное, «Буду слушать», история, прогресс, закладки и настройки через Cloud Firestore"
    }
    val busy = syncState.syncing || syncState.restoring
    val canSync = googleSignIn.available && !busy
    // «Восстановить из бэкапа» — цвет фона иконок настроек (меняется с темой),
    // «Выйти» — фиксированный пастельно-красный.
    val restoreButtonColors = ButtonDefaults.buttonColors(
        containerColor = colors.iconBackground,
        contentColor = colors.iconGlyph,
    )
    val signOutButtonColors = ButtonDefaults.buttonColors(
        containerColor = Color(0xFFFFDAD7),
        contentColor = Color(0xFF000000),
    )

    AnixartPreferenceGroup(count = 1) { index ->
        AnixartPreferenceRow(
            icon = { AnixartPreferenceIcon(Icons.Filled.Sync, colors) },
            title = "Синхронизация с Google",
            summary = syncSummary,
            index = index,
            count = 1,
            colors = colors,
            enabled = canSync,
            onClick = {
                if (syncState.signedIn) {
                    app.syncManager.syncNow()
                } else {
                    googleSignIn.onSignInClick()
                }
            },
            trailing = {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = colors.iconGlyph,
                    )
                } else {
                    AnixartChevron(colors)
                }
            },
        )
    }

    syncState.lastError?.let {
        Text(
            it,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
    }

    if (syncState.signedIn) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Button(
                enabled = canSync,
                colors = restoreButtonColors,
                onClick = {
                    app.syncManager.refreshBackups()
                    showBackupsDialog = true
                },
            ) {
                Text(
                    if (syncState.restoring) "Восстанавливаю..." else "Восстановить из бэкапа",
                )
            }
            VerticalDivider(
                color = colors.summary,
                thickness = 1.dp,
                modifier = Modifier.height(28.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = canSync,
                    colors = signOutButtonColors,
                    onClick = { app.syncManager.signOut() },
                ) {
                    Text("Выйти")
                }
                if (syncState.restoring) {
                    Spacer(Modifier.width(12.dp))
                    CircularProgressIndicator(
                        Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = colors.iconGlyph,
                    )
                }
            }
        }
    }

    if (showBackupsDialog) {
        BackupsDialog(
            onDismiss = { showBackupsDialog = false },
            onRestore = { backup ->
                showBackupsDialog = false
                confirmRestore = backup
            },
            onDeleteBackup = { app.syncManager.deleteBackup(it.id) },
            onClearAll = { app.syncManager.clearBackups() },
        )
    }
    confirmRestore?.let { backup ->
        ConfirmRestoreDialog(
            backup = backup,
            onDismiss = { confirmRestore = null },
            onConfirm = {
                confirmRestore = null
                app.syncManager.restoreBackup(backup.id)
            },
        )
    }
}

@Composable
private fun BackupsDialog(
    onDismiss: () -> Unit,
    onRestore: (BackupInfo) -> Unit,
    onDeleteBackup: (BackupInfo) -> Unit,
    onClearAll: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AudioBookApplication
    val backups by app.syncManager.backups.collectAsStateWithLifecycle()
    var confirmClearAll by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Восстановить из бэкапа") },
        text = {
            Column {
                Text(
                    "Выберите резервную копию по времени — данные на устройстве будут заменены.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.heightIn(min = 12.dp))
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    backups.forEach { backup ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRestore(backup) }
                                .tvFocus()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                formatBackupTime(backup.createdAtMs),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                            )
                            IconButton(
                                onClick = { onDeleteBackup(backup) },
                                modifier = Modifier.tvFocus(),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = "Удалить бэкап",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
                if (backups.isEmpty()) {
                    Text(
                        "Пока нет резервных копий. Синхронизация создаёт их автоматически.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (backups.isNotEmpty()) {
                    Spacer(Modifier.heightIn(min = 8.dp))
                    TextButton(
                        onClick = { confirmClearAll = true },
                        modifier = Modifier.tvFocus(),
                    ) {
                        Text("Очистить все бэкапы", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        },
    )
    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Очистить все бэкапы?") },
            text = {
                Text(
                    "Будут удалены все резервные копии из облака. Восстановление станет невозможным.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        onClearAll()
                    },
                ) {
                    Text("Очистить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

@Composable
private fun ConfirmRestoreDialog(
    backup: BackupInfo,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Восстановить бэкап?") },
        text = {
            Text(
                "Восстановить состояние от ${formatBackupTime(backup.createdAtMs)}?" +
                    " Текущие данные на устройстве будут заменены.",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Восстановить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        },
    )
}

private fun formatBackupTime(ms: Long): String {
    val format = SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale.getDefault())
    return format.format(Date(ms))
}
