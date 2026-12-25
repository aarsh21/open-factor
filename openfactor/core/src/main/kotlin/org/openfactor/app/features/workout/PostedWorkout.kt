package org.openfactor.app

import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** One logged working set as it is drawn on a picture: a brick for every rep. No reps means it was timed or measured. */
data class RepColumn(val reps: Int?, val partials: Int = 0) {
    val height: Int get() = (reps ?: 0) + partials
}

/** One number big enough to fill a picture, and the few words that say what it is: "100" and "kg × 5". */
data class Headline(val figure: String, val words: String)

data class BestLift(
    val headline: Headline,
    val exercise: String,
    val record: Boolean,
    /** The heaviest weight of every workout with this exercise, up to and including this one. */
    val climb: List<Double>,
    val sets: List<RepColumn>,
)

/** One line of the set list: an exercise and the best that was done in it, without the unit every line would repeat. */
data class PostedExercise(val name: String, val best: String, val record: Boolean)

/** The month up to and including this workout. */
data class PostedMonth(val month: YearMonth, val days: Set<Int>, val today: Int, val workouts: Int)

/** What a picture of a finished workout says: one thing at a time, and never a note or a gym. */
data class PostedWorkout(
    val name: String,
    /** Missing when nothing was lifted, as in a run or a plank. */
    val best: BestLift?,
    /** All the weight that was moved; reps where there was none; time where nothing was counted. */
    val total: Headline,
    /** One list per exercise, in the order they were done. */
    val columns: List<List<RepColumn>>,
    /** Everything that was done, in order, each exercise once. */
    val exercises: List<PostedExercise>,
    val minutes: Long,
    val month: PostedMonth,
)

private fun SessionExercise.workingLogs() = sets.filter { it.completed && !it.warmup }

private fun List<LoggedSet>.columns() = map { RepColumn(it.reps, it.partialReps ?: 0) }

fun Workout.posted(catalog: Map<String, Exercise>, history: List<Workout>, pounds: Boolean, distanceImperial: Boolean = false): PostedWorkout {
    val logs = exercises.map { it.workingLogs() }.filter { it.isNotEmpty() }
    val volume = volumeKg()
    val reps = logs.sumOf { sets -> sets.sumOf { it.reps ?: 0 } }
    val minutes = elapsedSeconds(finishedAt ?: startedAt) / 60
    val unit = if (pounds) "lb" else "kg"
    val records = personalRecords(this, history).groupBy { it.exerciseId }.mapValues { (_, all) -> all.foremost() }
    return PostedWorkout(
        name, bestLift(catalog, history, pounds),
        total = when {
            // "7,571 kg" as it reads everywhere else, with the unit moved into the words.
            volume > 0 -> Headline(volume.displayVolume(pounds, pictureLocale()).removeSuffix(unit).trim(), "$unit lifted")
            reps > 0 -> Headline("$reps", if (reps == 1) "rep" else "reps")
            else -> Headline("$minutes", if (minutes == 1L) "minute" else "minutes")
        },
        columns = logs.map { it.columns() },
        exercises = exercises.filter { entry -> entry.sets.any { it.completed } }.groupBy { it.exerciseId }.map { (id, entries) ->
            val metrics = entries.first().metrics(catalog[id])
            PostedExercise(catalog[id]?.title ?: entries.first().exerciseName ?: "Exercise",
                // A trophy stands beside the set that earned it, which is not the heaviest one when more reps did it.
                records[id]?.takeIf { it.type != StrengthRecordType.HEAVIEST_WEIGHT }?.value?.let { "${it.weightKg.displayWeight(pounds)} × ${it.reps}" }
                    ?: entries.flatMap { it.workingLogs() }.ifEmpty { entries.flatMap { it.sets }.filter { it.completed } }.bestInWords(metrics, pounds, distanceImperial), id in records)
        }.shortNames(),
        minutes = minutes, month = postedMonth(history),
    )
}

/** Grouped as they are used to, "1,00,000" or "100.000", in the digits everything else on the picture has. */
private fun pictureLocale(): Locale = Locale.getDefault().takeIf { DecimalFormatSymbols.getInstance(it).zeroDigit == '0' } ?: Locale.ENGLISH

/** "Chest-Supported Row (Elbows-In)" is one word too many on a picture, unless another row is on it as well. */
private fun List<PostedExercise>.shortNames(): List<PostedExercise> {
    val short = map { it.name.substringBefore(" (").trim().ifEmpty { it.name } }
    return mapIndexed { at, exercise -> if (short.count { it == short[at] } == 1) exercise.copy(name = short[at]) else exercise }
}

/** "100 × 5", "12 reps", "1:30" or "5 km": whichever of them says most about these sets. */
private fun List<LoggedSet>.bestInWords(metrics: List<SetMetric>, pounds: Boolean, distanceImperial: Boolean): String {
    // The same sets that records are made of. Without one, whatever was lifted.
    val lifted = filter { it.countsForStrength() }.ifEmpty { filter { (it.weightKg ?: 0.0) > 0.0 && it.reps != null } }.maxWithOrNull(compareBy({ it.weightKg }, { it.reps }))
    if (lifted != null) return "${lifted.weightKg!!.displayWeight(pounds)} × ${lifted.reps}"
    // The least help is the best of them, and none at all is better still.
    val helped = filter { it.assistanceKg != null && it.reps != null }.minWithOrNull(compareBy<LoggedSet> { it.assistanceKg }.thenByDescending { it.reps })
    if (helped != null && helped.assistanceKg!! > 0.0) return "−${helped.assistanceKg.displayWeight(pounds)} × ${helped.reps}"
    (helped?.reps ?: mapNotNull { it.reps }.maxOrNull())?.let { return if (it == 1) "1 rep" else "$it reps" }
    val far = metrics.firstOrNull { it == SetMetric.DISTANCE_LONG || it == SetMetric.DISTANCE_SHORT || it == SetMetric.DISTANCE_PER_SIDE }
    val furthest = filter { it.distanceMeters != null }.maxByOrNull { it.distanceMeters!! }
    if (far != null && furthest != null) return "${far.display(furthest, pounds, distanceImperial)} ${far.label(pounds, distanceImperial).substringBefore(" /")}"
    val seconds = mapNotNull { it.durationSeconds }.maxOrNull()?.toLong() ?: return if (size == 1) "1 set" else "$size sets"
    return if (seconds >= 3600) "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
        else "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
}

/** What came later has not happened yet as far as this picture goes. */
private fun Workout.postedMonth(history: List<Workout>): PostedMonth {
    val today: LocalDate = localDate()
    val month = YearMonth.from(today)
    val sofar = (history.filter { it.id != id && it.startedAt <= startedAt && it.completedSets() > 0 } + this)
        .distinctBy { it.id }.filter { YearMonth.from(it.localDate()) == month }
    return PostedMonth(month, sofar.mapTo(HashSet()) { it.localDate().dayOfMonth }, today.dayOfMonth, sofar.size)
}

/** The heaviest new record; without one, the heaviest set of the day. */
private fun Workout.bestLift(catalog: Map<String, Exercise>, history: List<Workout>, pounds: Boolean): BestLift? {
    val lifted = exercises.flatMap { entry -> entry.workingLogs().filter { it.countsForStrength() }.map { entry to it } }
    val heaviest = compareBy<Pair<SessionExercise, LoggedSet>>({ it.second.weightKg }, { it.second.reps })
    val records = personalRecords(this, history).filter { it.type == StrengthRecordType.HEAVIEST_WEIGHT }.mapTo(HashSet()) { it.exerciseId }
    val new = lifted.filter { it.first.exerciseId in records }.maxWithOrNull(heaviest)
    val (entry, set) = new ?: lifted.maxWithOrNull(heaviest) ?: return null
    val exercise = catalog[entry.exerciseId]
    val metric = entry.metrics(exercise).firstOrNull { it.isLoad } ?: SetMetric.WEIGHT
    val unit = (if (pounds) "lb" else "kg") + if (metric == SetMetric.WEIGHT) "" else "/side"
    return BestLift(
        Headline(set.weightKg!!.displayWeight(pounds), "$unit × ${set.reps}"),
        exercise?.title ?: entry.exerciseName ?: "Exercise", new != null,
        climb = strengthProgress(history.filter { it.id != id && it.startedAt < startedAt } + this, entry.exerciseId).map { it.heaviestWeightKg },
        sets = entry.workingLogs().columns(),
    )
}
