package org.openfactor.app

import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** One logged set as it is drawn on a picture: a petal, a groove or a floor for every rep. No reps means it was timed or measured, no weight that none was lifted. */
data class PostedSet(val reps: Int?, val partials: Int = 0, val weightKg: Double? = null, /** "100×5", "8+3", "1:30". */ val said: String = "", /** The one a new record was set with. */ val record: Boolean = false) {
    val all: Int get() = (reps ?: 0) + partials
}

/** One number big enough to fill a picture, and the few words that say what it is: "100" and "kg × 5". */
data class Headline(val figure: String, val words: String)

data class BestLift(
    val headline: Headline,
    val exercise: String,
    val record: Boolean,
    val reps: Int,
    /** The weights that led here, today's first and each only once in a row. Empty when today is not the top of a climb. */
    val steps: List<String>,
    /** The heaviest weight of every workout with this exercise, up to and including this one. */
    val climb: List<Double>,
    val sets: List<PostedSet>,
)

/** One exercise and everything that was done in it. */
data class PostedExercise(
    val name: String,
    /** The best set, without the unit every line would repeat. */
    val best: String,
    val record: Boolean,
    val sets: List<PostedSet> = emptyList(),
    /** Missing when no weight was moved, as in a plank. */
    val volumeKg: Double? = null,
    /** What it comes to: its weight, or its reps, or its best time. */
    val sum: String = "",
    /** The most weight any set had, and how it is said. Missing when none had one. */
    val heaviestKg: Double? = null,
    val heaviest: String? = null,
)

/** The month up to and including this workout. */
data class PostedMonth(
    val month: YearMonth,
    /** The days that were trained, and how much was lifted on them: from 0 to 1 of the most, or missing when nothing was. */
    val days: Map<Int, Double?>,
    val today: Int,
    val workouts: Int,
)

/** What a picture of a finished workout says: one thing at a time, and never a note or a gym. */
data class PostedWorkout(
    val name: String,
    /** Missing when nothing was lifted, as in a run or a plank. */
    val best: BestLift?,
    /** All the weight that was moved; reps where there was none; time where nothing was counted. */
    val total: Headline,
    /** Whole reps of the working sets. */
    val reps: Int,
    val records: Int,
    /** As many as the finished workout says: two sides or a cluster are one. */
    val sets: Int,
    /** The working sets as they were logged, one list per entry: an exercise that was done twice is there twice. */
    val columns: List<List<PostedSet>>,
    /** Everything that was done, in order, each exercise once. */
    val exercises: List<PostedExercise>,
    val minutes: Long,
    val month: PostedMonth,
)

private fun SessionExercise.workingLogs() = sets.filter { it.completed && !it.warmup }

fun Workout.posted(catalog: Map<String, Exercise>, history: List<Workout>, pounds: Boolean, distanceImperial: Boolean = false): PostedWorkout {
    val logs = exercises.map { it.workingLogs() }.filter { it.isNotEmpty() }
    val volume = volumeKg()
    val reps = logs.sumOf { sets -> sets.sumOf { it.reps ?: 0 } }
    val minutes = elapsedSeconds(finishedAt ?: startedAt) / 60
    val unit = if (pounds) "lb" else "kg"
    val records = personalRecords(this, history).groupBy { it.exerciseId }.mapValues { (_, all) -> all.foremost() }
    return PostedWorkout(
        name, bestLift(catalog, history, pounds, distanceImperial),
        total = when {
            // "7,571 kg" as it reads everywhere else, with the unit moved into the words.
            volume > 0 -> Headline(volume.displayVolume(pounds, pictureLocale()).removeSuffix(unit).trim(), "$unit lifted")
            reps > 0 -> Headline("$reps", if (reps == 1) "rep" else "reps")
            else -> Headline("$minutes", if (minutes == 1L) "minute" else "minutes")
        },
        reps = reps, records = records.size, sets = completedSets(),
        columns = logs.map { sets -> sets.map { PostedSet(it.reps, it.partialReps ?: 0) } },
        exercises = exercises.filter { entry -> entry.sets.any { it.completed } }.groupBy { it.exerciseId }.map { (id, entries) ->
            val metrics = entries.first().metrics(catalog[id])
            // Without a working set, what was warmed up with is what was done.
            val done = entries.flatMap { it.workingLogs() }.ifEmpty { entries.flatMap { it.sets }.filter { it.completed } }
            val moved = copy(exercises = entries).volumeKg().takeIf { it > 0 }
            // Nothing was done in a set of no reps, so there is nothing to draw.
            val drawn = done.filterNot { it.reps == 0 && (it.partialReps ?: 0) == 0 }
            val best = done.bestInWords(metrics, pounds, distanceImperial)
            // A heavier piece of a longer set is not what the exercise was done with; without a set that counts, whatever was lifted.
            val heaviest = drawn.filter { it.countsForStrength() }.ifEmpty { drawn }.mapNotNull { it.weightKg }.maxOrNull()?.takeIf { it > 0 }
            val counted = done.sumOf { it.reps ?: 0 }
            PostedExercise(catalog[id]?.title ?: entries.first().exerciseName ?: "Exercise",
                // A trophy stands beside the set that earned it, the one the finished workout names too.
                records[id]?.value?.let { "${it.weightKg.displayWeight(pounds)} × ${it.reps}" } ?: best, id in records,
                drawn.map { it.posted(metrics, pounds, distanceImperial) }.marked(records[id]?.value?.weightKg, records[id]?.value?.reps), moved,
                moved?.displayVolume(pounds, pictureLocale())?.removeSuffix(unit)?.trim() ?: if (counted > 0) "$counted ${if (counted == 1) "rep" else "reps"}" else best,
                heaviest, heaviest?.displayWeight(pounds))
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

/** One set on a line with the others: "100×5", "12", "8+3" or "1:30". */
private fun LoggedSet.inWords(metrics: List<SetMetric>, pounds: Boolean, distanceImperial: Boolean): String =
    listOf(this).bestInWords(metrics, pounds, distanceImperial).replace(" × ", "×").removeSuffix(" reps").removeSuffix(" rep") + partialReps?.takeIf { it > 0 && reps != null }?.let { "+$it" }.orEmpty()

private fun LoggedSet.posted(metrics: List<SetMetric>, pounds: Boolean, distanceImperial: Boolean) =
    PostedSet(reps, partialReps ?: 0, weightKg?.takeIf { it > 0 }, inWords(metrics, pounds, distanceImperial))

/** The first set that was as heavy and as long as the record is the one that set it. */
private fun List<PostedSet>.marked(weightKg: Double?, reps: Int?): List<PostedSet> {
    val at = indexOfFirst { it.weightKg != null && it.weightKg == weightKg && it.reps == reps }
    return mapIndexed { index, set -> if (index == at) set.copy(record = true) else set }
}

/** What came later has not happened yet as far as this picture goes. */
private fun Workout.postedMonth(history: List<Workout>): PostedMonth {
    val today: LocalDate = localDate()
    val month = YearMonth.from(today)
    val sofar = (history.filter { it.id != id && it.startedAt <= startedAt && it.completedSets() > 0 } + this)
        .distinctBy { it.id }.filter { YearMonth.from(it.localDate()) == month }
    val lifted = sofar.groupBy { it.localDate().dayOfMonth }.mapValues { (_, that) -> that.sumOf { it.volumeKg() } }
    val most = lifted.values.max()
    return PostedMonth(month, lifted.mapValues { (_, kg) -> (kg / most).takeIf { kg > 0 } }, today.dayOfMonth, sofar.size)
}

/** As many as can still be told apart on a picture. */
private const val STEPS = 9

/** The way up to today's weight, in steps: the same weight again is no step, and a lift that was as heavy before a lighter day is not the top of anything. */
internal fun List<Double>.steps(): List<Double> {
    val steps = filterIndexed { at, kg -> at == 0 || kg != this[at - 1] }
    if (steps.size < 2 || steps.last() <= steps.dropLast(1).max()) return emptyList()
    return steps.takeLast(STEPS).asReversed()
}

/** The heaviest new record; without one, the heaviest set of the day. */
private fun Workout.bestLift(catalog: Map<String, Exercise>, history: List<Workout>, pounds: Boolean, distanceImperial: Boolean): BestLift? {
    val lifted = exercises.flatMap { entry -> entry.workingLogs().filter { it.countsForStrength() }.map { entry to it } }
    val heaviest = compareBy<Pair<SessionExercise, LoggedSet>>({ it.second.weightKg }, { it.second.reps })
    val records = personalRecords(this, history).filter { it.type == StrengthRecordType.HEAVIEST_WEIGHT }.mapTo(HashSet()) { it.exerciseId }
    val new = lifted.filter { it.first.exerciseId in records }.maxWithOrNull(heaviest)
    val (entry, set) = new ?: lifted.maxWithOrNull(heaviest) ?: return null
    val exercise = catalog[entry.exerciseId]
    val metric = entry.metrics(exercise).firstOrNull { it.isLoad } ?: SetMetric.WEIGHT
    val unit = (if (pounds) "lb" else "kg") + if (metric == SetMetric.WEIGHT) "" else "/side"
    val climb = strengthProgress(history.filter { it.id != id && it.startedAt < startedAt } + this, entry.exerciseId).map { it.heaviestWeightKg }
    return BestLift(
        Headline(set.weightKg!!.displayWeight(pounds), "$unit × ${set.reps}"),
        exercise?.title ?: entry.exerciseName ?: "Exercise", new != null,
        reps = set.reps!!, steps = climb.steps().map { it.displayWeight(pounds) }, climb = climb,
        sets = entry.workingLogs().map { it.posted(entry.metrics(exercise), pounds, distanceImperial) },
    )
}
