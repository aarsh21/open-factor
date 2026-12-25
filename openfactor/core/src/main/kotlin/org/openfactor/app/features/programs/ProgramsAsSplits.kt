package org.openfactor.app

private const val WEEK = 7
private const val NAME_LIMIT = 80

/**
 * Programs and splits were two ways to plan the same week. Every program that has not been one yet becomes a split, its
 * workouts become templates, and the one that was active leads. A template keeps the id of the day it came from, so the
 * workouts already done from that day still say what is next.
 */
fun AppData.withProgramsAsSplits(): AppData {
    val left = programs.filterNot { it.asSplit } + listOfNotNull(programDraft?.takeIf { draft -> programs.none { it.id == draft.id } })
    if (left.isEmpty() && programDraft == null && activeProgramId == null) return this
    val made = left.sortedBy { if (it.id == activeProgramId) 0 else 1 }.map { it to it.workoutsAsTemplates() }
    val known = routines.mapTo(HashSet()) { it.id }
    val splits = made.flatMap { (program, templates) -> program.weeks(templates.mapTo(HashSet()) { it.id }) }
        .filter { split -> templateSplits.none { it.id == split.id } }
    val (first, rest) = splits.partition { it.id == activeProgramId }
    return copy(
        routines = routines + made.flatMap { it.second }.distinctBy { it.id }.filterNot { it.id in known },
        templateSplits = first + templateSplits + rest,
        // The draft is kept beside the saved ones: it may be the only copy.
        programs = (programs + left.filter { it.id == programDraft?.id }).distinctBy { it.id }.map { it.copy(asSplit = true) },
        programDraft = null,
        activeProgramId = null,
    )
}

private fun TrainingProgram.workoutsAsTemplates(): List<Routine> = days.mapNotNull { day ->
    // A template has each exercise once: a second turn at it adds its sets.
    val targets = day.exercises.groupBy { it.exerciseId }.filterKeys { it.isNotBlank() }.map { (id, turns) -> turns.asTarget(id, cycleUnit) }.take(100)
    if (targets.isEmpty()) null
    else Routine(day.id, day.name.trim().take(NAME_LIMIT).ifBlank { "Workout" }, targets.map { it.exerciseId }, targets)
}

private fun List<PlannedExercise>.asTarget(exerciseId: String, unit: ProgramCycleUnit): TemplateExercise {
    val now = map { planned -> planned.cycles.firstOrNull { !it.skip && it.sets.isNotEmpty() } ?: CycleTarget() }
    val sets = now.flatMap { it.sets }
    return TemplateExercise(
        exerciseId, sets.size.coerceIn(1, 30),
        repsMin = sets.mapNotNull { it.repsMin }.minOrNull(), repsMax = sets.mapNotNull { it.repsMax }.maxOrNull(),
        restSeconds = now.firstNotNullOfOrNull { it.restSeconds }, note = laterWeeks(unit),
    ).let { target -> if (target.validationError() == null) target else target.copy(repsMin = null) }
}

/** What a template has no field for, in the exercise's note: how the weeks differ, and how much to hold back. */
private fun List<PlannedExercise>.laterWeeks(unit: ProgramCycleUnit): String {
    val weeks = List(maxOf { it.cycles.size }) { week -> mapNotNull { it.cycles.getOrNull(week)?.inWords() }.joinToString(" + ") }
    if (weeks.distinct().size <= 1) return first().cycles.firstOrNull()?.takeIf { cycle -> cycle.sets.any { it.rir != null || it.kind != SetKind.STANDARD } }
        ?.let { weeks.first() }.orEmpty().take(TEMPLATE_NOTE_LIMIT)
    val lines = weeks.mapIndexed { index, words -> "${unit.singular} ${index + 1}: $words" }
    return lines.runningReduce { all, line -> "$all\n$line" }.last { it.length <= TEMPLATE_NOTE_LIMIT || it == lines.first() }.take(TEMPLATE_NOTE_LIMIT)
}

/** "3 × 6–8, 2 RIR", or each kind of set on its own: "1 × 5, 2 × 8–10". */
private fun CycleTarget.inWords(): String {
    if (skip || sets.isEmpty()) return "skip"
    val runs = ArrayList<MutableList<SetTarget>>()
    for (set in sets) if (runs.lastOrNull()?.first()?.copy(id = "") == set.copy(id = "")) runs.last() += set else runs += mutableListOf(set)
    return runs.joinToString(", ") { run ->
        val set = run.first()
        val reps = when {
            set.repsMin != null && set.repsMax != null && set.repsMin != set.repsMax -> " × ${set.repsMin}–${set.repsMax}"
            set.repsMin != null && set.repsMax == null -> " × ${set.repsMin}+"
            else -> (set.repsMin ?: set.repsMax)?.let { " × $it" } ?: if (run.size == 1) " set" else " sets"
        }
        "${run.size}$reps" + (set.rir?.let { ", $it RIR" } ?: "") + if (set.kind == SetKind.STANDARD) "" else ", ${set.kind.label}"
    }
}

/** A week has seven days. A longer program first gives up its rest days, and then takes another week. */
private fun TrainingProgram.weeks(templates: Set<String>): List<TemplateSplit> {
    val slots = days.map { day -> day.id.takeIf { it in templates } }
    if (slots.all { it == null }) return emptyList()
    val title = name.trim().take(NAME_LIMIT - 4).ifBlank { "Split" }
    val chunks = if (slots.size <= WEEK) listOf(slots) else slots.filterNotNull().chunked(WEEK)
    return chunks.mapIndexed { index, chunk ->
        TemplateSplit(if (index == 0) id else "$id-${index + 1}", if (index == 0) title else "$title ${index + 1}", chunk + List(WEEK - chunk.size) { null })
    }
}

fun WorkoutCommands.programsAsSplits() = update { it.withProgramsAsSplits() }
