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
    var panel by rememberSaveable(day.id) { mutableStateOf<ProgramPanel>(ProgramPanel.None) }
    Column(Modifier.fillMaxSize().background(OF.background)) {
        ProgramEditorDayHeader(
            p,
            day,
            data.gyms,
            vm,
            onBack,
            onSelectDay,
            onRename = { panel = ProgramPanel.Rename },
            onOptions = { panel = ProgramPanel.Options },
        )
        ProgramEditorDayContent(
            p,
            day,
            exercises,
            vm,
            onPick,
            onSelectTarget = { panel = ProgramPanel.Target(it) },
            onSelectDeload = { panel = ProgramPanel.Deload(it) },
        )
        ProgramEditorSaveActions(p, vm, onSaved)
    }
    if (panel == ProgramPanel.Rename)
        NameDialog("Rename day", day.name, { panel = ProgramPanel.None }) { name ->
            runPersistenceAction {
                editProgramDay(vm, day.id) { it.copy(name = name) }
                panel = ProgramPanel.None
            }
        }
    if (panel == ProgramPanel.Options)
        ProgramOptions(p, { panel = ProgramPanel.None }) { changed ->
            runPersistenceAction {
                vm.commands.editProgramDraft { changed }
                panel = ProgramPanel.None
            }
        }
    day.exercises
        .find { it.id == (panel as? ProgramPanel.Target)?.id }
        ?.let { planned ->
            ProgramTargets(
                planned,
                exercises.find { it.id == planned.exerciseId }?.title ?: "Exercise",
                p.cycleUnit,
                { panel = ProgramPanel.None },
            ) { targets, scope ->
                runPersistenceAction {
                    vm.commands.editProgramDraft { current ->
                        current.withTargets(day.id, planned.id, targets, scope, exercises)
                    }
                    panel = ProgramPanel.None
                }
            }
        }
    p.deloadPlacement?.let { placement ->
        day.exercises.find { it.id == (panel as? ProgramPanel.Deload)?.id }?.let { planned ->
            val exercise = exercises.find { it.id == planned.exerciseId }
            planned.targetForDeload(placement, exercise)?.let { target ->
                ProgramTargets(
                    planned.copy(cycles = listOf(target)),
                    exercise?.title ?: "Exercise",
                    p.cycleUnit,
                    { panel = ProgramPanel.None },
                    deload = placement,
                    onReset = if (placement !in planned.deloadTargets) null else ({
                        runPersistenceAction {
                            editProgramDay(vm, day.id) { d -> d.copy(exercises = d.exercises.map {
                                if (it.id == planned.id) it.copy(deloadTargets = it.deloadTargets - placement) else it
                            }) }
                            panel = ProgramPanel.None
                        }
                    }),
                ) { changed, _ ->
                    runPersistenceAction {
                        changed[0]?.let { override ->
                            editProgramDay(vm, day.id) { d -> d.copy(exercises = d.exercises.map {
                                if (it.id == planned.id) it.copy(deloadTargets = it.deloadTargets + (placement to override)) else it
                            }) }
                        }
                        panel = ProgramPanel.None
                    }
                }
            }
        }
    }
}

private sealed interface ProgramPanel : java.io.Serializable {
    data object None : ProgramPanel
    data object Rename : ProgramPanel
    data object Options : ProgramPanel
    data class Target(val id: String) : ProgramPanel
    data class Deload(val id: String) : ProgramPanel
}
