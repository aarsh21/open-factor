package org.openfactor.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
private fun ProgramDayAction(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick,
        Modifier.heightIn(min = 48.dp),
        enabled = enabled,
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = OF.elevated,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        shape = RoundedCornerShape(50),
        content = content,
    )
}

@Composable
internal fun ProgramEditorDayHeader(
    p: TrainingProgram,
    day: ProgramDay,
    gyms: List<GymProfile>,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onSelectDay: (String) -> Unit,
    onRename: () -> Unit,
    onOptions: () -> Unit,
) {
    var gymMenu by remember { mutableStateOf(false) }
    ProgramHeader("Create Program", onBack, onOptions)
    ScrollableTabRow(
        p.days.indexOf(day),
        edgePadding = 0.dp,
        containerColor = OF.top,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        p.days.forEach { d ->
            Tab(d.id == day.id, { onSelectDay(d.id) }, text = { Text(d.name) })
        }
        Tab(
            false,
            {
                runPersistenceAction {
                    val added = ProgramDay()
                    vm.commands.editProgramDraft { it.copy(days = it.days + added) }
                    onSelectDay(added.id)
                }
            },
            text = { Text("Add Day  +") },
        )
    }
    Row(
        Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ProgramDayAction(
            {
                runPersistenceAction {
                    vm.commands.editProgramDraft {
                        it.copy(days = it.days.filterNot { d -> d.id == day.id })
                    }
                }
            },
            enabled = p.days.size > 1,
        ) {
            Icon(Icons.Rounded.RemoveCircleOutline, null)
            Text(" Remove")
        }
        Box {
            ProgramDayAction({ gymMenu = true }, enabled = day.exercises.isNotEmpty()) {
                Icon(Icons.Rounded.Warehouse, null)
                Text(
                    " ${gyms.find { it.id == day.gymId }?.name ?: gyms.firstOrNull()?.name ?: "Gym"}"
                )
            }
            DropdownMenu(gymMenu, { gymMenu = false }) {
                gyms.forEach { g ->
                    DropdownMenuItem(
                        text = { Text(g.name) },
                        onClick = {
                            runPersistenceAction {
                                editProgramDay(vm, day.id) { it.copy(gymId = g.id) }
                                gymMenu = false
                            }
                        },
                    )
                }
            }
        }
        ProgramDayAction(onRename, enabled = day.exercises.isNotEmpty()) {
            Icon(Icons.Rounded.Edit, null)
            Text(" Rename")
        }
        ProgramDayAction(
            {
                runPersistenceAction {
                    vm.commands.editProgramDraft { plan ->
                        val days = plan.days.toMutableList()
                        val index = days.indexOfFirst { it.id == day.id }
                        if (index > 0) {
                            days[index] = days[index - 1]
                            days[index - 1] = day
                        }
                        plan.copy(days = days)
                    }
                }
            },
            enabled = p.days.indexOf(day) > 0,
        ) {
            Text("Move Left")
        }
        ProgramDayAction(
            {
                runPersistenceAction {
                    vm.commands.editProgramDraft { plan ->
                        val days = plan.days.toMutableList()
                        val index = days.indexOfFirst { it.id == day.id }
                        if (index < days.lastIndex) {
                            days[index] = days[index + 1]
                            days[index + 1] = day
                        }
                        plan.copy(days = days)
                    }
                }
            },
            enabled = p.days.indexOf(day) < p.days.lastIndex,
        ) {
            Text("Move Right")
        }
    }
}
