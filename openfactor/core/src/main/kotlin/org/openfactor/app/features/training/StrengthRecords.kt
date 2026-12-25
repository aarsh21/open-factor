package org.openfactor.app

import java.time.LocalDate

/*
 * Strength records are derived on demand from saved history; nothing here is persisted, so backups,
 * restore and the saved schema are unaffected. These are Open Factor policies, not recovered source
 * behaviour: see docs/open-factor/STRENGTH-RECORDS.md.
 */

/** Epley estimates drift badly past this many reps, so higher-rep sets never produce an estimate. */
const val ESTIMATE_MAX_REPS = 12

/**
 * Epley estimated one-rep max in kilograms. A single is its own estimate. Null for missing,
 * non-positive or out-of-range input rather than a misleading number.
 */
fun estimatedOneRepMaxKg(weightKg: Double?, reps: Int?): Double? {
    if (weightKg == null || reps == null || !weightKg.isFinite() || weightKg <= 0.0) return null
    if (reps < 1 || reps > ESTIMATE_MAX_REPS) return null
    return if (reps == 1) weightKg else weightKg * (1.0 + reps / 30.0)
}

/** A completed, loaded working set: the only kind that can set or break a strength record. */
fun LoggedSet.countsForStrength(): Boolean =
    completed && !warmup && segmentOf == null &&
        (weightKg ?: 0.0).let { it.isFinite() && it > 0.0 } && (reps ?: 0) > 0

enum class StrengthRecordType(val label: String) {
    ESTIMATED_ONE_REP_MAX("Estimated 1RM"),
    HEAVIEST_WEIGHT("Heaviest weight"),
    BEST_SET_VOLUME("Best set volume"),
}

/** Best values for one exercise, each with the set that achieved it. */
data class ExerciseRecords(
    val estimatedOneRepMax: RecordValue? = null,
    val heaviestWeight: RecordValue? = null,
    val bestSetVolume: RecordValue? = null,
) {
    val isEmpty get() = estimatedOneRepMax == null && heaviestWeight == null && bestSetVolume == null

    fun value(type: StrengthRecordType): RecordValue? = when (type) {
        StrengthRecordType.ESTIMATED_ONE_REP_MAX -> estimatedOneRepMax
        StrengthRecordType.HEAVIEST_WEIGHT -> heaviestWeight
        StrengthRecordType.BEST_SET_VOLUME -> bestSetVolume
    }
}

/** [valueKg] is kilograms for weights and the 1RM estimate, and kilogram-reps for set volume. */
data class RecordValue(val valueKg: Double, val weightKg: Double, val reps: Int, val workoutId: String, val startedAt: Long)

/** A record the given workout set over everything saved before it. */
data class PersonalRecord(
    val exerciseId: String,
    val type: StrengthRecordType,
    val value: RecordValue,
    /** The record it beat. Never null: a first-ever performance is not reported as a record. */
    val previous: RecordValue,
)

/** Of one exercise's records the one worth showing: a heavier weight says more than an estimate. */
fun List<PersonalRecord>.foremost(): PersonalRecord =
    minBy { listOf(StrengthRecordType.HEAVIEST_WEIGHT, StrengthRecordType.ESTIMATED_ONE_REP_MAX, StrengthRecordType.BEST_SET_VOLUME).indexOf(it.type) }

private const val RECORD_EPSILON = 1e-6

/** Strictly larger wins; an equal value wins only if it was achieved earlier, so input order never matters. */
private fun better(valueKg: Double, startedAt: Long, current: RecordValue?) =
    current == null || valueKg > current.valueKg + RECORD_EPSILON ||
        (valueKg >= current.valueKg - RECORD_EPSILON && startedAt < current.startedAt)

private fun Workout.strengthSets(exerciseId: String): Sequence<LoggedSet> =
    exercises.asSequence().filter { it.exerciseId == exerciseId }.flatMap { it.sets.asSequence() }.filter { it.countsForStrength() }

/** Records for every exercise in [exerciseIds] in a single pass over [workouts], in any order. */
fun exerciseRecords(workouts: List<Workout>, exerciseIds: Set<String>): Map<String, ExerciseRecords> {
    val records = HashMap<String, ExerciseRecords>()
    for (workout in workouts) for (entry in workout.exercises) {
        if (entry.exerciseId !in exerciseIds) continue
        var best = records[entry.exerciseId]
        for (set in entry.sets) if (set.countsForStrength()) best = (best ?: ExerciseRecords()).including(workout, set)
        if (best != null) records[entry.exerciseId] = best
    }
    return records
}

private fun ExerciseRecords.including(workout: Workout, set: LoggedSet): ExerciseRecords {
    val weight = set.weightKg ?: return this
    val reps = set.reps ?: return this
    fun record(value: Double) = RecordValue(value, weight, reps, workout.id, workout.startedAt)
    // Years of sets are compared and hardly any of them is a record, so only a record is built.
    fun beats(value: Double, current: RecordValue?) = better(value, workout.startedAt, current)
    var next = this
    val e1rm = estimatedOneRepMaxKg(weight, reps)
    if (e1rm != null && beats(e1rm, next.estimatedOneRepMax)) next = next.copy(estimatedOneRepMax = record(e1rm))
    // Of one workout's sets at the same weight, the one with more reps is the one to name.
    fun outdoes(current: RecordValue?) = current != null && current.workoutId == workout.id && weight >= current.valueKg - RECORD_EPSILON && reps > current.reps
    if (beats(weight, next.heaviestWeight) || outdoes(next.heaviestWeight)) next = next.copy(heaviestWeight = record(weight))
    if (beats(weight * reps, next.bestSetVolume)) next = next.copy(bestSetVolume = record(weight * reps))
    return next
}

/** All-time records for [exerciseId] across [workouts]; ties keep the earliest achievement. */
fun exerciseRecords(workouts: List<Workout>, exerciseId: String): ExerciseRecords =
    exerciseRecords(workouts, setOf(exerciseId))[exerciseId] ?: ExerciseRecords()

/**
 * Records [workout] set over saved [history] started strictly before it. Exercises without any
 * earlier qualifying set produce nothing, so a first session never floods the summary.
 */
fun personalRecords(workout: Workout, history: List<Workout>): List<PersonalRecord> {
    val ids = workout.exercises.mapTo(LinkedHashSet()) { it.exerciseId }
    val earlier = exerciseRecords(history.filter { it.id != workout.id && it.startedAt < workout.startedAt }, ids)
    val current = exerciseRecords(listOf(workout), ids)
    return ids.flatMap { exerciseId ->
        val before = earlier[exerciseId] ?: return@flatMap emptyList()
        val now = current[exerciseId] ?: return@flatMap emptyList()
        StrengthRecordType.entries.mapNotNull { type ->
            val achieved = now.value(type) ?: return@mapNotNull null
            val previous = before.value(type) ?: return@mapNotNull null
            if (better(achieved.valueKg, achieved.startedAt, previous)) PersonalRecord(exerciseId, type, achieved, previous) else null
        }
    }
}

/** One point per workout: the best estimated 1RM and heaviest weight on that date. */
data class StrengthPoint(val workoutId: String, val date: LocalDate, val estimatedOneRepMaxKg: Double?, val heaviestWeightKg: Double)

/** Chronological per-workout progress for [exerciseId]; workouts without a loaded working set are skipped. */
fun strengthProgress(history: List<Workout>, exerciseId: String): List<StrengthPoint> =
    history.distinctBy { it.id }.sortedBy { it.startedAt }.mapNotNull { workout ->
        val sets = workout.strengthSets(exerciseId).toList()
        if (sets.isEmpty()) return@mapNotNull null
        StrengthPoint(
            workout.id,
            workout.localDate(),
            sets.mapNotNull { estimatedOneRepMaxKg(it.weightKg, it.reps) }.maxOrNull(),
            sets.maxOf { it.weightKg ?: 0.0 },
        )
    }

/**
 * Completed logs (warmups included, Myo components excluded) from the most recent saved workout
 * that recorded [exerciseId], one list per entry of that exercise in logged order. Empty when there
 * is no such workout.
 */
fun previousEntries(history: List<Workout>, exerciseId: String, excludeWorkoutId: String? = null): List<List<LoggedSet>> {
    var best: Workout? = null
    var bestEntries: List<List<LoggedSet>> = emptyList()
    for (workout in history) {
        if (workout.id == excludeWorkoutId || (best != null && workout.startedAt <= best.startedAt)) continue
        // An exercise that is new, or was last done long ago, is looked for in every workout there is.
        if (workout.exercises.none { it.exerciseId == exerciseId }) continue
        val entries = workout.exercises.filter { it.exerciseId == exerciseId }
            .map { entry -> entry.sets.filter { it.completed && it.segmentOf == null } }
            .filter { it.isNotEmpty() }
        if (entries.isEmpty()) continue
        best = workout
        bestEntries = entries
    }
    return bestEntries
}

/**
 * Last time's logs for the [occurrence]-th entry of [exerciseId] in the current workout (0 for the
 * first): the same occurrence last time, or its first entry when last time had fewer.
 */
fun previousPerformance(history: List<Workout>, exerciseId: String, excludeWorkoutId: String? = null, occurrence: Int = 0): List<LoggedSet> {
    val entries = previousEntries(history, exerciseId, excludeWorkoutId)
    return entries.getOrNull(occurrence) ?: entries.firstOrNull().orEmpty()
}

/**
 * Pairs each current top-level log with the previous log at the same position among sets of the
 * same kind (warmup or working) and side. When last time's sidedness differs, a sided set pairs
 * with unsided logs and an unsided set with left logs. Keys are current set IDs; unmatched sets
 * are absent.
 */
fun SessionExercise.previousValues(previous: List<LoggedSet>): Map<String, LoggedSet> {
    if (previous.isEmpty()) return emptyMap()
    val pools = previous.groupBy { it.warmup to it.side }
    val seen = HashMap<Pair<Boolean, SetSide?>, Int>()
    val result = HashMap<String, LoggedSet>()
    for (set in sets) {
        if (set.segmentOf != null) continue
        val key = set.warmup to set.side
        val position = seen.getOrDefault(key, 0)
        seen[key] = position + 1
        val pool = pools[key] ?: pools[set.warmup to (if (set.side == null) SetSide.LEFT else null)]
        pool?.getOrNull(position)?.let { result[set.id] = it }
    }
    return result
}

/**
 * True when every completed working set last time had a rep-range top, reached it and carried
 * weight. This is a double-progression cue, not a prescription: the lifter chooses whether and how
 * much to add.
 */
fun readyForMoreLoad(previous: List<LoggedSet>): Boolean {
    val working = previous.filter { !it.warmup && it.completed }
    return working.isNotEmpty() && working.all { set ->
        val top = set.targetRepsMax ?: return@all false
        (set.reps ?: 0) >= top && (set.weightKg ?: 0.0) > 0.0
    }
}

/**
 * Whether to show the add-weight cue for [entry] now: last time qualified ([readyForMoreLoad]), no
 * working set is logged yet, and the next working set isn't already heavier than its match.
 */
fun SessionExercise.showsMoreLoadCue(previous: List<LoggedSet>, paired: Map<String, LoggedSet>): Boolean =
    loadCue(previous, paired) == LoadCue.AVAILABLE

enum class LoadCue { UNQUALIFIED, AVAILABLE, ALREADY_HEAVIER, LOGGED }

fun SessionExercise.loadCue(previous: List<LoggedSet>, paired: Map<String, LoggedSet>): LoadCue {
    if (!readyForMoreLoad(previous)) return LoadCue.UNQUALIFIED
    if (sets.any { it.completed && !it.warmup }) return LoadCue.LOGGED
    val next = sets.firstOrNull { !it.warmup && it.segmentOf == null } ?: return LoadCue.AVAILABLE
    val planned = next.weightKg ?: return LoadCue.AVAILABLE
    val before = paired[next.id]?.weightKg ?: return LoadCue.AVAILABLE
    return if (planned > before + RECORD_EPSILON) LoadCue.ALREADY_HEAVIER else LoadCue.AVAILABLE
}
