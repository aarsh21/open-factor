package org.openfactor.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException

enum class HealthConnectAction(val label: String, val permissions: Set<String>) {
    IMPORT_SCALE("Import weight and scale body fat", setOf(
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(BodyFatRecord::class),
    )),
    READ_STEPS("Read daily steps", setOf(HealthPermission.getReadPermission(StepsRecord::class))),
    EXPORT_SCALE("Export weight and scale body fat", setOf(
        HealthPermission.getWritePermission(WeightRecord::class),
        HealthPermission.getWritePermission(BodyFatRecord::class),
    )),
    SHARE_FOOD("Share food", setOf(HealthPermission.getWritePermission(NutritionRecord::class))),
    SHARE_WORKOUTS("Share workouts", setOf(HealthPermission.getWritePermission(ExerciseSessionRecord::class))),
}

val healthConnectReadPermissions: Set<String> = setOf(
    HealthPermission.getReadPermission(WeightRecord::class),
    HealthPermission.getReadPermission(BodyFatRecord::class),
    HealthPermission.getReadPermission(StepsRecord::class),
)

fun canSyncHealthConnect(permissions: Set<String>): Boolean =
    HealthPermission.getReadPermission(WeightRecord::class) in permissions ||
        HealthPermission.getReadPermission(StepsRecord::class) in permissions

fun healthConnectAvailability(context: Context): HealthConnectAvailability =
    when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
        else -> HealthConnectAvailability.UNAVAILABLE
    }

/** Provider reads only; callers own the native permission prompt and the durable local merge. */
class HealthConnectTransfers(
    private val availability: () -> HealthConnectAvailability,
    private val client: () -> HealthConnectClient,
) {
    constructor(context: Context) : this(
        { healthConnectAvailability(context) }, { HealthConnectClient.getOrCreate(context) },
    )

    suspend fun <T> withAccess(
        action: HealthConnectAction,
        operation: suspend (HealthConnectClient) -> T,
    ): HealthConnectResult<T> {
        return withProvider { connection ->
            val missing = action.permissions - connection.permissionController.getGrantedPermissions()
            if (missing.isNotEmpty()) HealthConnectResult.PermissionRequired(missing)
            else HealthConnectResult.Success(operation(connection))
        }
    }

    private suspend fun <T> withProvider(
        operation: suspend (HealthConnectClient) -> HealthConnectResult<T>,
    ): HealthConnectResult<T> = try {
        val state = availability()
        if (state != HealthConnectAvailability.AVAILABLE) {
            HealthConnectResult.ProviderUnavailable(state)
        } else {
            operation(client())
        }
        } catch (error: CancellationException) {
        throw error
        } catch (_: SecurityException) {
        // Covers revocation between the permission check and the provider operation.
        HealthConnectResult.PermissionRevoked
        } catch (_: Exception) {
        HealthConnectResult.Failed
        }

    suspend fun grantedReadPermissions(): HealthConnectResult<Set<String>> = withProvider { connection ->
        HealthConnectResult.Success(connection.permissionController.getGrantedPermissions().intersect(healthConnectReadPermissions))
    }

    /** A single sync checks live grants, reads each allowed category, then returns one atomic snapshot. */
    suspend fun sync(
        first: LocalDate,
        last: LocalDate,
        zone: ZoneId,
        ownPackage: String,
        syncedAtMillis: Long = System.currentTimeMillis(),
    ): HealthConnectResult<HealthConnectSyncData> {
        require(!last.isBefore(first) && ChronoUnit.DAYS.between(first, last) < 30)
        return withProvider { connection ->
            val granted = connection.permissionController.getGrantedPermissions()
            if (!canSyncHealthConnect(granted)) {
                HealthConnectResult.PermissionRequired(healthConnectReadPermissions - granted)
            } else {
                val readWeight = HealthPermission.getReadPermission(WeightRecord::class) in granted
                val readBodyFat = readWeight && HealthPermission.getReadPermission(BodyFatRecord::class) in granted
                val readSteps = HealthPermission.getReadPermission(StepsRecord::class) in granted
                val weights = if (readWeight) readScale(connection, first, last, zone, ownPackage, readBodyFat) else emptyList()
                val steps = if (readSteps) readStepDays(connection, first, last, zone) else emptyList()
                val state = HealthConnectSyncState(
                    lastSyncedAtMillis = syncedAtMillis,
                    firstDate = first, lastDate = last,
                    dailySteps = steps,
                    weightReadings = weights.size,
                    weightAccess = readWeight, bodyFatAccess = readBodyFat, stepsAccess = readSteps,
                ).also { it.validate() }
                HealthConnectResult.Success(HealthConnectSyncData(weights, state))
            }
        }
    }

    suspend fun importScale(first: LocalDate, last: LocalDate, zone: ZoneId, ownPackage: String) =
        withAccess(HealthConnectAction.IMPORT_SCALE) { connection ->
            readScale(connection, first, last, zone, ownPackage, true)
        }

    private suspend fun readScale(
        connection: HealthConnectClient,
        first: LocalDate,
        last: LocalDate,
        zone: ZoneId,
        ownPackage: String,
        includeBodyFat: Boolean,
    ): List<ScaleWeightRecord> {
        // Readings are dated by their own zone offset, which can differ from the device zone by up
        // to 26 hours: read a wider instant range, then keep only readings dated inside the window.
        val range = TimeRangeFilter.between(
            first.minusDays(2).atStartOfDay(zone).toInstant(), last.plusDays(3).atStartOfDay(zone).toInstant(),
        )
        val weights = mutableListOf<WeightRecord>()
        readProviderPages { token ->
            val page = connection.readRecords(ReadRecordsRequest(WeightRecord::class,
                timeRangeFilter = range, pageToken = token))
            weights += page.records
            page.pageToken
        }
        val fat = mutableListOf<BodyFatRecord>()
        if (includeBodyFat) {
            readProviderPages { token ->
                val page = connection.readRecords(ReadRecordsRequest(BodyFatRecord::class,
                    timeRangeFilter = range, pageToken = token))
                fat += page.records
                page.pageToken
            }
        }
        // Nothing is merged into local data until both paged reads finish successfully.
        return healthConnectScaleWeights(weights, fat, zone, ownPackage, first..last)
    }

    suspend fun readSteps(first: LocalDate, last: LocalDate) =
        withAccess(HealthConnectAction.READ_STEPS) { connection -> readStepDays(connection, first, last, ZoneId.systemDefault()) }

    private suspend fun readStepDays(
        connection: HealthConnectClient, first: LocalDate, last: LocalDate, zone: ZoneId,
    ): List<HealthConnectStepDay> {
        val range = TimeRangeFilter.between(first.atStartOfDay(), last.plusDays(1).atStartOfDay())
        val days = connection.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(
            metrics = setOf(StepsRecord.COUNT_TOTAL),
            timeRangeFilter = range,
            timeRangeSlicer = Period.ofDays(1),
        )).mapNotNull { day ->
            day.result[StepsRecord.COUNT_TOTAL]?.let { HealthConnectStepDay(day.startTime.toLocalDate(), it) }
        }
        if (days.isEmpty()) return days
        val overlaps = StepOverlapCheck(zone, first..last)
        readProviderPages { token ->
            val page = connection.readRecords(ReadRecordsRequest(StepsRecord::class,
                timeRangeFilter = range, pageToken = token))
            page.records.forEach(overlaps::add)
            page.pageToken
        }
        return days.map(overlaps::adjust)
    }

    suspend fun export(action: HealthConnectAction, records: () -> List<Record>) =
        withAccess(action) { connection ->
            require(action == HealthConnectAction.EXPORT_SCALE)
            val batch = records()
            // Validate the entire batch before the single atomic provider insert. No range deletes.
            require(batch.size <= 1000) { "Export at most 1000 records at once" }
            if (batch.isNotEmpty()) connection.insertRecords(batch)
            batch.size
        }
}

/** Versions survive restart and backward clock changes in this installation, outside user backups. */
class HealthConnectVersions(context: Context) {
    private val preferences = context.getSharedPreferences("health_connect", Context.MODE_PRIVATE)

    fun reserve(): Long = synchronized(lock) {
        val version = nextHealthConnectVersion(preferences.getLong("version", 0), System.currentTimeMillis())
        check(preferences.edit().putLong("version", version).commit()) { "Could not reserve export version" }
        version
    }

    private companion object { val lock = Any() }
}

fun nextHealthConnectVersion(previous: Long, clockMillis: Long): Long {
    require(previous >= 0 && previous < Long.MAX_VALUE) { "Export version exhausted" }
    return maxOf(previous + 1, clockMillis.coerceAtLeast(0))
}

/** A null token starts a read and terminates a response. A repeated token cannot complete a snapshot. */
internal suspend fun readProviderPages(read: suspend (String?) -> String?) {
    val seen = mutableSetOf<String>()
    var token = read(null)
    while (token != null) {
        check(seen.add(token)) { "Health Connect returned a repeated page" }
        token = read(token)
    }
}
