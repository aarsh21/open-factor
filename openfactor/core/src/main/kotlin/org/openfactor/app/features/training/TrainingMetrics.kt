package org.openfactor.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

fun averageWeeklySets(sets: Int, days: Int): Double {
    require(days > 0) { "The averaging period must be positive" }
    return sets * 7.0 / days
}

/**
 * Count logical working sets with any completed actual, not each side or extra segment. This
 * preserves local completion eligibility; source persisted isSkipped is a separate contract.
 */
fun SessionExercise.completedWorkingSets() = completedLogicalSets { !it.warmup }

fun Workout.completedWorkingSets() = exercises.sumOf { it.completedWorkingSets() }

/** Prefer the live copy, so finishing/importing a session cannot count its identity twice. */
fun AppData.trainingWorkouts(): List<Workout> =
    (listOfNotNull(active) + history).distinctBy { it.id }

/**
 * [trainingWorkouts] of these days, in the same order. A day is looked up only for workouts that could be on one of them:
 * no time zone is more than [ZONES] from UTC, which leaves out years of others by their start alone.
 */
fun AppData.trainingWorkouts(days: ClosedRange<LocalDate>): List<Workout> {
    val near = days.start.utc() - ZONES..days.endInclusive.plusDays(1).utc() + ZONES
    // The first copy of a repeated identity counts, also when that one was on another day.
    val ids = (listOfNotNull(active) + history).filter { it.startedAt in near }.mapTo(HashSet()) { it.id }
    if (ids.isEmpty()) return emptyList()
    return (listOfNotNull(active) + history).filter { it.id in ids }.distinctBy { it.id }.filter { it.startedAt in near && it.localDate() in days }
}

private const val ZONES = 18 * 3_600_000L
private fun LocalDate.utc() = toEpochDay() * 86_400_000L

/** Whether this started after [day], looking up its own day only when that is close. */
private fun Workout.isAfter(day: LocalDate): Boolean = when {
    startedAt < day.utc() - ZONES -> false
    startedAt > day.plusDays(1).utc() + ZONES -> true
    else -> localDate().isAfter(day)
}

/** One pass shared by all exercise tiles; imported duplicate workout identities count once. */
fun recordedExerciseSets(history: List<Workout>, today: LocalDate): Map<String, Int> {
    val counts = mutableMapOf<String, Int>()
    val seen = hashSetOf<String>()
    history.forEach { workout ->
        if (seen.add(workout.id) && !workout.isAfter(today)) workout.exercises.forEach { exercise ->
            counts[exercise.exerciseId] = counts.getOrDefault(exercise.exerciseId, 0) + exercise.completedWorkingSets()
        }
    }
    return counts
}

/** Every exercise with a completed set. Years of workouts repeat the same few, which are looked at once. */
fun performedExercises(history: List<Workout>): Set<String> {
    val performed = LinkedHashSet<String>()
    for (workout in history) for (entry in workout.exercises)
        if (entry.exerciseId !in performed && entry.sets.any { it.completed }) performed += entry.exerciseId
    return performed
}

data class TrainingTotals(val sets: Int = 0, val exercises: Int = 0, val muscles: Int = 0)

private fun List<SessionExercise>.totals(catalog: List<Exercise>): TrainingTotals {
    val working = filter { it.completedWorkingSets() > 0 }
    val ids = working.map { it.exerciseId }.toSet()
    val muscles =
        catalog
            .filter { it.id in ids }
            .flatMap { it.muscles + it.secondary }
            .filter { it.isNotBlank() }
            .toSet()
    return TrainingTotals(working.sumOf { it.completedWorkingSets() }, ids.size, muscles.size)
}

data class DashboardMetrics(
    val allWorkouts: Boolean,
    val history: List<Workout>,
    val weekly: List<Workout>,
    val totals: TrainingTotals,
    val completedWorkouts: Int,
    val includesActive: Boolean,
    val plan: TrainingTotals?,
    val planCycle: Int?,
)

fun AppData.dashboardMetrics(
    catalog: List<Exercise>,
    today: LocalDate = LocalDate.now(),
): DashboardMetrics {
    val program = programs.find { it.id == activeProgramId }
    // No active program is a useful all-workouts dashboard, never an empty filter.
    val all = preferences.dashboardAllWorkouts || program == null
    fun inScope(w: Workout) = all || w.programId == program?.id
    val saved =
        history
            .distinctBy { it.id }
            .filter { inScope(it) && !it.isAfter(today) }
            .sortedByDescending { it.startedAt }
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekly = trainingWorkouts(monday..today).filter(::inScope)
    val current =
        active?.takeIf { w -> weekly.any { it.id == w.id } && w.completedWorkingSets() > 0 }
    val cycle =
        if (!all && program != null) {
            trainingWorkouts()
                .filter {
                    it.programId == program.id &&
                        !it.isAfter(today) &&
                        it.programCycle in 0 until program.cycleCount
                }
                .maxByOrNull { it.startedAt }
                ?.programCycle ?: 0
        } else null
    // A literal pass through the selected/latest cycle, not an invented calendar schedule.
    val plan =
        if (program != null && cycle != null) {
            program.days
                .mapNotNull { program.toWorkout(it.id, cycle, 0) }
                .flatMap { it.exercises }
                .map { e -> e.copy(sets = e.sets.map { it.copy(completed = true) }) }
                .totals(catalog)
        } else null
    return DashboardMetrics(
        all,
        saved,
        weekly,
        weekly.flatMap { it.exercises }.totals(catalog),
        saved.count { it.localDate() in monday..today },
        current != null,
        plan,
        cycle,
    )
}
