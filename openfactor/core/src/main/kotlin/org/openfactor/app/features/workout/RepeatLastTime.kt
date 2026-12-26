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
        else {
            val hint = entry.repeatHints?.let { hints -> hints.find { it.id == setId } } ?: previous
            entry.copy(sets = entry.sets.map { if (it.id == setId) it.withLastTime(hint, metrics) else it })
        }
    })
    val logged = filled.toggleSetCompletion(exerciseId, setId, preferences, now, metrics)
    return if (logged === filled) this else logged
}

/** Keep the rows and their links, but keep actuals out of the new log until the person accepts them. */
internal fun Workout.forRepeat(now: Long, known: Set<String>, defaults: Map<String, ExerciseDefaults>): Workout {
    val groups = mutableMapOf<String, String>()
    return Workout(name = name, startedAt = now, exercises = exercises.map { old ->
        val ids = old.sets.associate { it.id to newId() }
        val hints = mutableListOf<LoggedSet>()
        val rows = old.sets.map { set ->
            val row = LoggedSet(
                id = ids.getValue(set.id), kind = set.kind, warmup = set.warmup, side = set.side,
                pairId = set.pairId?.let(ids::getValue), segmentOf = set.segmentOf?.let(ids::getValue),
            )
            if (set.completed) hints += row.copy(
                weightKg = set.weightKg, reps = set.reps, partialReps = set.partialReps,
                assistanceKg = set.assistanceKg, durationSeconds = set.durationSeconds, distanceMeters = set.distanceMeters,
            )
            row
        }
        val missing = old.exerciseId !in known
        newSessionExercise(old.exerciseId, defaults[old.exerciseId], rows.ifEmpty { listOf(LoggedSet()) }).copy(
            repeatHints = hints,
            supersetId = old.supersetId?.let { groups.getOrPut(it) { newId() } },
            exerciseName = old.exerciseName.takeIf { missing },
            fallbackMetrics = if (missing) old.metrics(null) else emptyList(),
        )
    })
}
