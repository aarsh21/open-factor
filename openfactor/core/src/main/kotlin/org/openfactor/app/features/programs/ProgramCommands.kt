package org.openfactor.app

fun WorkoutCommands.editProgramDraft(block: (TrainingProgram) -> TrainingProgram) = update { d ->
    d.copy(programDraft = d.programDraft?.let(block))
}

fun WorkoutCommands.beginProgram(program: TrainingProgram) = update { it.copy(programDraft = program) }

fun WorkoutCommands.discardProgramDraft() = update { it.copy(programDraft = null) }

fun WorkoutCommands.saveProgram(activate: Boolean) = update { d ->
    val p = d.programDraft ?: return@update d
    if (p.name.isBlank()) return@update d
    d.copy(
        programs = d.programs.filterNot { it.id == p.id } + p,
        programDraft = null,
        activeProgramId = if (activate) p.id else d.activeProgramId,
    )
}

fun WorkoutCommands.activateProgram(id: String?) = update { d ->
    if (id == null || d.programs.any { it.id == id }) d.copy(activeProgramId = id) else d
}

fun WorkoutCommands.deleteProgram(id: String) = update { d ->
    d.copy(
        programs = d.programs.filterNot { it.id == id },
        activeProgramId = d.activeProgramId?.takeUnless { it == id },
        programDraft = d.programDraft?.takeUnless { it.id == id },
    )
}

fun WorkoutCommands.startProgramDay(programId: String, dayId: String, cycle: Int): Boolean {
    var started = false
    update { data ->
        if (data.active != null) data
        else {
            val workout = data.programs.find { it.id == programId }
                ?.toWorkout(dayId, cycle, nowMillis(), data.exerciseDefaults, exercises(data))
            if (workout == null) data else data.copy(active = workout).also { started = true }
        }
    }
    return started
}
