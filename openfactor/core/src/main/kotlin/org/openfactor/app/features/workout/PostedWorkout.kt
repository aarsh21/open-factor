package org.openfactor.app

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

/** What a picture of a finished workout says: one thing at a time, and never a note or a gym. */
data class PostedWorkout(
    val name: String,
    /** Missing when nothing was lifted, as in a run or a plank. */
    val best: BestLift?,
    /** All the weight that was moved; reps where there was none; time where nothing was counted. */
    val total: Headline,
    /** One list per exercise, in the order they were done. */
    val columns: List<List<RepColumn>>,
)

private fun SessionExercise.workingLogs() = sets.filter { it.completed && !it.warmup }

private fun List<LoggedSet>.columns() = map { RepColumn(it.reps, it.partialReps ?: 0) }

fun Workout.posted(catalog: Map<String, Exercise>, history: List<Workout>, pounds: Boolean): PostedWorkout {
    val logs = exercises.map { it.workingLogs() }.filter { it.isNotEmpty() }
    val volume = volumeKg()
    val reps = logs.sumOf { sets -> sets.sumOf { it.reps ?: 0 } }
    val minutes = elapsedSeconds(finishedAt ?: startedAt) / 60
    val unit = if (pounds) "lb" else "kg"
    return PostedWorkout(
        name, bestLift(catalog, history, pounds),
        total = when {
            // "7,571 kg" as it reads everywhere else, with the unit moved into the words.
            volume > 0 -> Headline(volume.displayVolume(pounds).removeSuffix(unit).trim(), "$unit lifted")
            reps > 0 -> Headline("$reps", if (reps == 1) "rep" else "reps")
            else -> Headline("$minutes", if (minutes == 1L) "minute" else "minutes")
        },
        columns = logs.map { it.columns() },
    )
}

/** The heaviest new record; without one, the heaviest set of the day. */
private fun Workout.bestLift(catalog: Map<String, Exercise>, history: List<Workout>, pounds: Boolean): BestLift? {
    val lifted = exercises.flatMap { entry -> entry.workingLogs().filter { (it.weightKg ?: 0.0) > 0.0 && it.reps != null }.map { entry to it } }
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
