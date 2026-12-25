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

fun WorkoutCommands.startRoutine(routineId: String): String? {
    var error: String? = null
    update { data ->
        try { data.withStartedRoutine(routineId, exercises(data), nowMillis()) }
        catch (failure: IllegalArgumentException) { error = failure.message; data }
    }
    return error
}

fun WorkoutCommands.reorderRoutines(ids: List<String>) = update { data ->
    val byId = data.routines.associateBy { it.id }
    if (ids.size != data.routines.size || ids.toSet() != byId.keys) data
    else data.copy(routines = ids.map { byId.getValue(it) })
}

/** The days a deleted template had become rest days. A split left without a workout goes with it. */
fun WorkoutCommands.deleteRoutine(id: String) = update {
    it.copy(routines = it.routines.filterNot { r -> r.id == id },
        templateSplits = it.templateSplits.map { split -> split.copy(days = split.days.map { day -> day.takeIf { day != id } }) }
            .filter { split -> split.days.any { day -> day != null } })
}
