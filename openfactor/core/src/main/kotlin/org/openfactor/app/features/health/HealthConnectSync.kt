package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A dated snapshot of provider reads. An absent day is unknown, never an invented zero. */
data class HealthConnectSyncState(
    val lastSyncedAtMillis: Long? = null,
    val firstDate: LocalDate? = null,
    val lastDate: LocalDate? = null,
    val dailySteps: List<HealthConnectStepDay> = emptyList(),
    val weightReadings: Int = 0,
    val weightAccess: Boolean = false,
    val bodyFatAccess: Boolean = false,
    val stepsAccess: Boolean = false,
    /** Imported readings the user deleted locally; kept across syncs so they are not re-imported. */
    val deletedWeights: List<HealthConnectDeletedWeight> = emptyList(),
) {
    fun validate() {
        deletedWeights.forEach { it.validate() }
        require(deletedWeights.distinct().size == deletedWeights.size) { "Duplicate deleted Health Connect reading" }
        if (lastSyncedAtMillis == null) {
            require(firstDate == null && lastDate == null && dailySteps.isEmpty() && weightReadings == 0)
            require(!weightAccess && !bodyFatAccess && !stepsAccess)
            return
        }
        require(lastSyncedAtMillis >= 0 && firstDate != null && lastDate != null)
        require(!lastDate.isBefore(firstDate) && ChronoUnit.DAYS.between(firstDate, lastDate) < 30)
        require(weightAccess || stepsAccess)
        require(!bodyFatAccess || weightAccess)
        require(weightReadings in 0..30 && (weightAccess || weightReadings == 0))
        require(dailySteps.size <= 30 && dailySteps.map { it.date }.distinct().size == dailySteps.size)
        require(stepsAccess || dailySteps.isEmpty())
        require(dailySteps.all { it.date in firstDate..lastDate && it.count >= 0 })
    }
}

/** Prefix of a local ID derived from a provider reading; equal IDs are the same provider reading. */
const val HEALTH_CONNECT_RECORD_ID_PREFIX = "healthconnect:"

fun healthConnectRecordId(providerReading: String): String {
    require(providerReading.isNotBlank()) { "Missing Health Connect reading identity" }
    return HEALTH_CONNECT_RECORD_ID_PREFIX + providerReading
}

fun isHealthConnectRecordId(id: String): Boolean = id.startsWith(HEALTH_CONNECT_RECORD_ID_PREFIX)

/**
 * A local deletion of an imported reading. A provider-derived [id] suppresses exactly that provider
 * reading. Readings imported before provider IDs were kept have random local IDs, so their tombstone
 * suppresses the same source's reading on the same calendar date instead.
 */
data class HealthConnectDeletedWeight(val id: String, val date: LocalDate, val origin: String? = null) {
    fun validate() {
        require(id.isNotBlank()) { "Missing deleted reading ID" }
        require(origin == null || origin.isNotBlank()) { "Missing Health Connect origin" }
        require(origin != null || isHealthConnectRecordId(id)) { "A legacy deleted reading needs its origin" }
    }

    fun suppresses(record: ScaleWeightRecord): Boolean = record.id == id ||
        (!isHealthConnectRecordId(id) && record.date == date && record.healthConnectOrigin == origin)
}

data class HealthConnectSyncData(
    val weights: List<ScaleWeightRecord>,
    val state: HealthConnectSyncState,
)

/** Persist body readings and their step snapshot in one durable app-store update. */
fun AppData.withHealthConnectSync(sync: HealthConnectSyncData): AppData {
    sync.state.validate()
    require(sync.weights.size == sync.state.weightReadings)
    require(sync.weights.all { it.date in sync.state.firstDate!!..sync.state.lastDate!! })
    // Provider snapshots never carry local deletions: keep them, but only while a sync window can
    // still read their date. The margin covers a device time-zone move across the date line.
    val retainFrom = sync.state.firstDate!!.minusDays(2)
    val deleted = healthConnect.deletedWeights.filterNot { it.date.isBefore(retainFrom) }
    return withHealthConnectWeights(sync.weights).copy(healthConnect = sync.state.copy(deletedWeights = deleted))
}

object HealthConnectSyncCodec {
    fun encode(state: HealthConnectSyncState): JSONObject {
        state.validate()
        return JSONObject()
            .put("lastSyncedAtMillis", state.lastSyncedAtMillis ?: JSONObject.NULL)
            .put("firstDate", state.firstDate?.toString() ?: JSONObject.NULL)
            .put("lastDate", state.lastDate?.toString() ?: JSONObject.NULL)
            .put("weightReadings", state.weightReadings)
            .put("weightAccess", state.weightAccess)
            .put("bodyFatAccess", state.bodyFatAccess)
            .put("stepsAccess", state.stepsAccess)
            .put("dailySteps", JSONArray().also { array ->
                state.dailySteps.forEach { day ->
                    array.put(JSONObject().put("date", day.date.toString()).put("count", day.count))
                }
            })
            .put("deletedWeights", JSONArray().also { array ->
                state.deletedWeights.forEach { deleted ->
                    array.put(JSONObject().put("id", deleted.id).put("date", deleted.date.toString())
                        .put("origin", deleted.origin ?: JSONObject.NULL))
                }
            })
    }

    fun decode(json: JSONObject?): HealthConnectSyncState {
        if (json == null) return HealthConnectSyncState()
        val days = json.optJSONArray("dailySteps") ?: JSONArray()
        require(days.length() <= 30)
        // Absent in backups written before deletions were remembered.
        val deleted = if (json.isNull("deletedWeights")) JSONArray() else json.getJSONArray("deletedWeights")
        return HealthConnectSyncState(
            lastSyncedAtMillis = if (json.isNull("lastSyncedAtMillis")) null else json.getLong("lastSyncedAtMillis"),
            firstDate = if (json.isNull("firstDate")) null else LocalDate.parse(json.getString("firstDate")),
            lastDate = if (json.isNull("lastDate")) null else LocalDate.parse(json.getString("lastDate")),
            dailySteps = List(days.length()) { index ->
                val day = days.getJSONObject(index)
                HealthConnectStepDay(LocalDate.parse(day.getString("date")), day.getLong("count"))
            },
            weightReadings = json.optInt("weightReadings", 0),
            weightAccess = json.optBoolean("weightAccess", false),
            bodyFatAccess = json.optBoolean("bodyFatAccess", false),
            stepsAccess = json.optBoolean("stepsAccess", false),
            deletedWeights = List(deleted.length()) { index ->
                val value = deleted.getJSONObject(index)
                HealthConnectDeletedWeight(
                    value.getString("id"), LocalDate.parse(value.getString("date")),
                    if (value.isNull("origin")) null else value.getString("origin"),
                )
            },
        ).also { it.validate() }
    }
}
