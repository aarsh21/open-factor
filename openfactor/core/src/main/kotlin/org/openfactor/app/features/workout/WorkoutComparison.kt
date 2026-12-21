package org.openfactor.app

/** What changed since the same workout was last done. Differences are facts, not a grade. */
data class WorkoutComparison(val previous: Workout, val setsDelta: Int, val volumeDeltaKg: Double, val secondsDelta: Long)

/** "The same workout" is the same template, or, for workouts without one, the same name. */
fun Workout.comparedWithLast(history: List<Workout>): WorkoutComparison? {
    val previous = history.filter {
        it.id != id && it.startedAt < startedAt && it.completedSets() > 0 &&
            if (routineId != null) it.routineId == routineId else it.routineId == null && it.name.equals(name, ignoreCase = true)
    }.maxByOrNull { it.startedAt } ?: return null
    fun Workout.seconds() = elapsedSeconds(finishedAt ?: startedAt)
    return WorkoutComparison(previous, completedSets() - previous.completedSets(), volumeKg() - previous.volumeKg(), seconds() - previous.seconds())
}
