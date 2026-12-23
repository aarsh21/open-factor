package org.openfactor.app

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val JOB = "open-factor-history"
private val serial = Mutex()
private class IdentityChanged : Exception()
private class RecoveryPending : Exception()
private class EditingHistory : Exception()

private fun scheduleUpload(context: Context) {
    val work = OneTimeWorkRequestBuilder<HistoryUploadWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(JOB, ExistingWorkPolicy.KEEP, work)
}

/** Background jobs only drain immutable uploads. Only the live command owner installs downloads. */
class HistoryUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        serial.withLock {
            val session = SyncVault(applicationContext).load() ?: return@withLock Result.success()
            try {
                SyncLedger(applicationContext, "open_factor").use { ledger ->
                    if (ledger.connected(session.sessionId) && ledger.pending() > 0) upload(session, ledger)
                }
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.retryable()) Result.retry() else Result.failure()
            }
        }
    }
}

private fun Exception.retryable() = when (this) {
    is SyncHttpException -> status >= 500 || status == 429 || status == 408
    else -> this is IOException
}

private suspend fun upload(session: SyncSession, ledger: SyncLedger): SyncApi {
    val api = SyncApi(session.server, session.token)
    if (api.info() != session.serverId || api.summary().generation != session.generation) throw IdentityChanged()
    var singles = false
    while (true) {
        currentCoroutineContext().ensureActive()
        val waiting = ledger.batch(session.sessionId)
        val batch = if (singles && waiting.length() > 1) org.json.JSONArray().put(waiting.getJSONObject(0)) else waiting
        if (batch.length() == 0) break
        val results = try {
            api.push(session.generation, batch)
        } catch (failure: SyncHttpException) {
            if (failure.status != 413) throw failure
            // A batch refusal says nothing about which workout was too large. Retry unchanged,
            // individually; only a single rejected operation goes back to pending.
            if (batch.length() == 1) ledger.rejectedSize(session.sessionId, batch.getJSONObject(0))
            singles = true
            continue
        }
        ledger.acknowledge(session.sessionId, batch, results)
    }
    return api
}

internal class HistorySync(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: WorkoutStore,
    private val commands: () -> WorkoutCommands,
) : SyncActions {
    override val state = MutableStateFlow(SyncUiState())
    private val vault = SyncVault(context)
    private val ledger get() = store.ledger
    private var preview: SyncSession? = null
    @Volatile private var session: SyncSession? = null
    @Volatile private var closed = false

    fun foreground() {
        if (!SyncVault.exists(context)) return
        runAction {
            commands() // Startup recovery must finish before the first network request.
            if (store.hasRecoveryPayloads()) throw RecoveryPending()
            val saved = vault.load() ?: throw IdentityChanged()
            if (!ledger.connected(saved.sessionId)) throw IdentityChanged()
            session = saved
            state.update { it.copy(connected = true, server = saved.server, username = saved.username, sessionId = saved.sessionId) }
            refreshStatus()
            exchange()
        }
    }

    fun historyChanged() {
        if (session == null || ledger.applyingRemote) return
        scope.launch(Dispatchers.IO) {
            if (session == null || closed) return@launch
            scheduleUpload(context)
            syncNow()
        }
    }

    fun close() { closed = true }

    /** Called under the commands lock before restore. A late response cannot pass the session check. */
    fun beforeRestore() {
        if (!SyncVault.exists(context) && session == null && preview == null) return
        store.pauseSync()
        session = null
        preview = null
        vault.clear()
        WorkManager.getInstance(context).cancelUniqueWork(JOB)
        state.value = SyncUiState(error = "Sync paused for restore. Reconnect to review and combine histories.")
    }

    private fun runAction(keepError: Boolean = false, block: suspend () -> Unit) {
        scope.launch(Dispatchers.IO) {
            serial.withLock {
                if (closed) return@withLock
                state.update { it.copy(busy = true, error = if (keepError) it.error else null) }
                try {
                    block()
                    refreshStatus()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e.retryable() && session != null) runCatching { scheduleUpload(context) }
                    runCatching { refreshStatus() }
                    state.update { it.copy(error = e.messageForUser()) }
                } finally {
                    state.update { it.copy(busy = false) }
                }
            }
        }
    }

    private fun Exception.messageForUser(): String = when (this) {
        is RecoveryPending -> "Finish recovering local data before connecting."
        is EditingHistory -> "Finish editing this workout, then sync again."
        is IdentityChanged -> "Server or saved session changed. Disconnect and reconnect to review history."
        is SyncHttpException -> when (status) {
            401, 403 -> if (session == null) "Check your username and password." else "Session expired. Disconnect and sign in again."
            409 -> "Server history changed. Reconnect to review your workouts."
            413 -> "A workout is too large to sync. It is still on this phone."
            429 -> "Too many requests. Try again later."
            else -> "Server returned $status. Your local history is safe."
        }
        is IllegalArgumentException -> if (session == null) "Check the HTTPS address and sign-in details." else "Workout could not be synced. Local data was preserved."
        is IOException -> "Couldn't reach the server. Check your connection and HTTPS address."
        else -> "Couldn't complete sync. Review your local data and try again."
    }

    private fun refreshStatus() {
        val saved = session ?: return
        if (!ledger.connected(saved.sessionId)) return
        val pending = ledger.pending()
        val last = ledger.lastSync()
        val conflicts = ledger.conflicts()
        val sizeWarning = if (ledger.oversized()) "A workout is too large to sync. Shorten its notes and try again." else null
        state.update { it.copy(pending = pending, lastSync = last, conflicts = conflicts, error = it.error ?: sizeWarning) }
    }

    override fun signIn(server: String, username: String, password: String) = runAction {
        check(session == null && preview == null)
        if (store.hasRecoveryPayloads()) throw RecoveryPending()
        val api = SyncApi(server)
        val identity = api.info()
        val login = api.login(username.trim(), password, Build.MODEL.take(64).ifBlank { "Android" })
        val client = SyncApi(api.server, login.token)
        val candidate = try {
            val summary = client.summary()
            SyncSession(api.server, username.trim(), identity, login.accountId, login.sessionId, login.token, summary.generation) to summary.count
        } catch (failure: Exception) {
            runCatching { client.revoke(login.sessionId) }
            throw failure
        }
        val (saved, remoteCount) = candidate
        preview = saved
        // Decide and attach under the same lock as Finish. A workout completed during login must
        // still get the upload question, even if the phone was empty when Sign in was tapped.
        try {
            val owner = commands()
            owner.withSnapshot { data ->
                val count = data.history.count { it.finishedAt != null }
                if (count == 0) attach(saved, owner, data)
                else state.value = SyncUiState(saved.server, saved.username, busy = true, preview = SyncPreview(count, remoteCount))
            }
        } catch (failure: Exception) {
            preview = null
            runCatching { client.revoke(login.sessionId) }
            throw failure
        }
        // No uploads on an empty phone. This authenticated client just verified the server
        // and generation; pull with that generation rather than repeating both round trips.
        if (session === saved) download(saved, client)
    }

    override fun cancelPreview() = runAction {
        val candidate = preview ?: return@runAction
        preview = null
        state.value = SyncUiState(server = candidate.server, username = candidate.username)
        runCatching { SyncApi(candidate.server, candidate.token).revoke(candidate.sessionId) }
    }

    override fun confirmMerge() = runAction {
        val saved = checkNotNull(preview)
        val owner = commands()
        owner.withSnapshot { data -> attach(saved, owner, data) }
        refreshStatus()
        exchange()
    }

    private fun attach(saved: SyncSession, owner: WorkoutCommands, data: AppData) {
        check(!closed && preview === saved && owner.flushPendingSaves())
        if (store.hasRecoveryPayloads()) throw RecoveryPending()
        vault.save(saved)
        try {
            store.connect(saved.sessionId, data)
        } catch (e: Exception) {
            vault.clear()
            throw e
        }
        session = saved
        preview = null
        state.value = SyncUiState(saved.server, saved.username, connected = true, busy = true, sessionId = saved.sessionId)
    }

    private fun install(saved: SyncSession, page: () -> SyncPage) {
        val owner = commands()
        owner.withSnapshot { data ->
            check(!closed && session === saved && ledger.connected(saved.sessionId))
            val update = page()
            if (update.changes.isEmpty()) {
                ledger.advanceUnchanged(update)
                return@withSnapshot
            }
            if (update.changes.any { it.id == data.pastWorkoutEdit?.original?.id }) throw EditingHistory()
            val merged = update.merged(data)
            ledger.install(update) { owner.installSyncedHistory(merged) }
        }
    }

    private suspend fun exchange() {
        val saved = session ?: return
        download(saved, upload(saved, ledger))
    }

    private suspend fun download(saved: SyncSession, api: SyncApi) {
        do {
            currentCoroutineContext().ensureActive()
            val cursor = ledger.cursor(saved.sessionId)
            val json = api.pull(saved.generation, cursor, 16)
            val more = json.getBoolean("more")
            val next = json.getLong("cursor")
            check(!more || next > cursor)
            if (json.getJSONArray("changes").length() != 0 || cursor != next) {
                install(saved) { ledger.page(saved.sessionId, json) }
            }
        } while (more)
        ledger.markSynced(saved.sessionId)
    }

    override fun syncNow() = runAction { exchange() }

    private fun loadDevices() {
        val saved = session ?: return
        val devices = SyncApi(saved.server, saved.token).devices()
        if (session === saved) state.update { it.copy(devices = devices) }
    }

    override fun refreshDevices() = runAction(keepError = true) { loadDevices() }

    override fun revoke(sessionId: String) = runAction {
        val saved = checkNotNull(session)
        check(sessionId != saved.sessionId)
        SyncApi(saved.server, saved.token).revoke(sessionId)
        loadDevices()
    }

    override fun resolve(id: String, keepLocal: Boolean) = runAction {
        val saved = checkNotNull(session)
        val conflict = state.value.conflicts.single { it.id == id }
        install(saved) { ledger.resolve(saved.sessionId, conflict, keepLocal) }
        exchange()
    }

    override fun disconnect() = runAction {
        val saved = session
        commands().withSnapshot {
            store.pauseSync()
            vault.clear()
            session = null
            WorkManager.getInstance(context).cancelUniqueWork(JOB)
            state.value = SyncUiState()
        }
        if (saved != null) runCatching { SyncApi(saved.server, saved.token).revoke(saved.sessionId) }.onFailure {
            state.update { s -> s.copy(error = "Disconnected locally. Revoke this device from another phone when online.") }
        }
    }
}
