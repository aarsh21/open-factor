package org.openfactor.app

internal fun editProgramDay(vm: WorkoutViewModel, dayId: String, block: (ProgramDay) -> ProgramDay) {
    vm.commands.editProgramDraft { plan ->
        plan.copy(days = plan.days.map { if (it.id == dayId) block(it) else it })
    }
}
