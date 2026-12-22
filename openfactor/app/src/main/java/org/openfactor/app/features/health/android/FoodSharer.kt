package org.openfactor.app

import android.content.Context
import androidx.core.util.AtomicFile
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class FoodShareProblem { ACCESS_OFF, UNAVAILABLE, FAILED }

data class FoodShareStatus(val ledger: FoodShareLedger, val problem: FoodShareProblem? = null)

/**
 * Copies the food log into Health Connect and keeps the copy true. The log is saved long before this runs and never
 * waits for it: whatever fails here is tried again after the next change or visit. It only touches nutrition records
 * this app wrote; Health Connect refuses anything else.
 */
class FoodSharer(
    private val transfers: HealthConnectTransfers,
    private val store: FoodShareStore,
    private val nextVersion: () -> Long,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val turn = Mutex()
    private val current = MutableStateFlow(FoodShareStatus(store.load()))
    val status: StateFlow<FoodShareStatus> = current.asStateFlow()

    suspend fun turnOn(log: NutritionLog) {
        change { it.turnedOn(now().atZone(zone()).toLocalDate()) }
        sync(log)
    }

    suspend fun turnOff() = change { it.turnedOff() }

    suspend fun shareEarlier(log: NutritionLog) {
        change { it.shareEarlier() }
        sync(log)
    }

    private suspend fun change(to: (FoodShareLedger) -> FoodShareLedger) = turn.withLock { keep(to(current.value.ledger)); current.value = current.value.copy(problem = null) }

    suspend fun sync(log: NutritionLog) = turn.withLock {
        if (!current.value.ledger.enabled) return@withLock
        report(withContext(Dispatchers.IO) {
            transfers.withAccess(HealthConnectAction.SHARE_FOOD) { connection ->
                if (!current.value.ledger.cleared) clear(connection)
                val plan = log.planSharing(current.value.ledger, now(), zone())
                for (gone in plan.remove.chunked(BATCH)) {
                    connection.deleteRecords(NutritionRecord::class, emptyList(), gone.map(::foodRecordId))
                    keep(current.value.ledger.let { it.copy(shared = it.shared - gone.toSet()) })
                }
                if (plan.write.isNotEmpty()) {
                    val version = nextVersion()
                    for (batch in plan.write.chunked(BATCH)) {
                        // Noted before it is sent: an entry deleted after a crash here is still taken back.
                        mark(batch) { FoodShareLedger.PENDING }
                        connection.insertRecords(batch.map { it.record(now(), zone(), version) })
                        mark(batch) { it.mark }
                    }
                }
            }
        })
    }

    /** Takes back every nutrition record this app ever wrote. */
    suspend fun removeAll() = turn.withLock {
        report(withContext(Dispatchers.IO) { transfers.withAccess(HealthConnectAction.SHARE_FOOD, ::clear) })
    }

    private suspend fun clear(connection: HealthConnectClient) {
        connection.deleteRecords(NutritionRecord::class, TimeRangeFilter.after(Instant.EPOCH))
        keep(current.value.ledger.copy(shared = emptyMap(), cleared = true))
    }

    private suspend fun mark(batch: List<SharedFood>, with: (SharedFood) -> String) =
        keep(current.value.ledger.let { it.copy(shared = it.shared + batch.associate { food -> food.entry.id to with(food) }) })

    private suspend fun keep(ledger: FoodShareLedger) {
        withContext(Dispatchers.IO) { store.save(ledger) }
        current.value = current.value.copy(ledger = ledger)
    }

    private fun report(result: HealthConnectResult<Unit>) {
        current.value = current.value.copy(problem = when (result) {
            is HealthConnectResult.Success -> null
            is HealthConnectResult.ProviderUnavailable -> FoodShareProblem.UNAVAILABLE
            is HealthConnectResult.PermissionRequired, HealthConnectResult.PermissionRevoked -> FoodShareProblem.ACCESS_OFF
            HealthConnectResult.Failed -> FoodShareProblem.FAILED
        })
    }

    companion object {
        /** Health Connect takes at most 1,000 records in one call. */
        private const val BATCH = 500
        @Volatile private var shared: FoodSharer? = null

        /** One per process, so two screens can never write the same entry at once. */
        fun of(context: Context): FoodSharer = shared ?: synchronized(this) {
            shared ?: context.applicationContext.let { app ->
                FoodSharer(HealthConnectTransfers(app), FoodShareStore(File(app.noBackupFilesDir, "food-sharing.json")), HealthConnectVersions(app)::reserve)
            }.also { shared = it }
        }
    }
}

/** An unreadable file starts again from off: the next time sharing is turned on, this app's old records are cleared first. */
class FoodShareStore(file: File) {
    private val file = AtomicFile(file)

    fun load(): FoodShareLedger = try {
        FoodShareLedger.decode(file.readFully().decodeToString())
    } catch (_: IOException) {
        FoodShareLedger()
    } catch (_: RuntimeException) {
        FoodShareLedger()
    } catch (_: org.json.JSONException) {
        FoodShareLedger()
    }

    fun save(ledger: FoodShareLedger) {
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

/** An unknown nutrient stays unset; Health Connect must never read it as zero. */
internal fun SharedFood.record(now: Instant, zone: ZoneId, version: Long): NutritionRecord {
    val serving = entry.serving
    fun grams(nutrient: Nutrient) = serving.known(nutrient)?.let(Mass::grams)
    fun milligrams(nutrient: Nutrient) = serving.known(nutrient)?.let(Mass::milligrams)
    val end = maxOf(minOf(start.plusSeconds(60), now), start.plusSeconds(1))
    return NutritionRecord(
        startTime = start, startZoneOffset = zone.rules.getOffset(start),
        endTime = end, endZoneOffset = zone.rules.getOffset(end),
        metadata = Metadata.manualEntry(recordId, version),
        name = serving.name,
        mealType = when (entry.meal) {
            Meal.BREAKFAST -> MealType.MEAL_TYPE_BREAKFAST
            Meal.LUNCH -> MealType.MEAL_TYPE_LUNCH
            Meal.SNACKS -> MealType.MEAL_TYPE_SNACK
            Meal.DINNER -> MealType.MEAL_TYPE_DINNER
        },
        energy = serving.known(Nutrient.KCAL)?.let(Energy::kilocalories),
        protein = grams(Nutrient.PROTEIN), totalCarbohydrate = grams(Nutrient.CARBS), totalFat = grams(Nutrient.FAT),
        dietaryFiber = grams(Nutrient.FIBRE), sugar = grams(Nutrient.SUGARS), saturatedFat = grams(Nutrient.SATURATED_FAT),
        sodium = milligrams(Nutrient.SODIUM), calcium = milligrams(Nutrient.CALCIUM), iron = milligrams(Nutrient.IRON),
    )
}
