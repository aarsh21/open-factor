package org.openfactor.app

import androidx.compose.runtime.Composable
import java.text.NumberFormat
import java.time.LocalDate

/** One thing that can be connected: what it is now, and what touching it does. */
internal class HealthHalf(val on: Boolean, val detail: String, val touch: (() -> Unit)?)

/** What Health Connect brought, said the way the page says it: one number, its unit and a line under it. */
internal data class HealthHeadline(val number: String, val unit: String)

/** Everything the Health Connect question shows. The step draws it and the tests can say it without a provider. */
internal class SetupHealth(
    /** False on a phone that cannot have Health Connect; the question is then not asked at all. */
    val offered: Boolean,
    /** Asking Android, or reading and saving. */
    val busy: Boolean,
    val reading: HealthHalf,
    /** Null until the first readings are saved. */
    val headline: HealthHeadline?,
    /** Each of the last seven days against the best of them. Null is a day nobody counted. */
    val week: List<Float?>,
    /** Null while Health Connect still has to be installed. */
    val workouts: HealthHalf?,
    val food: HealthHalf?,
)

internal fun List<StepHistoryDay>.againstTheBest(): List<Float?> {
    val best = mapNotNull { it.count }.maxOrNull()?.takeIf { it > 0 } ?: return emptyList()
    return map { day -> day.count?.let { it.toFloat() / best } }
}

@Composable
internal fun rememberSetupHealth(data: AppData, pounds: Boolean, save: (HealthConnectSyncData) -> Unit): SetupHealth {
    val reading = rememberHealthReading(save)
    val sharers = healthSharers()
    val workouts = rememberShareChoice(sharers.workouts, data.history)
    val food = rememberShareChoice(sharers.food, data.nutrition)
    val today = rememberToday()
    val state = data.healthConnect
    val there = reading.availability == HealthConnectAvailability.AVAILABLE
    // Allowed is not connected: that takes readings that are saved.
    val on = there && reading.canRead && state.lastSyncedAtMillis != null
    val brought = if (on) data.broughtBy(pounds, today) else null
    val partial = on && !(state.weightAccess && state.stepsAccess)
    return SetupHealth(
        offered = reading.availability != HealthConnectAvailability.UNAVAILABLE,
        busy = reading.busy || reading.waiting,
        reading = HealthHalf(on, readingDetail(reading, there, brought?.second), when {
            !on || reading.problem == ReadingProblem.FAILED || reading.problem == ReadingProblem.NOT_SAVED -> reading::connect
            partial -> reading::ask
            else -> null
        }),
        headline = brought?.first,
        week = if (on) state.stepHistory(today, 7).days.againstTheBest() else emptyList(),
        workouts = if (there) workouts.half("Share each one", today) else null,
        food = if (there) food.half("Share each entry", today) else null,
    )
}

private fun readingDetail(reading: HealthReading, there: Boolean, brought: String?): String = when {
    reading.waiting -> "Waiting for Android"
    reading.busy -> "Reading"
    reading.problem != null -> when (reading.problem!!) {
        ReadingProblem.NOT_ALLOWED -> "Not allowed. Try again."
        ReadingProblem.ACCESS_CHANGED -> "Access changed. Allow it again."
        ReadingProblem.FAILED, ReadingProblem.UNAVAILABLE -> "Couldn’t read it. Try again."
        ReadingProblem.NOT_SAVED -> "Couldn’t save it. Free up storage and try again."
        ReadingProblem.NO_ACCESS_SCREEN, ReadingProblem.NO_SETTINGS -> "Android couldn’t open its access page."
        ReadingProblem.NO_STORE -> "Get Health Connect from Google Play, then come back."
    }
    brought != null -> brought
    there -> "Connect your other health apps"
    else -> "Get Health Connect from Google Play first"
}

private fun ShareChoice.half(off: String, today: LocalDate) = HealthHalf(on, when {
    unsaved -> "Couldn’t save this. Try again."
    on && status.problem != null -> "On. It will try again later."
    on -> if (status.ledger.since == today) "Shared from today" else "Shared"
    refused || status.ledger.enabled -> "Not allowed. Try again."
    else -> off
}, if (on) { { choose(false) } } else allow)

/** The newest weight leads, or the newest day of steps. A number that is not there is never made up. */
internal fun AppData.broughtBy(pounds: Boolean, today: LocalDate): Pair<HealthHeadline, String> {
    val state = healthConnect
    val whole = NumberFormat.getIntegerInstance()
    val weight = scaleWeights.takeIf { state.weightAccess }.orEmpty().filter { it.healthConnectOrigin != null && !it.date.isAfter(today) }.maxByOrNull { it.date }
    val steps = state.dailySteps.filter { !it.date.isAfter(today) }.maxByOrNull { it.date }
    val off = when { !state.weightAccess -> ". Weight is off."; !state.stepsAccess -> ". Steps are off."; else -> "" }
    fun LocalDate.said() = dayTitle(today).inSentence()
    return when {
        weight != null && steps != null -> HealthHeadline(weight.weightKg.bodyWeightNumber(pounds, 1), if (pounds) "lb" else "kg") to
            counted(steps.count, "step", whole) + " " + steps.date.said() + off
        weight != null -> HealthHeadline(weight.weightKg.bodyWeightNumber(pounds, 1), if (pounds) "lb" else "kg") to "Weighed " + weight.date.said() + off
        steps != null -> HealthHeadline(whole.format(steps.count), if (steps.count == 1L) "step" else "steps") to steps.date.dayTitle(today) + off
        else -> HealthHeadline("Connected", "") to "Nothing from the last 30 days" + off
    }
}

private fun counted(count: Long, one: String, whole: NumberFormat) = whole.format(count) + " " + if (count == 1L) one else one + "s"
