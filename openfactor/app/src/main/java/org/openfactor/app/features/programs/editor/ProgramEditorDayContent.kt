package org.openfactor.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.ProgramEditorDayContent(
    p: TrainingProgram,
    day: ProgramDay,
    exercises: List<Exercise>,
    vm: WorkoutViewModel,
    onPick: (String) -> Unit,
    onSelectTarget: (String) -> Unit,
    onSelectDeload: (String) -> Unit,
) {
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = 24.dp)) {
        if (day.exercises.isEmpty()) {
            item { EmptyContent("Rest day", "Nothing to do but recover. Add an exercise to make it a training day.", "Add exercises", { onPick(day.id) }) }
            return@LazyColumn
        }
        item { DayWorkload(p, day, exercises) }
        items(day.exercises, key = { it.id }) { planned ->
            val e = exercises.find { it.id == planned.exerciseId }
            Column(Modifier.itemMotion(this)) {
                PlannedRow(p, day, planned, e, vm) { onSelectTarget(planned.id) }
                p.deloadPlacement?.let { placement ->
                    if (planned.targetForDeload(placement, e) != null) TextButton({ onSelectDeload(planned.id) }) {
                        Text("Deload · ${if (placement in planned.deloadTargets) "Custom targets" else "Derived targets"}")
                    } else Text("Deload unavailable: exercise metric information is missing.", color = OF.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item { QuietAction("Add exercises", Icons.Rounded.Add, { onPick(day.id) }, Modifier.padding(top = 14.dp).fillMaxWidth()) }
    }
}

/** Sets for each muscle, for this day or the whole cycle, so a gap shows before the program is used. */
@Composable
private fun DayWorkload(p: TrainingProgram, day: ProgramDay, exercises: List<Exercise>) {
    var whole by rememberSaveable { mutableStateOf(false) }
    val sets = (if (whole) p.days.flatMap { it.exercises } else day.exercises).flatMap { planned ->
        val target = planned.cycles.first()
        if (target.skip) emptyList() else exercises.find { it.id == planned.exerciseId }?.muscles.orEmpty().map { it to target.sets.size }
    }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.entries.sortedByDescending { it.value }
    Column(Modifier.padding(top = 10.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (p.days.size > 1) SegmentedChoice(listOf(false to "This day", true to "Whole ${p.cycleUnit.singular.lowercase()}"), whole, { whole = it }, Modifier.fillMaxWidth())
        Row(Modifier.bleed().horizontalScroll(rememberScrollState()).padding(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            sets.forEach { (muscle, count) -> Figure("$count", muscle) }
        }
    }
}

/** The whole row opens the targets; moving and removing wait in the menu. */
@Composable
private fun PlannedRow(p: TrainingProgram, day: ProgramDay, planned: PlannedExercise, e: Exercise?, vm: WorkoutViewModel, onTargets: () -> Unit) {
    var menu by remember(planned.id) { mutableStateOf(false) }
    val index = day.exercises.indexOf(planned)
    fun edit(change: (List<PlannedExercise>) -> List<PlannedExercise>) {
        menu = false
        runPersistenceAction { editProgramDay(vm, day.id) { it.copy(exercises = change(it.exercises)) } }
    }
    fun move(by: Int) = edit { list -> list.toMutableList().apply { add(index + by, removeAt(index)) } }
    OpenRows(Modifier.actionRow(onClick = onTargets), inset = Gutter) {
        Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (e != null) ExerciseImage(e, Modifier.size(56.dp))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(e?.title ?: "Exercise", style = MaterialTheme.typography.titleMedium)
                Text(planned.summary(p), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Exercise options for ${e?.name ?: "exercise"}", tint = OF.muted) }
                DropdownMenu(menu, { menu = false }) {
                    if (index > 0) DropdownMenuItem({ Text("Move up") }, { move(-1) })
                    if (index < day.exercises.lastIndex) DropdownMenuItem({ Text("Move down") }, { move(1) })
                    DropdownMenuItem({ Text("Remove exercise") }, { edit { list -> list.filterNot { it.id == planned.id } } })
                }
            }
        }
    }
}

private fun PlannedExercise.summary(p: TrainingProgram): String {
    val first = cycles.first()
    val differs = cycles.map { it.copy(sets = it.sets.map { s -> s.copy(id = "") }) }.distinct().size > 1
    return (if (first.skip) "Skipped" else "${first.sets.size} ${if (first.sets.size == 1) "set" else "sets"}") +
        if (differs) " · changes by ${p.cycleUnit.singular.lowercase()}" else ""
}
