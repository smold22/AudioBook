package com.yourapp.audiobook.data.sync

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.yourapp.audiobook.data.BookmarksStore
import com.yourapp.audiobook.data.FavoritesStore
import com.yourapp.audiobook.data.HistoryStore
import com.yourapp.audiobook.data.LibraryStore
import com.yourapp.audiobook.data.LibraryUpdatesStore
import com.yourapp.audiobook.data.ProgressStore
import com.yourapp.audiobook.data.SettingsStore
import com.yourapp.audiobook.data.WatchlistStore
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SyncState(
    val signedIn: Boolean = false,
    val accountEmail: String? = null,
    val syncing: Boolean = false,
    val restoring: Boolean = false,
    val lastSyncAtMs: Long? = null,
    val lastError: String? = null,
)

/**
 * Синхронизация состояния приложения (избранное, история, прогресс, закладки,
 * настройки) через Firebase Authentication (вход через Google) и Cloud Firestore.
 */
class SyncManager(
    private val context: Context,
    private val favoritesStore: FavoritesStore,
    private val watchlistStore: WatchlistStore,
    private val historyStore: HistoryStore,
    private val progressStore: ProgressStore,
    private val bookmarksStore: BookmarksStore,
    private val settingsStore: SettingsStore,
    private val libraryStore: LibraryStore? = null,
    private val libraryUpdatesStore: LibraryUpdatesStore? = null,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val gson: Gson = GsonBuilder().create()
    private val firebaseAuth = FirebaseAuth.getInstance()
    private val store = FirebaseSyncStore(gson)
    private val syncStateStore = SyncStateStore(context)

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private val _backups = MutableStateFlow<List<BackupInfo>>(emptyList())
    val backups: StateFlow<List<BackupInfo>> = _backups.asStateFlow()

    private val _pendingAuth = MutableStateFlow<Intent?>(null)
    val pendingAuth: StateFlow<Intent?> = _pendingAuth.asStateFlow()

    private var started = false
    private var reSyncQueued = false

    fun start() {
        if (started) return
        started = true
        observeLocalChanges()
        currentUser()?.let {
            _state.update { s ->
                s.copy(signedIn = true, accountEmail = it.email ?: s.accountEmail)
            }
        }
    }

    /**
     * Записывает время каждого локального изменения данных/настроек.
     * Без этого при синхронизации устаревшие данные из облака затирали бы
     * свежие локальные правки (last-write-wins не мог определить победителя).
     */
    private fun observeLocalChanges() {
        scope.launch {
            val flows = mutableListOf(
                favoritesStore.changes,
                watchlistStore.changes,
                historyStore.changes,
                progressStore.changes,
                bookmarksStore.changes,
                settingsStore.changes,
            )
            libraryStore?.changes?.let { flows += it }
            libraryUpdatesStore?.changes?.let { flows += it }
            merge(*flows.toTypedArray()).collect {
                if (_state.value.syncing || _state.value.restoring) return@collect
                syncStateStore.recordChange()
            }
        }
    }

    fun buildSignInClient(): GoogleSignInClient? {
        val clientId = webClientId()
        return runCatching {
            val builder = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestScopes(Scope(DRIVE_FILE_SCOPE))
                .requestEmail()
            if (!clientId.isNullOrBlank()) builder.requestIdToken(clientId)
            GoogleSignIn.getClient(context, builder.build())
        }.getOrNull()
    }

    fun consumePendingAuth() {
        _pendingAuth.value = null
    }

    /**
     * Вход через Google на Android TV: диалог выбора аккаунта (GoogleSignIn)
     * на ТВ не поддерживается, поэтому используется аккаунт Google из настроек
     * устройства (AccountManager) и OAuth-токен через GoogleAuthUtil.
     */
    fun signInWithTvAccount() {
        if (_state.value.syncing || _state.value.restoring) return
        if (currentUser() != null) {
            syncNow()
            return
        }
        scope.launch {
            runCatching { signInWithTvToken() }
                .onSuccess { email ->
                    _state.update { s ->
                        s.copy(
                            signedIn = true,
                            accountEmail = email ?: s.accountEmail,
                            lastError = null,
                        )
                    }
                    doSync()
                }
                .onFailure { e ->
                    if (e is UserRecoverableAuthException) {
                        _pendingAuth.value = e.intent
                        _state.update {
                            it.copy(lastError = "Требуется подтверждение доступа в окне Google")
                        }
                    } else {
                        _state.update { s -> s.copy(lastError = "Ошибка входа: ${e.message}") }
                    }
                }
        }
    }

    private suspend fun signInWithTvToken(): String? = withContext(Dispatchers.IO) {
        val am = AccountManager.get(context)
        val clientId = webClientId()
            ?: throw IllegalStateException("Не найден web-клиент (oauth_client) в google-services.json")
        var accounts = am.getAccountsByType(GoogleAuthUtil.GOOGLE_ACCOUNT_TYPE)
        if (accounts.isEmpty()) {
            // На Android 15+ аккаунты скрыты, пока приложение не получило доступ:
            // запрашиваем его через GMS (может потребовать подтверждение пользователя).
            GoogleAuthUtil.requestGoogleAccountsAccess(context)
            accounts = am.getAccountsByType(GoogleAuthUtil.GOOGLE_ACCOUNT_TYPE)
        }
        val account = accounts.firstOrNull()
            ?: throw IllegalStateException("Аккаунт Google не найден на устройстве")
        val token = GoogleAuthUtil.getToken(
            context,
            account,
            "audience:server:client_id:$clientId",
        )
        try {
            firebaseAuth
                .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                .awaitTask()
        } finally {
            runCatching { GoogleAuthUtil.invalidateToken(context, token) }
        }
        account.name
    }

    private fun webClientId(): String? = runCatching {
        val resId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName,
        )
        if (resId != 0) context.getString(resId) else null
    }.getOrNull()

    fun onSignInOK(account: GoogleSignInAccount) {
        val idToken = account.idToken
        if (idToken == null) {
            _state.update {
                it.copy(lastError = "Не удалось получить токен Google — в google-services.json нет web-клиента (oauth_client)")
            }
            return
        }
        scope.launch {
            runCatching {
                firebaseAuth
                    .signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
                    .awaitTask()
            }.onSuccess {
                _state.update { s ->
                    s.copy(
                        signedIn = true,
                        accountEmail = account.email ?: s.accountEmail,
                        lastError = null,
                    )
                }
                doSync()
            }.onFailure {
                _state.update { s -> s.copy(lastError = "Ошибка входа: ${it.message}") }
            }
        }
    }

    fun onSignInError(throwable: Throwable) {
        val message = if (throwable is ApiException &&
            throwable.statusCode == GoogleSignInStatusCodes.SIGN_IN_CANCELLED
        ) {
            "Вход отменён"
        } else {
            "Ошибка входа: ${throwable.message}"
        }
        _state.update { s -> s.copy(lastError = message) }
    }

    fun signOut() {
        scope.launch {
            runCatching { firebaseAuth.signOut() }
            runCatching {
                GoogleSignIn.getClient(context, GoogleSignInOptions.DEFAULT_SIGN_IN).signOut()
            }
            _state.value = SyncState()
            _backups.value = emptyList()
        }
    }

    fun syncNow() {
        if (_state.value.syncing || _state.value.restoring) {
            reSyncQueued = true
            return
        }
        scope.launch { doSync() }
    }

    /** Обновляет список доступных резервных копий. */
    fun refreshBackups() {
        currentUser()?.let { user ->
            scope.launch { refreshBackups(user.uid) }
        }
    }

    /** Восстанавливает выбранную резервную копию из облака. */
    fun restoreBackup(backupId: String) {
        if (_state.value.syncing || _state.value.restoring) return
        scope.launch { doRestore(backupId) }
    }

    /** Удаляет одну резервную копию из облака. */
    fun deleteBackup(backupId: String) {
        currentUser()?.let { user ->
            scope.launch {
                runCatching { store.deleteBackup(user.uid, backupId) }
                    .onSuccess { _backups.value = store.listBackups(user.uid) }
                    .onFailure { e ->
                        _state.update { s -> s.copy(lastError = "Ошибка удаления бэкапа: ${e.message}") }
                    }
            }
        }
    }

    /** Удаляет все резервные копии пользователя из облака. */
    fun clearBackups() {
        currentUser()?.let { user ->
            scope.launch {
                runCatching { store.clearBackups(user.uid) }
                    .onSuccess { _backups.value = emptyList() }
                    .onFailure { e ->
                        _state.update { s -> s.copy(lastError = "Ошибка очистки бэкапов: ${e.message}") }
                    }
            }
        }
    }

    private suspend fun refreshBackups(uid: String) {
        runCatching { store.listBackups(uid) }
            .onSuccess { _backups.value = it }
    }

    private suspend fun doRestore(backupId: String) = mutex.withLock {
        val user = currentUser() ?: return@withLock
        if (_state.value.syncing || _state.value.restoring) return@withLock
        _state.update { it.copy(restoring = true, lastError = null) }
        try {
            val data = store.readBackup(user.uid, backupId)
                ?: throw IllegalStateException("Резервная копия не найдена")
            applyLocal(data)
            store.write(user.uid, data.copy(updatedAtMs = System.currentTimeMillis()))
            syncStateStore.recordChange()
            _state.update {
                it.copy(lastSyncAtMs = System.currentTimeMillis(), lastError = null)
            }
            _backups.value = store.listBackups(user.uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { s -> s.copy(lastError = "Ошибка восстановления: ${e.message}") }
        } finally {
            _state.update { it.copy(restoring = false) }
        }
    }

    private suspend fun doSync() = mutex.withLock {
        val user = currentUser() ?: return@withLock
        if (_state.value.syncing || _state.value.restoring) return@withLock
        _state.update { it.copy(syncing = true, lastError = null) }
        try {
            val uid = user.uid
            val localChangedAt = syncStateStore.lastChangeMs()
            val local = snapshotLocal()

            val remote = store.read(uid)

            // Пользователь мог выйти из аккаунта во время сетевого обмена — не пишем чужие данные.
            if (currentUser()?.uid != uid) return@withLock

            // Побеждают данные той стороны, которая менялась позже (last-write-wins).
            // При неизвестных метках времени (0) — объединяем, сохраняя записи обеих сторон.
            // Пустой новый аккаунт забирает данные из облака, старый — не теряет локальное.
            val merged: SyncData = when {
                remote == null -> local
                localChangedAt > 0L && remote.updatedAtMs > 0L && localChangedAt >= remote.updatedAtMs -> local
                !hasLocalData(local) && localChangedAt == 0L -> remote
                else -> remote.unionWith(local)
            }

            if (merged !== local) {
                // Перечитываем текущее локальное состояние и объединяем с результатом,
                // чтобы не затереть правки, сделанные во время сетевого обмена.
                val currentLocal = snapshotLocal()
                applyLocal(currentLocal.unionWith(merged))
            }
            store.write(uid, merged.copy(updatedAtMs = System.currentTimeMillis()))
            // Локальная копия теперь равна облачной — фиксируем время,
            // чтобы последующие правки этого устройства побеждали при слиянии.
            syncStateStore.recordChange()
            _state.update {
                it.copy(lastSyncAtMs = System.currentTimeMillis(), lastError = null)
            }
            _backups.value = store.listBackups(uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { s -> s.copy(lastError = "Ошибка синхронизации: ${e.message}") }
        } finally {
            _state.update { it.copy(syncing = false) }
            if (reSyncQueued && !_state.value.restoring) {
                reSyncQueued = false
                syncNow()
            }
        }
    }

    private suspend fun snapshotLocal(): SyncData = withContext(Dispatchers.IO) {
        SyncData(
            updatedAtMs = syncStateStore.lastChangeMs(),
            favorites = favoritesStore.snapshot(),
            watchlist = watchlistStore.snapshot(),
            history = historyStore.snapshot(),
            progress = progressStore.snapshot(),
            bookmarks = bookmarksStore.snapshot(),
            settings = settingsStore.snapshotAll(),
            library = libraryStore?.snapshot().orEmpty(),
            libraryUpdates = libraryUpdatesStore?.snapshot() ?: com.yourapp.audiobook.data.LibraryUpdatesState(),
            libraryCollections = libraryStore?.snapshotCollections().orEmpty(),
        )
    }

    private fun hasLocalData(data: SyncData): Boolean =
        data.favorites.isNotEmpty() ||
            data.watchlist.isNotEmpty() ||
            data.history.isNotEmpty() ||
            data.progress.isNotEmpty() ||
            data.bookmarks.isNotEmpty() ||
            data.library.isNotEmpty() ||
            data.libraryUpdates.events.isNotEmpty() ||
            data.libraryUpdates.series.isNotEmpty() ||
            data.libraryUpdates.authors.isNotEmpty() ||
            data.libraryUpdates.books.isNotEmpty() ||
            data.libraryCollections.isNotEmpty()

    private suspend fun applyLocal(data: SyncData) {
        favoritesStore.restore(data.favorites)
        watchlistStore.restore(data.watchlist)
        historyStore.restore(data.history.take(MAX_HISTORY_ENTRIES))
        progressStore.restore(data.progress)
        bookmarksStore.restore(data.bookmarks)
        settingsStore.restoreAll(data.settings)
        libraryStore?.restore(data.library)
        libraryStore?.restoreCollections(data.libraryCollections)
        libraryUpdatesStore?.restore(data.libraryUpdates)
    }

    fun currentUser(): FirebaseUser? = firebaseAuth.currentUser

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val MAX_HISTORY_ENTRIES = 100
    }
}
