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
            try {
                val session = SyncVault(applicationContext).load() ?: return@withLock Result.success()
                if (!WorkoutStore.usesLedger(applicationContext)) return@withLock Result.success()
                SyncLedger(applicationContext, "open_factor").use { ledger ->
                    when (ledger.uploadState(session.sessionId)) {
                        UploadState.DETACHED, UploadState.IDLE -> return@withLock Result.success()
                        UploadState.PENDING -> upload(session, ledger)
                    }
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
    val server = api.info()
    if (server.id != session.serverId || api.summary().generation != session.generation) throw IdentityChanged()
    var mode = UploadMode.BATCH
    var acceptedWithout: String? = null
    while (true) {
        currentCoroutineContext().ensureActive()
        val waiting = ledger.batch(session.sessionId, server.acceptsPartialReps)
        val batch = mode.select(waiting)
        if (batch.length() == 0) break
        val withPartials = server.acceptsPartialReps && batch.getJSONObject(0).getString("opId") != acceptedWithout
        val results = try {
            // What was frozen for a server that has since gone back to an older version is the only batch this changes.
            api.push(session.generation, if (withPartials) batch else batch.withoutPartialReps())
        } catch (failure: SyncHttpException) {
            if (failure.code == "operation_id_reuse" && withPartials) {
                // It was accepted while the server was an older version, and the answer was lost: what that version was sent is what it has.
                if (batch.length() == 1) acceptedWithout = batch.getJSONObject(0).getString("opId")
                mode = UploadMode.SINGLE
                continue
            }
            if (failure.status != 413) throw failure
            // A batch refusal says nothing about which workout was too large. Retry unchanged,
            // individually; only a single rejected operation goes back to pending.
            if (batch.length() == 1) ledger.rejectedSize(session.sessionId, batch.getJSONObject(0))
            mode = UploadMode.SINGLE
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
    private sealed interface Connection {
        data object Offline : Connection
        data class Preview(val candidate: SyncSession) : Connection
        data class Connected(val saved: SyncSession) : Connection
        data object Closed : Connection
    }

    @Volatile private var connection: Connection = Connection.Offline
    @Volatile private var generation = 0L
    private val session get() = (connection as? Connection.Connected)?.saved
    private val preview get() = (connection as? Connection.Preview)?.candidate
    private val closed get() = connection == Connection.Closed

    fun foreground() {
        if (!SyncVault.exists(context)) return
        runAction { started ->
            val owner = commands()
            if (store.hasRecoveryPayloads()) throw RecoveryPending()
            val saved = vault.load() ?: throw IdentityChanged()
            owner.withSnapshot {
                check(!closed && generation == started)
                // The app may have died while it was connecting: saves would never reach the server.
                if (!store.connected(saved.sessionId)) throw IdentityChanged()
                connection = Connection.Connected(saved)
                state.update { it.copy(connected = true, server = saved.server, username = saved.username, sessionId = saved.sessionId) }
            }
            refreshStatus()
            exchange()
        }
    }

    fun historyChanged() {
        val owner = session ?: return
        if (ledger.applyingReplacement) return
        scope.launch(Dispatchers.IO) {
            if (session !== owner) return@launch
            scheduleUpload(context)
            syncNow()
        }
    }

    fun close() { connection = Connection.Closed }

    /** Under the command lock, only after the snapshot and ledger detachment have committed. */
    fun afterRestore() {
        generation++
        val wasLinked = connection is Connection.Connected || connection is Connection.Preview || SyncVault.exists(context)
        if (!closed) connection = Connection.Offline
        state.value = if (wasLinked) SyncUiState(error = "Sync paused for restore. Reconnect to review and combine histories.")
            else SyncUiState()
        if (wasLinked) {
            // The ledger is authoritative even if a process dies during housekeeping.
            runCatching { vault.clear() }
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(JOB) }
        }
    }

    private fun runAction(keepError: Boolean = false, block: suspend (Long) -> Unit) {
        val started = generation
        scope.launch(Dispatchers.IO) {
            serial.withLock {
                if (closed || generation != started) return@withLock
                state.update { it.copy(busy = true, error = if (keepError) it.error else null) }
                try {
                    block(started)
                    refreshStatus()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (closed || generation != started) return@withLock
                    if (e.retryable() && session != null) runCatching { scheduleUpload(context) }
                    runCatching { refreshStatus() }
                    state.update { if (generation == started) it.copy(error = e.messageForUser()) else it }
                } finally {
                    state.update { it.copy(busy = false) }
                }
            }
        }
    }

    private fun Exception.messageForUser(): String = when (this) {
        is RecoveryPending -> "Finish recovering local data before connecting."
        is EditingHistory -> "Finish editing this workout, then sync again."
        is IdentityChanged -> if (session == null) "Saved session changed. Sign in again to review history."
            else "Server or saved session changed. Disconnect and reconnect to review history."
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
        state.update { if (session !== saved) it else it.copy(pending = pending, lastSync = last, conflicts = conflicts, error = it.error ?: sizeWarning) }
    }

    override fun signIn(server: String, username: String, password: String) = runAction { started ->
        check(session == null && preview == null)
        if (store.hasRecoveryPayloads()) throw RecoveryPending()
        val api = SyncApi(server)
        val identity = api.info().id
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
        // Decide and attach under the same lock as Finish. A workout completed during login must
        // still get the upload question, even if the phone was empty when Sign in was tapped.
        try {
            val owner = commands()
            owner.withSnapshot { data ->
                check(!closed && generation == started)
                connection = Connection.Preview(saved)
                val count = data.history.count { it.finishedAt != null }
                if (count == 0) attach(saved, owner, data)
                else state.value = SyncUiState(saved.server, saved.username, busy = true, preview = SyncPreview(count, remoteCount))
            }
        } catch (failure: Exception) {
            if (preview === saved) connection = Connection.Offline
            runCatching { client.revoke(login.sessionId) }
            throw failure
        }
        // No uploads on an empty phone. This authenticated client just verified the server
        // and generation; pull with that generation rather than repeating both round trips.
        if (session === saved) download(saved, client)
    }

    override fun cancelPreview() = runAction {
        val candidate = preview ?: return@runAction
        connection = Connection.Offline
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
        connection = Connection.Connected(saved)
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
            val step = downloadStep(cursor, json.getLong("cursor"), json.getBoolean("more"), json.getJSONArray("changes").length())
            if (step != DownloadStep.CURRENT) {
                install(saved) { ledger.page(saved.sessionId, json, cursor) }
            }
        } while (step == DownloadStep.CONTINUE)
        if (session === saved) ledger.markSynced(saved.sessionId)
    }

    override fun syncNow() = runAction { exchange() }

    private fun loadDevices() {
        val saved = session ?: return
        val devices = SyncApi(saved.server, saved.token).devices()
        state.update { if (session === saved) it.copy(devices = devices) else it }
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
            connection = Connection.Offline
            WorkManager.getInstance(context).cancelUniqueWork(JOB)
            state.value = SyncUiState()
        }
        if (saved != null) runCatching { SyncApi(saved.server, saved.token).revoke(saved.sessionId) }.onFailure {
            state.update { s -> s.copy(error = "Disconnected locally. Revoke this device from another phone when online.") }
        }
    }
}

/** For a server that cannot store them: the partials stay on this phone and everything else still syncs. */
internal fun org.json.JSONArray.withoutPartialReps(): org.json.JSONArray = org.json.JSONArray(toString()).also { operations ->
    repeat(operations.length()) { operations.getJSONObject(it).optJSONObject("workout")?.syncedSets()?.forEach { set -> set.remove("partialReps") } }
}

internal enum class UploadMode {
    BATCH, SINGLE;

    fun select(waiting: org.json.JSONArray) =
        if (this == SINGLE && waiting.length() > 1) org.json.JSONArray().put(waiting.getJSONObject(0)) else waiting
}

internal enum class DownloadStep { CURRENT, LAST_PAGE, CONTINUE }

internal fun downloadStep(cursor: Long, next: Long, more: Boolean, count: Int): DownloadStep {
    require(next >= cursor && (next > cursor || !more && count == 0))
    return when {
        more -> DownloadStep.CONTINUE
        next > cursor -> DownloadStep.LAST_PAGE
        else -> DownloadStep.CURRENT
    }
}
