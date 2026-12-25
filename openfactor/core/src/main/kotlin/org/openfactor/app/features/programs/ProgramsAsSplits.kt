package org.openfactor.app

private const val WEEK = 7
private const val NAME_LIMIT = 80
private const val MOST_EXERCISES = 100
private const val MOST_SETS = 30
private const val DRAFT = " (draft)"
/** Room for the number that a second or a third part of it gets. */
private const val TITLE_LIMIT = NAME_LIMIT - 4

/**
 * Programs and splits were two ways to plan the same week. Every program that has not been one yet becomes a split, its
 * workouts become templates, and the one that was active is what comes next. A template keeps the id of the day it came
 * from, so the workouts already done from that day still say what is next. Where that id was already another template's,
 * the workouts are told which one is theirs.
 */
fun AppData.withProgramsAsSplits(): AppData {
    val draft = programDraft?.keptBeside(programs)
    val left = (programs.filterNot { it.asSplit } + listOfNotNull(draft)).sortedBy { if (it.id == activeProgramId) 0 else 1 }
    if (left.isEmpty() && programDraft == null && activeProgramId == null) return this
    val templates = routines.associateByTo(LinkedHashMap()) { it.id }
    val taken = templateSplits.mapTo(HashSet()) { it.id }
    val moved = HashMap<Pair<String?, String?>, String>()
    val made = left.map { program ->
        program to program.weeks(program.days.map { day ->
            day.asTemplates(program.cycleUnit).map { templates.placed(it) }.firstOrNull()?.also { if (it != day.id) moved[program.id to day.id] = it }
        }, taken)
    }
    fun Workout.found() = if (routineId != null) this else moved[programId to programDayId]?.let { copy(routineId = it) } ?: this
    val active = made.firstOrNull { it.first.id == activeProgramId }?.second.orEmpty()
    return copy(
        routines = templates.values.toList(),
        templateSplits = active + templateSplits + made.filterNot { it.first.id == activeProgramId }.flatMap { it.second },
        nextSplitId = active.firstOrNull()?.id ?: nextSplitId,
        programs = (programs + listOfNotNull(draft)).map { it.copy(asSplit = true) },
        programDraft = null,
        activeProgramId = null,
        // The same list when nothing moved: a new one is a change to send to other phones.
        history = if (moved.isEmpty()) history else history.map { it.found() },
        active = this.active?.found(),
        pastWorkoutEdit = pastWorkoutEdit?.let { PastWorkoutEdit(it.original.found(), it.edited.found()) },
    )
}

/** What was being changed when the app was updated may be the only copy of it, so it stands beside what was saved. */
private fun TrainingProgram.keptBeside(saved: List<TrainingProgram>): TrainingProgram? = when {
    saved.none { it.id == id } -> this
    saved.any { it.copy(asSplit = false) == copy(asSplit = false) } -> null
    else -> copy(id = freeId("$id-draft") { new -> saved.none { it.id == new } }, name = name.trim().take(TITLE_LIMIT - DRAFT.length) + DRAFT)
}

private fun freeId(wanted: String, free: (String) -> Boolean): String {
    val start = wanted.ifBlank { newId() }
    return if (free(start)) start else generateSequence(2) { it + 1 }.map { "$start-$it" }.first(free)
}

/** The same workout from the same day is one template. Another one under an id that is in use gets its own. */
private fun MutableMap<String, Routine>.placed(template: Routine): String {
    if (this[template.id] == template) return template.id
    val id = freeId(template.id) { it !in this }
    this[id] = template.copy(id = id)
    return id
}

/** The day as a template, and what a single template has no room for as more of them. Nothing for a rest day. */
private fun ProgramDay.asTemplates(unit: ProgramCycleUnit): List<Routine> {
    // A template has each exercise once: a second turn at it adds its sets.
    val targets = exercises.groupBy { it.exerciseId }.filterKeys { it.isNotBlank() }.mapNotNull { (id, turns) -> turns.asTarget(id, unit) }
    val title = name.trim().take(TITLE_LIMIT).ifBlank { "Workout" }
    return targets.chunked(MOST_EXERCISES).mapIndexed { index, part ->
        Routine(if (index == 0) id else "$id-${index + 1}", if (index == 0) title else "$title ${index + 1}", part.map { it.exerciseId }, part)
    }
}

private fun List<PlannedExercise>.week(index: Int) = mapNotNull { it.cycles.getOrNull(index) }.filter { !it.skip && it.sets.isNotEmpty() }

/** The first week that has the exercise, as that week has it. Nothing for an exercise that every week leaves out. */
private fun List<PlannedExercise>.asTarget(exerciseId: String, unit: ProgramCycleUnit): TemplateExercise? {
    val now = List(maxOf { it.cycles.size }) { week(it) }.firstOrNull { it.isNotEmpty() } ?: return null
    val sets = now.flatMap { it.sets }
    return TemplateExercise(
        exerciseId, sets.size.coerceAtMost(MOST_SETS),
        // Every set is held to what is asked here, so a limit that one of them does not have is left to the note.
        repsMin = sets.map { it.repsMin ?: 0 }.min().takeIf { it > 0 },
        repsMax = sets.map { it.repsMax ?: Int.MAX_VALUE }.max().takeIf { it < Int.MAX_VALUE },
        restSeconds = now.firstNotNullOfOrNull { it.restSeconds }, note = laterWeeks(unit),
    )
}

/** What a template has no field for, in the exercise's note: how the sets and the weeks differ, and how much to hold back. */
private fun List<PlannedExercise>.laterWeeks(unit: ProgramCycleUnit): String {
    val count = maxOf { it.cycles.size }
    val rests = (0 until count).flatMap { week -> week(week).map { it.restSeconds } }.distinct().size > 1
    val weeks = List(count) { week -> week(week).joinToString(" + ") { it.inWords(rests) }.ifEmpty { "skip" } }
    if (weeks.distinct().size <= 1) {
        val sets = week(0).flatMap { it.sets }
        val alike = sets.distinctBy { it.repsMin to it.repsMax }.size <= 1
        return if (!alike || rests || sets.size > MOST_SETS || sets.any { it.rir != null || it.kind != SetKind.STANDARD }) weeks.first().take(TEMPLATE_NOTE_LIMIT) else ""
    }
    // Weeks that ask for the same share a line, so a year of them fits.
    val lines = weeks.indices.groupBy { weeks[it] }.map { (words, same) -> "${if (same.size == 1) unit.singular else unit.plural} ${same.inRuns()}: $words" }
    val whole = lines.joinToString("\n")
    if (whole.length <= TEMPLATE_NOTE_LIMIT) return whole
    // What is cut off is seen to be cut off.
    return whole.take(TEMPLATE_NOTE_LIMIT - 1).substringBeforeLast('\n').take(TEMPLATE_NOTE_LIMIT - 2) + "\n…"
}

/** 0, 1, 2, 5 as "1–3, 6". */
private fun List<Int>.inRuns(): String {
    val runs = ArrayList<IntRange>()
    for (at in this) if (runs.lastOrNull()?.last == at - 1) runs[runs.lastIndex] = runs.last().first..at else runs += at..at
    return runs.joinToString(", ") { if (it.first == it.last) "${it.first + 1}" else "${it.first + 1}–${it.last + 1}" }
}

/** "3 × 6–8, 2 RIR", or each kind of set on its own: "1 × 5, 2 × 8–10". */
private fun CycleTarget.inWords(rest: Boolean): String {
    val runs = ArrayList<MutableList<SetTarget>>()
    for (set in sets) if (runs.lastOrNull()?.first()?.copy(id = "") == set.copy(id = "")) runs.last() += set else runs += mutableListOf(set)
    return runs.joinToString(", ") { run ->
        val set = run.first()
        val reps = when {
            set.repsMin != null && set.repsMax != null && set.repsMin != set.repsMax -> " × ${set.repsMin}–${set.repsMax}"
            set.repsMin != null && set.repsMax == null -> " × ${set.repsMin}+"
            set.repsMin == null && set.repsMax != null -> " × ≤${set.repsMax}"
            else -> set.repsMin?.let { " × $it" } ?: if (run.size == 1) " set" else " sets"
        }
        "${run.size}$reps" + (set.rir?.let { ", $it RIR" } ?: "") + if (set.kind == SetKind.STANDARD) "" else ", ${set.kind.label}"
    } + restSeconds?.takeIf { rest }?.let { ", $it s rest" }.orEmpty()
}

/** A week has seven days. A longer program first gives up its rest days, and then takes another week. */
private fun TrainingProgram.weeks(days: List<String?>, taken: MutableSet<String>): List<TemplateSplit> {
    if (days.all { it == null }) return emptyList()
    val title = name.trim().take(TITLE_LIMIT).ifBlank { "Split" }
    val chunks = if (days.size <= WEEK) listOf(days) else days.filterNotNull().chunked(WEEK)
    return chunks.mapIndexed { index, chunk ->
        val split = freeId(if (index == 0) id else "$id-${index + 1}") { it !in taken }.also { taken += it }
        TemplateSplit(split, if (index == 0) title else "$title ${index + 1}", chunk + List(WEEK - chunk.size) { null })
    }
}

fun WorkoutCommands.programsAsSplits() = update { it.withProgramsAsSplits() }
