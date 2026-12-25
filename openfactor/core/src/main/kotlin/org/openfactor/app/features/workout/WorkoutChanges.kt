package org.openfactor.app

/** True when an edit changed only typed metric values of one set, never its completion or kind. */
fun AppData.onlyTypedSetValuesChanged(next: AppData, exerciseId: String, setId: String): Boolean {
    val before = active?.exercises?.find { it.id == exerciseId }?.sets?.find { it.id == setId } ?: return false
    val after = next.active?.takeIf { it.id == active?.id }?.exercises?.find { it.id == exerciseId }?.sets?.find { it.id == setId } ?: return false
    return after.copy(weightKg = before.weightKg, reps = before.reps, partialReps = before.partialReps, assistanceKg = before.assistanceKg,
        durationSeconds = before.durationSeconds, distanceMeters = before.distanceMeters) == before
}

// Compiled once: titles are derived in list rows and set rows during composition.
private val titleWordStart = Regex("(^|[\\s(\\-/])([\\p{L}])")

val Exercise.title: String
    get() {
        // The app's own names are plain letters, and a list asks for them again in every frame it scrolls.
        if (name.any { it.code >= 128 }) return name.replace(titleWordStart) { it.groupValues[1] + it.groupValues[2].uppercase() }
        var title: CharArray? = null
        for (i in name.indices) if (name[i] in 'a'..'z' && (i == 0 || name[i - 1] in " (-/\t\n\r\u000B\u000C"))
            (title ?: name.toCharArray().also { title = it })[i] = name[i] - 32
        return title?.concatToString() ?: name
    }

/** The one default for unknown/removed exercises, shared by effort eligibility and the session UI. */
fun loggingMetricsOf(exercise: Exercise?): List<SetMetric> = exercise?.loggingMetrics() ?: listOf(SetMetric.WEIGHT, SetMetric.REPS)

/**
 * Undo offers end with the first real edit. Navigation (selection and the effort prompts it records),
 * the rest timer, pausing and a device clock correction are not edits, so they never withdraw an offer.
 */
fun Workout.sameWorkAs(other: Workout): Boolean = withClockOf(other).copy(
    selectedExerciseId = other.selectedExerciseId, effortPrompts = other.effortPrompts,
) == other

internal fun Workout.withClockOf(other: Workout): Workout = copy(
    restUntil = other.restUntil, startedAt = other.startedAt, pausedAt = other.pausedAt, pausedDurationMs = other.pausedDurationMs,
)

sealed interface FinishStep {
    data object Unavailable : FinishStep
    data class Correct(val message: String, val entryId: String) : FinishStep
    data object Review : FinishStep
    data object Confirm : FinishStep
}

enum class SetCommit { REJECTED, LOGGED, UNCHECKED }

/** Repeated taps, including a callback from an outgoing row, must never toggle a newer completion. */
fun WorkoutCommands.commitSet(
    workoutId: String, exerciseId: String, setId: String, wasCompleted: Boolean, lastTime: LoggedSet?,
): SetCommit = withSnapshot { before ->
    fun AppData.row() = active?.takeIf { it.id == workoutId }?.exercises?.find { it.id == exerciseId }
        ?.sets?.find { it.id == setId }
    if (before.row()?.completed != wasCompleted) return@withSnapshot SetCommit.REJECTED
    toggleSetCompletion(exerciseId, setId, lastTime)
    when (data.value.row()?.completed) {
        null, wasCompleted -> SetCommit.REJECTED
        true -> SetCommit.LOGGED
        false -> SetCommit.UNCHECKED
    }
}
