package org.openfactor.app

/**
 * Logging a row accepts what it shows. Empty fields show last time's value as a hint; the lifter's
 * own ✓ takes those values as today's log. A value already entered always wins, and nothing but the
 * actuals is taken: effort, targets and set type stay today's.
 */
fun LoggedSet.withLastTime(previous: LoggedSet?, metrics: List<SetMetric>): LoggedSet =
    if (completed || previous == null) this
    else metrics.fold(this) { set, metric ->
        val last = metric.value(previous)
        if (metric.value(set) != null || last == null || !metric.valid(last)) set
        else metric.update(set, last).let { if (metric.isReps) it.copy(partialReps = previous.partialReps) else it }
    }

/** Fills the row from [previous] and logs it in one change; unchanged when values are still missing. */
fun Workout.withSetRepeated(
    exerciseId: String,
    setId: String,
    previous: LoggedSet?,
    preferences: Preferences,
    now: Long,
    metrics: List<SetMetric>,
): Workout {
    val filled = copy(exercises = exercises.map { entry ->
        if (entry.id != exerciseId) entry
        else entry.copy(sets = entry.sets.map { if (it.id == setId) it.withLastTime(previous, metrics) else it })
    })
    val logged = filled.toggleSetCompletion(exerciseId, setId, preferences, now, metrics)
    return if (logged === filled) this else logged
}
