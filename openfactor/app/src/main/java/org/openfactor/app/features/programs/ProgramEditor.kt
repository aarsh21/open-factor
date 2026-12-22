package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
fun ProgramEditor(
    data: AppData,
    selectedDayId: String,
    onSelectDay: (String) -> Unit,
    exercises: List<Exercise>,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
    onSaved: () -> Unit,
) {
    val p = data.programDraft ?: return
    val day = p.days.find { it.id == selectedDayId } ?: p.days.first()
    var rename by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    var deloadTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(OF.background)) {
        ProgramEditorDayHeader(
            p,
            day,
            data.gyms,
            vm,
            onBack,
            onSelectDay,
            onRename = { rename = true },
            onOptions = { options = true },
        )
        ProgramEditorDayContent(
            p,
            day,
            exercises,
            vm,
            onPick,
            onSelectTarget = { targetId = it },
            onSelectDeload = { deloadTargetId = it },
        )
        ProgramEditorSaveActions(p, vm, onSaved)
    }
    if (rename)
        NameDialog("Rename day", day.name, { rename = false }) { name ->
            runPersistenceAction {
                editProgramDay(vm, day.id) { it.copy(name = name) }
                rename = false
            }
        }
    if (options)
        ProgramOptions(p, { options = false }) { changed ->
            runPersistenceAction {
                vm.commands.editProgramDraft { changed }
                options = false
            }
        }
    day.exercises
        .find { it.id == targetId }
        ?.let { planned ->
            ProgramTargets(
                planned,
                exercises.find { it.id == planned.exerciseId }?.title ?: "Exercise",
                p.cycleUnit,
                { targetId = null },
            ) { targets, scope ->
                runPersistenceAction {
                    vm.commands.editProgramDraft { current ->
                        current.withTargets(day.id, planned.id, targets, scope, exercises)
                    }
                    targetId = null
                }
            }
        }
    p.deloadPlacement?.let { placement ->
        day.exercises.find { it.id == deloadTargetId }?.let { planned ->
            val exercise = exercises.find { it.id == planned.exerciseId }
            planned.targetForDeload(placement, exercise)?.let { target ->
                ProgramTargets(
                    planned.copy(cycles = listOf(target)),
                    exercise?.title ?: "Exercise",
                    p.cycleUnit,
                    { deloadTargetId = null },
                    deload = placement,
                    onReset = if (placement !in planned.deloadTargets) null else ({
                        runPersistenceAction {
                            editProgramDay(vm, day.id) { d -> d.copy(exercises = d.exercises.map {
                                if (it.id == planned.id) it.copy(deloadTargets = it.deloadTargets - placement) else it
                            }) }
                            deloadTargetId = null
                        }
                    }),
                ) { changed, _ ->
                    runPersistenceAction {
                        changed[0]?.let { override ->
                            editProgramDay(vm, day.id) { d -> d.copy(exercises = d.exercises.map {
                                if (it.id == planned.id) it.copy(deloadTargets = it.deloadTargets + (placement to override)) else it
                            }) }
                        }
                        deloadTargetId = null
                    }
                }
            }
        }
    }
}
