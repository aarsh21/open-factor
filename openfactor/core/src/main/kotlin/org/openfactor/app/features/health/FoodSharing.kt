package org.openfactor.app

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.json.JSONObject

/**
 * What this phone has written to Health Connect: one mark per food entry. It belongs to the phone's own Health Connect
 * store, so it is never part of a backup, and a restored log is compared with it like any other change.
 */
data class FoodShareLedger(
    val enabled: Boolean = false,
    /** Food dated earlier than this is shared only if it already was. Null shares the whole log. */
    val since: LocalDate? = null,
    /** Entry ID to the mark of what was written; [PENDING] was sent but never confirmed. */
    val shared: Map<String, String> = emptyMap(),
    /** False until this installation has cleared what an earlier one left behind. */
    val cleared: Boolean = false,
) {
    /** Turning sharing on never reaches back by itself; [shareEarlier] does that when asked. */
    fun turnedOn(today: LocalDate) = copy(enabled = true, since = today)
    fun turnedOff() = copy(enabled = false)
    fun shareEarlier() = copy(since = null)

    fun encode(): String = JSONObject().put("enabled", enabled).put("since", since?.toString()).put("cleared", cleared)
        .put("shared", JSONObject(shared)).toString()

    companion object {
        const val PENDING = ""

        fun decode(text: String): FoodShareLedger = JSONObject(text).let { json ->
            val marks = json.getJSONObject("shared")
            FoodShareLedger(json.getBoolean("enabled"), if (json.isNull("since")) null else LocalDate.parse(json.getString("since")),
                marks.keys().asSequence().associateWith(marks::getString), json.getBoolean("cleared"))
        }
    }
}

/** The records to write and to take back so Health Connect says what the log says. */
data class FoodSharePlan(val write: List<SharedFood>, val remove: List<String>) {
    val isEmpty: Boolean get() = write.isEmpty() && remove.isEmpty()
}

data class SharedFood(val entry: FoodEntry, val start: Instant, val mark: String) {
    val recordId: String get() = foodRecordId(entry.id)
}

/** One entry is one record for good: writing it again replaces it, so nothing is ever counted twice. */
fun foodRecordId(entryId: String): String = "open-factor:food:$entryId"

fun NutritionLog.planSharing(ledger: FoodShareLedger, now: Instant, zone: ZoneId): FoodSharePlan {
    if (!ledger.enabled) return FoodSharePlan(emptyList(), emptyList())
    val today = now.atZone(zone).toLocalDate()
    val wanted = entries.filter { entry ->
        // Food planned for a later day has not been eaten yet.
        !entry.date.isAfter(today) && (entry.id in ledger.shared || ledger.since == null || !entry.date.isBefore(ledger.since))
    }
    val kept = wanted.mapTo(HashSet(wanted.size)) { it.id }
    return FoodSharePlan(
        wanted.mapNotNull { entry ->
            val mark = entry.shareMark()
            if (ledger.shared[entry.id] == mark) null else SharedFood(entry, entry.eatenAt(now, zone), mark)
        },
        ledger.shared.keys.filterNot { it in kept },
    )
}

/** Entries from before sharing was turned on, offered as one explicit action. */
fun NutritionLog.earlierThanShared(ledger: FoodShareLedger): Int =
    if (ledger.since == null) 0 else entries.count { it.date.isBefore(ledger.since) && it.id !in ledger.shared }

/** When it was logged, if that was the same day; a day filled in later gets the meal's usual hour. */
internal fun FoodEntry.eatenAt(now: Instant, zone: ZoneId): Instant {
    val logged = Instant.ofEpochMilli(loggedAt)
    val day = if (logged.atZone(zone).toLocalDate() == date) logged else date.atTime(meal.usualHour).atZone(zone).toInstant()
    // A record needs a minute that is over and lies inside its own day.
    val latest = minOf(now, date.plusDays(1).atStartOfDay(zone).toInstant()).minusSeconds(60)
    return maxOf(minOf(day, latest), date.atStartOfDay(zone).toInstant())
}

private val Meal.usualHour: LocalTime get() = when (this) {
    Meal.BREAKFAST -> LocalTime.of(9, 0)
    Meal.LUNCH -> LocalTime.of(13, 0)
    Meal.SNACKS -> LocalTime.of(17, 0)
    Meal.DINNER -> LocalTime.of(20, 0)
}

/** Null when nobody said: a quick add of 300 kcal knows nothing about its protein. */
fun FoodServing.known(nutrient: Nutrient): Double? =
    nutrients[nutrient]?.takeUnless { isQuickAdd && nutrient != Nutrient.KCAL && it == 0.0 }

/** Changes whenever anything Health Connect was told changes, and for no other reason. */
internal fun FoodEntry.shareMark(): String {
    val said = listOf(date, meal, loggedAt, serving.name) + Nutrient.entries.map(serving::known)
    return MessageDigest.getInstance("SHA-256").digest(said.joinToString("\u0000").encodeToByteArray())
        .take(9).joinToString("") { "%02x".format(it) }
}
