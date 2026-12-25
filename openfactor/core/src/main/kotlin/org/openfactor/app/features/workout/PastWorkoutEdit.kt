package org.openfactor.app

import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant

/** A durable, isolated edit. The saved record and active workout remain untouched until Save. */
data class PastWorkoutEdit(val original: Workout, val edited: Workout = original)

fun AppData.beginPastWorkoutEdit(id: String): AppData {
    if (pastWorkoutEdit?.original?.id == id) return this
    val workout = history.find { it.id == id } ?: return this
    // A different unfinished edit must be resolved explicitly by the caller.
    if (pastWorkoutEdit != null) return this
    return copy(pastWorkoutEdit = PastWorkoutEdit(workout))
}

fun Workout.onDate(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Workout {
    val start = Instant.ofEpochMilli(startedAt).atZone(zone)
    val next = start.with(date).toInstant().toEpochMilli()
    return copy(startedAt = next, finishedAt = finishedAt?.plus(next - startedAt))
}

fun Workout.pastEditError(catalog: List<Exercise>, today: LocalDate = LocalDate.now(), original: Workout = this): String? {
    if (name.isBlank()) return "Enter a workout name."
    if (finishedAt == null || finishedAt < startedAt) return "The workout end must follow its start."
    if (localDate() > today) return "Choose today or an earlier date."
    if (completedSets() == 0) return "Keep at least one completed set, or delete the workout instead."
    if (exercises.map { it.id }.distinct().size != exercises.size) return "Exercise entries must have unique identities."
    val known = catalog.associateBy { it.id }
    for (entry in exercises) {
        try { entry.validateSetLinks() } catch (_: IllegalArgumentException) { return "A linked set is incomplete. Restore or remove its group." }
        val metrics = PastWorkoutEdit(original, this).metrics(entry, known[entry.exerciseId])
        if (entry.sets.any { it.completed && !it.canComplete(metrics) }) return "Check the highlighted values in completed sets."
    }
    return null
}

/** One number on the page: a set's id is its own only within its exercise. */
data class EditedValue(val entryId: String, val setId: String, val metric: SetMetric) : java.io.Serializable

/** The columns an exercise was saved with, so that correcting it never takes one away. */
fun PastWorkoutEdit.metrics(entry: SessionExercise, exercise: Exercise?): List<SetMetric> =
    (original.exercises.find { it.id == entry.id } ?: entry).metrics(exercise)

/** The first value that keeps the workout from being saved, from the top of the page. [unread] is what was typed and is no number. */
fun PastWorkoutEdit.firstWrongValue(catalog: Map<String, Exercise>, unread: Set<EditedValue> = emptySet()): EditedValue? =
    edited.exercises.firstNotNullOfOrNull { entry ->
        val metrics = metrics(entry, catalog[entry.exerciseId])
        entry.keypadRows().firstNotNullOfOrNull { set ->
            metrics.map { EditedValue(entry.id, set.id, it) }.firstOrNull { value ->
                value in unread || set.completed && value.metric.value(set)?.let(value.metric::valid) != true
            }
        }
    }

/**
 * A number typed over a saved one. A set that was [unfilled] when the page opened was done as soon as nothing of it is
 * missing. Any other is as done as somebody said it was. Back at what [saved] reads as, it is the saved value again, to
 * the last decimal: 220.462 lb is the 100 kg it was.
 */
fun LoggedSet.withCorrected(metric: SetMetric, text: String, metrics: List<SetMetric>, pounds: Boolean, distanceImperial: Boolean = false,
    saved: LoggedSet? = null, unfilled: Boolean = false): LoggedSet {
    val before = saved?.takeIf { text.isNotBlank() && metric.shown(it, pounds, distanceImperial) == text.trim().replace(',', '.') && metric.value(it)?.let(metric::valid) != false }
    val next = if (before == null) withTypedActual(metric, text, pounds, distanceImperial)
        else metric.update(this, metric.value(before)).let { if (metric.isReps) it.copy(partialReps = before.partialReps) else it }
    return if (unfilled && next.canComplete(metrics)) next.copy(completed = true) else next
}

/**
 * Another kind of set, chosen while correcting. A set taken to failure has no reps left, and one that was not after all
 * has the rating it had: the one in [ratings], from before it was called a failure, or else the one it was saved with.
 */
fun SessionExercise.withCorrectedKind(setId: String, kind: SetKind, warmup: Boolean, saved: SessionExercise?, ratings: Map<String, Int?> = emptyMap()): SessionExercise {
    val failed = sets.filter { it.kind == SetKind.FAILURE }.mapTo(HashSet()) { it.id }
    fun ratingOf(set: LoggedSet): Int? {
        if (set.id in ratings) return ratings[set.id]
        val before = saved?.sets?.find { it.id == set.id }
        return if (before?.kind == SetKind.FAILURE) before.rir ?: set.rir else before?.rir
    }
    return withSetKind(setId, kind, warmup).let { entry -> entry.copy(sets = entry.sets.map { set ->
        if (set.id !in failed || set.kind == SetKind.FAILURE || set.rir != 0) set else set.copy(rir = ratingOf(set))
    }) }
}

/** A forgotten set is added to a workout that is over, so it was done, as soon as its numbers are known. */
fun SessionExercise.withForgottenSet(metrics: List<SetMetric>, warmup: Boolean = false): SessionExercise {
    val before = sets.mapTo(HashSet()) { it.id }
    return withNewSet(warmup).let { entry -> entry.copy(sets = entry.sets.map { if (it.id !in before && it.canComplete(metrics)) it.copy(completed = true) else it }) }
}

/** What a set's field says. Partials without full reps are said too: what cannot be seen would be lost without a word. */
fun SetMetric.shown(set: LoggedSet, pounds: Boolean, distanceImperial: Boolean = false): String =
    entry(set, pounds, distanceImperial).ifEmpty { set.partialReps?.takeIf { isReps }?.let { "+$it" }.orEmpty() }

/**
 * How much was done in every set, from 0 to 1 of the most in its exercise: weight times reps, or reps, or time, or distance.
 * Missing for a set that was not done, or that nothing is known about.
 */
fun SessionExercise.efforts(): List<Float?> {
    val done = keypadRows()
    val measures = listOf<(LoggedSet) -> Double?>(
        { set -> set.weightKg?.takeIf { it > 0 }?.let { kg -> set.reps?.let { kg * it } } },
        { it.reps?.toDouble() }, { it.durationSeconds }, { it.distanceMeters },
    )
    val measure = measures.firstOrNull { measure -> done.any { it.completed && (measure(it) ?: 0.0) > 0 } } ?: return done.map { null }
    val all = done.map { set -> measure(set)?.takeIf { set.completed && it > 0 } }
    val most = all.filterNotNull().max()
    return all.map { it?.let { value -> (value / most).toFloat() } }
}

fun AppData.commitPastWorkoutEdit(catalog: List<Exercise>): AppData {
    val edit = requireNotNull(pastWorkoutEdit) { "This edit is no longer available." }
    val saved = history.find { it.id == edit.original.id }
    require(saved == edit.original) { "This workout changed while you were editing. Discard this edit and reopen the saved workout." }
    val draft = edit.edited
    require(draft.id == saved.id && draft.programId == saved.programId && draft.programDayId == saved.programDayId &&
        draft.programCycle == saved.programCycle && draft.gymId == saved.gymId &&
        draft.pausedAt == saved.pausedAt && draft.pausedDurationMs == saved.pausedDurationMs) { "Workout identity cannot change." }
    draft.pastEditError(catalog, original = edit.original)?.let { throw IllegalArgumentException(it) }
    val corrected = draft.copy(name = draft.name.trim()).normalizeSupersets()
    return copy(history = history.map { if (it.id == saved.id) corrected else it }, pastWorkoutEdit = null)
}

/** The new name everywhere at once. An edit of the same workout that is still open takes it along, unless it has a name of its own. */
fun AppData.withWorkoutName(id: String, name: String): AppData {
    val called = name.trim().take(WORKOUT_NAME_LIMIT).ifEmpty { return this }
    return withExactName(id, called)
}

private fun AppData.withExactName(id: String, called: String): AppData {
    val edit = pastWorkoutEdit?.takeIf { it.original.id == id }
    return copy(
        history = history.map { if (it.id == id) it.copy(name = called) else it },
        pastWorkoutEdit = edit?.let {
            PastWorkoutEdit(it.original.copy(name = called), if (it.edited.name == it.original.name) it.edited.copy(name = called) else it.edited)
        } ?: pastWorkoutEdit,
    )
}

const val WORKOUT_NAME_LIMIT = 100

fun WorkoutCommands.renameWorkout(id: String, name: String) = update { it.withWorkoutName(id, name) }

/** The name as it was, however long, if nobody has given it another one since. */
fun WorkoutCommands.undoRename(id: String, renamed: String, before: String) = update { data ->
    if (data.history.any { it.id == id && it.name == renamed }) data.withExactName(id, before) else data
}
