package org.openfactor.app

import android.content.Context
import androidx.core.util.AtomicFile
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.time.TimeRangeFilter
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class ShareProblem { ACCESS_OFF, UNAVAILABLE, FAILED }

data class ShareStatus(val ledger: ShareLedger, val problem: ShareProblem? = null)

/**
 * Copies one kind of thing into Health Connect and keeps the copy true. Everything is saved here long before this runs
 * and never waits for it: whatever fails is tried again after the next change or visit. It only touches records of its
 * own type that this app wrote; Health Connect refuses anything else.
 */
class HealthSharer<L, T>(
    private val kind: Shareable<L, T>,
    private val type: KClass<out Record>,
    val action: HealthConnectAction,
    private val record: (T, Instant, ZoneId, Long) -> Record,
    private val transfers: HealthConnectTransfers,
    private val store: ShareStore,
    private val nextVersion: () -> Long,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val turn = Mutex()
    private val current = MutableStateFlow(ShareStatus(store.load()))
    val status: StateFlow<ShareStatus> = current.asStateFlow()

    suspend fun turnOn(log: L) {
        change { it.turnedOn(now().atZone(zone()).toLocalDate()) }
        sync(log)
    }

    /** Whether Android lets this kind be written at this moment. */
    suspend fun allowed(): Boolean = withContext(Dispatchers.IO) { transfers.withAccess(action) { } } is HealthConnectResult.Success

    suspend fun turnOff() = change { it.turnedOff() }

    suspend fun shareEarlier(log: L) {
        change { it.shareEarlier() }
        sync(log)
    }

    private suspend fun change(to: (ShareLedger) -> ShareLedger) = turn.withLock { keep(to(current.value.ledger)); current.value = current.value.copy(problem = null) }

    fun earlier(log: L): Int = kind.earlier(log, current.value.ledger, now(), zone())

    suspend fun sync(log: L) = syncLatest { log }

    /** Resolve a queued request after taking the lock so it cannot roll back a newer log. */
    internal suspend fun syncLatest(latest: () -> L) = turn.withLock {
        if (!current.value.ledger.enabled) return@withLock
        val log = latest()
        report(withContext(Dispatchers.IO) {
            transfers.withAccess(action) { connection ->
                val recovery = store.recovery()
                val ledger = current.value.ledger
                if (recovery != null || ledger.recovery != null || ledger.protected.isNotEmpty()) {
                    val present = kind.ready(log, now(), zone()).mapTo(mutableSetOf(), kind::id)
                    val guarded = ledger.recovered(recovery, present)
                    if (guarded != ledger) keep(guarded)
                }
                if (!ledger.cleared && recovery == null) clear(connection)
                val plan = kind.plan(log, current.value.ledger, now(), zone())
                for (gone in plan.remove.chunked(BATCH)) {
                    connection.deleteRecords(type, emptyList(), gone.map(kind::recordId))
                    keep(current.value.ledger.let { it.copy(shared = it.shared - gone.toSet()) })
                }
                if (plan.write.isNotEmpty()) {
                    val version = nextVersion()
                    for (batch in plan.write.chunked(BATCH)) {
                        // Noted before it is sent: an item deleted after a crash here is still taken back.
                        mark(batch) { ShareLedger.PENDING }
                        connection.insertRecords(batch.map { record(it.item, now(), zone(), version) })
                        mark(batch) { it.mark }
                    }
                }
            }
        })
    }

    /** Takes back every record of this kind this app ever wrote. */
    suspend fun removeAll() = turn.withLock {
        report(withContext(Dispatchers.IO) { transfers.withAccess(action, ::clear) })
    }

    private suspend fun clear(connection: HealthConnectClient) {
        connection.deleteRecords(type, TimeRangeFilter.after(Instant.EPOCH))
        keep(current.value.ledger.copy(shared = emptyMap(), cleared = true, protected = emptySet()))
    }

    private suspend fun mark(batch: List<ShareItem<T>>, with: (ShareItem<T>) -> String) =
        keep(current.value.ledger.let { it.copy(shared = it.shared + batch.associate { item -> item.id to with(item) }) })

    private suspend fun keep(ledger: ShareLedger) {
        withContext(Dispatchers.IO) { store.save(ledger) }
        current.value = current.value.copy(ledger = ledger)
    }

    private fun report(result: HealthConnectResult<Unit>) {
        current.value = current.value.copy(problem = when (result) {
            is HealthConnectResult.Success -> null
            is HealthConnectResult.ProviderUnavailable -> ShareProblem.UNAVAILABLE
            is HealthConnectResult.PermissionRequired, HealthConnectResult.PermissionRevoked -> ShareProblem.ACCESS_OFF
            HealthConnectResult.Failed -> ShareProblem.FAILED
        })
    }

    private companion object {
        /** Health Connect takes at most 1,000 records in one call. */
        const val BATCH = 500
    }
}

/** One of each per process, so two screens can never write the same record at once. */
class HealthSharers private constructor(app: Context) {
    val food = food(HealthConnectTransfers(app), store(app, "food"), HealthConnectVersions(app)::reserve)
    val workouts = workouts(HealthConnectTransfers(app), store(app, "workout"), HealthConnectVersions(app)::reserve)

    companion object {
        @Volatile private var shared: HealthSharers? = null

        fun of(context: Context): HealthSharers = shared ?: synchronized(this) {
            shared ?: HealthSharers(context.applicationContext).also { shared = it }
        }

        private fun store(app: Context, name: String) =
            ShareStore(File(app.noBackupFilesDir, "$name-sharing.json")) { WorkoutStore.sharingRecovery(app) }

        fun food(transfers: HealthConnectTransfers, store: ShareStore, nextVersion: () -> Long, now: () -> Instant = Instant::now, zone: () -> ZoneId = ZoneId::systemDefault) =
            HealthSharer(SharedFood, NutritionRecord::class, HealthConnectAction.SHARE_FOOD, FoodEntry::record, transfers, store, nextVersion, now, zone)

        fun workouts(transfers: HealthConnectTransfers, store: ShareStore, nextVersion: () -> Long, now: () -> Instant = Instant::now, zone: () -> ZoneId = ZoneId::systemDefault) =
            HealthSharer(SharedWorkout, ExerciseSessionRecord::class, HealthConnectAction.SHARE_WORKOUTS,
                { workout, _, there, version -> workout.record(there, version) }, transfers, store, nextVersion, now, zone)
    }
}

/** An unreadable file starts again from off: the next time sharing is turned on, this app's old records are cleared first. */
class ShareStore(file: File, val recovery: () -> String? = { null }) {
    private val file = AtomicFile(file)

    fun load(): ShareLedger = try {
        ShareLedger.decode(file.readFully().decodeToString())
    } catch (_: IOException) {
        ShareLedger()
    } catch (_: RuntimeException) {
        ShareLedger()
    } catch (_: org.json.JSONException) {
        ShareLedger()
    }

    fun save(ledger: ShareLedger) {
        val out = file.startWrite()
        try {
            out.write(ledger.encode().encodeToByteArray())
            file.finishWrite(out)
        } catch (error: IOException) {
            file.failWrite(out)
            throw error
        }
    }
}
