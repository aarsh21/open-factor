package org.openfactor.app

/**
 * Typing into a set row changes only that metric's actual. Completion is never cleared here: a
 * logged set being corrected (Backspace through empty, a transient "0") stays logged, so nothing
 * re-arms rest, auto-advance or effort prompts, and the row shows an error until it is valid again.
 */
fun LoggedSet.withTypedActual(metric: SetMetric, text: String, pounds: Boolean, distanceImperial: Boolean = false): LoggedSet =
    metric.update(this, metric.parse(text, pounds, distanceImperial)).let { set ->
        if (metric.isReps) set.copy(partialReps = if (set.reps == null) null else text.partialReps()) else set
    }

/** A logged set whose actuals were erased or made invalid after logging; it must be fixed before Finish. */
fun LoggedSet.needsCorrection(metrics: List<SetMetric>): Boolean = completed && !canComplete(metrics)

/** The metrics of this set that are missing or out of range. */
fun LoggedSet.invalidMetrics(metrics: List<SetMetric>): List<SetMetric> =
    metrics.filter { metric -> metric.value(this)?.let(metric::valid) != true }

/** One logged set that cannot be saved as it stands, with a message naming the row and the value. */
data class SetCorrection(val entryId: String, val setId: String, val message: String)

/** The label the logger shows for a row: "Set 2", "Warm-up 1", "Set 3 Myo component 1", plus its side. */
fun SessionExercise.rowLabel(setId: String): String? {
    val groups = logicalSets()
    groups.forEachIndexed { index, group ->
        group.components.forEachIndexed { componentIndex, logs ->
            val log = logs.find { it.id == setId } ?: return@forEachIndexed
            val number = groups.take(index + 1).count { it.root.warmup == group.root.warmup }
            return listOfNotNull(
                if (group.root.warmup) "Warm-up $number" else "Set $number",
                componentIndex.takeIf { it > 0 }?.let { "Myo component $it" },
                log.side?.let { "(${it.label.lowercase()})" },
            ).joinToString(" ")
        }
    }
    return null
}

/** Every logged set of this exercise that needs correcting, in the order the logger draws rows. */
fun SessionExercise.setCorrections(metrics: List<SetMetric>, title: String): List<SetCorrection> =
    logicalSets().flatMap { it.logs }.filter { it.needsCorrection(metrics) }.map { set ->
        val missing = set.invalidMetrics(metrics).map { it.catalogName.lowercase() }
        val what = when {
            missing.isEmpty() -> "valid values"
            missing.size == 1 -> "a valid ${missing.single()}"
            else -> "valid " + missing.dropLast(1).joinToString(", ") + " and " + missing.last()
        }
        val label = rowLabel(set.id) ?: "A set"
        SetCorrection(id, set.id, "$title · $label is logged without $what. Enter it or mark the set incomplete.")
    }

/** Logged sets that would reach history with missing or invalid values; Finish is blocked until empty. */
fun Workout.setCorrections(metrics: (SessionExercise) -> List<SetMetric>, title: (SessionExercise) -> String = { "Exercise" }): List<SetCorrection> =
    exercises.flatMap { entry ->
        // Cheap pre-check: the label and message work only runs for an exercise that has a problem.
        if (entry.sets.none { it.completed && !it.canComplete(metrics(entry)) }) emptyList()
        else entry.setCorrections(metrics(entry), title(entry))
    }

/** The Finish gate's one-line explanation: the first problem, and how many more there are. */
fun List<SetCorrection>.finishBlockedMessage(): String? = firstOrNull()?.let { first ->
    val more = size - 1
    first.message + if (more > 0) " $more more logged ${if (more == 1) "set needs" else "sets need"} the same." else ""
}
