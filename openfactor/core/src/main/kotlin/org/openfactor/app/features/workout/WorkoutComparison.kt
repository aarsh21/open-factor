package org.openfactor.app

/** What changed since the same workout was last done. Differences are facts, not a grade. */
data class WorkoutComparison(val previous: Workout, val setsDelta: Int, val volumeDeltaKg: Double, val secondsDelta: Long)

/** "The same workout" is the same template, or, without one, the same name and mostly the same exercises.
 * Names alone are not enough: every workout started from scratch is called "Workout". */
fun Workout.comparedWithLast(history: List<Workout>): WorkoutComparison? {
    val previous = history.filter {
        it.id != id && it.startedAt < startedAt &&
            (if (templateId != null) it.templateId == templateId else it.templateId == null && it.name.equals(name, ignoreCase = true) && mostlySameExercises(it)) &&
            it.completedSets() > 0
    }.maxByOrNull { it.startedAt } ?: return null
    fun Workout.seconds() = elapsedSeconds(finishedAt ?: startedAt)
    return WorkoutComparison(previous, completedSets() - previous.completedSets(), volumeKg() - previous.volumeKg(), seconds() - previous.seconds())
}

private fun Workout.mostlySameExercises(other: Workout): Boolean {
    val mine = exercises.map { it.exerciseId }.toSet()
    val theirs = other.exercises.map { it.exerciseId }.toSet()
    return (mine intersect theirs).size * 2 >= maxOf(mine.size, theirs.size)
}
