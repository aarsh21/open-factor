package org.openfactor.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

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
    var openMenu by remember(day.id) { mutableStateOf(DayMenu.NONE) }
    val at = p.days.indexOf(day)
    fun edit(change: (TrainingProgram) -> TrainingProgram) { openMenu = DayMenu.NONE; runPersistenceAction { vm.commands.editProgramDraft(change) } }
    fun move(by: Int) = edit { plan -> plan.copy(days = plan.days.toMutableList().apply { add(at + by, removeAt(at)) }) }
    PageHeading(p.name.ifBlank { "New program" }, onBack) { IconButton(onOptions) { Icon(Icons.Rounded.Tune, "Program settings") } }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        p.days.forEach { d -> ChoiceChip(d.id == day.id, { onSelectDay(d.id) }, { Text(d.name) }) }
        TextButton({
            runPersistenceAction {
                val added = ProgramDay()
                vm.commands.editProgramDraft { it.copy(days = it.days + added) }
                onSelectDay(added.id)
            }
        }) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text(" Add day")
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // A rest day says so in its own words below.
        Text(if (day.exercises.isEmpty()) "" else day.name, Modifier.weight(1f).semantics { heading() }, style = SectionStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Nothing to train with on a rest day, so no gym to choose.
        if (day.exercises.isNotEmpty()) Box {
            TextButton({ openMenu = DayMenu.GYM }) {
                Icon(Icons.Rounded.Warehouse, null, Modifier.size(18.dp), tint = OF.muted)
                Text(" ${gyms.find { it.id == day.gymId }?.name ?: gyms.firstOrNull()?.name ?: "Gym"}", color = OF.muted)
            }
            DropdownMenu(openMenu == DayMenu.GYM, { openMenu = DayMenu.NONE }) {
                gyms.forEach { g ->
                    DropdownMenuItem({ Text(g.name) }, { openMenu = DayMenu.NONE; runPersistenceAction { editProgramDay(vm, day.id) { it.copy(gymId = g.id) } } })
                }
            }
        }
        val menu = day.exercises.isNotEmpty() || p.days.size > 1
        if (menu) Box {
            IconButton({ openMenu = DayMenu.DAY }) { Icon(Icons.Rounded.MoreVert, "Change ${day.name}") }
            DropdownMenu(openMenu == DayMenu.DAY, { openMenu = DayMenu.NONE }) {
                if (day.exercises.isNotEmpty()) DropdownMenuItem({ Text("Rename day") }, { openMenu = DayMenu.NONE; onRename() })
                if (at > 0) DropdownMenuItem({ Text("Move earlier") }, { move(-1) })
                if (at < p.days.lastIndex) DropdownMenuItem({ Text("Move later") }, { move(1) })
                if (p.days.size > 1) DropdownMenuItem({ Text("Remove day") }, { edit { plan -> plan.copy(days = plan.days.filterNot { it.id == day.id }) } })
            }
        }
    }
}

private enum class DayMenu { NONE, GYM, DAY }
