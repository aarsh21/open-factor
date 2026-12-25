package org.openfactor.app

fun WorkoutCommands.saveTemplateNote(routineId: String, exerciseId: String, note: String): String? {
    var error: String? = null
    update { data ->
        try { data.withTemplateNote(routineId, exerciseId, note) }
        catch (failure: IllegalArgumentException) { error = failure.message; data }
    }
    return error
}

fun WorkoutCommands.saveRoutine(name: String, ids: List<String>) = update {
    it.copy(
        routines =
            it.routines + Routine(name = name.trim().ifBlank { "Routine" }, exerciseIds = ids)
    )
}

fun WorkoutCommands.saveRoutine(routine: Routine): String? {
    var error: String? = null
    update { data ->
        try { data.withSavedRoutine(routine, exercises(data)) }
        catch (failure: IllegalArgumentException) { error = failure.message; data }
    }
    return error
}

sealed interface SplitInstallation {
    data class Installed(val id: String) : SplitInstallation
    data class Rejected(val reason: String) : SplitInstallation
}

fun WorkoutCommands.installStarterSplit(presetId: String): String? =
    (installSplit(presetId) as? SplitInstallation.Rejected)?.reason

fun WorkoutCommands.installSplit(presetId: String): SplitInstallation {
    var result: SplitInstallation = SplitInstallation.Rejected("This split has unavailable exercises. Reload the library and try again.")
    update { data ->
        val catalog = exercises(data)
        val preset = starterTemplateSplits(catalog).find { it.id == presetId }
        if (preset == null) data
        else try {
            data.withStarterSplit(preset, catalog).also { result = SplitInstallation.Installed(it.templateSplits.last().id) }
        } catch (failure: IllegalArgumentException) {
            result = SplitInstallation.Rejected(failure.message ?: "Couldn’t add this split.")
            data
        }
    }
    return result
}

/** With the split and the day in it when they chose one: the same template can be another day of the week as well. */
fun WorkoutCommands.startRoutine(routineId: String, splitId: String? = null, day: Int = 0): String? {
    var error: String? = null
    update { data ->
        try { data.withStartedRoutine(routineId, exercises(data), nowMillis(), splitId, day) }
        catch (failure: IllegalArgumentException) { error = failure.message; data }
    }
    return error
}

fun WorkoutCommands.reorderRoutines(ids: List<String>) = update { data ->
    val byId = data.routines.associateBy { it.id }
    if (ids.size != data.routines.size || ids.toSet() != byId.keys) data
    else data.copy(routines = ids.map { byId.getValue(it) })
}

/** What Undo needs to put a template back, in the list and on the days that had it. */
data class RoutineRemoval(val routine: Routine, val index: Int, val splits: List<SplitRemoval>)

fun AppData.canUndoRoutineRemoval(removal: RoutineRemoval): Boolean = routines.none { it.id == removal.routine.id }

/** The days a deleted template had become rest days. A split left without a workout goes with it. */
fun WorkoutCommands.deleteRoutine(id: String): RoutineRemoval? {
    var removal: RoutineRemoval? = null
    update { data ->
        val index = data.routines.indexOfFirst { it.id == id }
        if (index < 0) { removal = null; return@update data }
        removal = RoutineRemoval(data.routines[index], index, data.templateSplits.mapIndexedNotNull { at, split -> SplitRemoval(split, at).takeIf { id in split.days } })
        data.copy(routines = data.routines.filterNot { it.id == id },
            templateSplits = data.templateSplits.map { split -> split.copy(days = split.days.map { day -> day.takeIf { day != id } }) }
                .filter { split -> split.days.any { day -> day != null } })
    }
    return removal
}

/** A day that was given something else in the meantime keeps it. */
fun WorkoutCommands.undoRoutineRemoval(removal: RoutineRemoval): Boolean {
    var restored = false
    update { data ->
        restored = data.canUndoRoutineRemoval(removal)
        if (!restored) return@update data
        val id = removal.routine.id
        val routines = data.routines.toMutableList().apply { add(removal.index.coerceAtMost(size), removal.routine) }
        val splits = data.templateSplits.toMutableList()
        for ((before, at) in removal.splits) {
            val now = splits.indexOfFirst { it.id == before.id }
            if (now >= 0) splits[now] = splits[now].let { split -> split.copy(days = split.days.mapIndexed { day, chosen -> chosen ?: id.takeIf { before.days[day] == id } }) }
            else splits.add(at.coerceAtMost(splits.size), before.copy(days = before.days.map { day -> day?.takeIf { routines.any { it.id == day } } }))
        }
        data.copy(routines = routines, templateSplits = splits)
    }
    return restored
}
