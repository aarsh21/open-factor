package org.openfactor.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    var cycleMuscles by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.weight(1f),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (day.exercises.isEmpty())
            item {
                Text("Rest Day", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = OF.shape,
                    color = OF.top,
                    border = BorderStroke(1.dp, OF.line),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.BeachAccess,
                            null,
                            Modifier.size(44.dp),
                            tint = OF.line,
                        )
                        Text(
                            "You can convert the rest day into a workout day by adding exercises below",
                            Modifier.padding(start = 16.dp),
                            color = OF.muted,
                        )
                    }
                }
            }
        if (day.exercises.isNotEmpty())
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Target Muscles",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(OF.background)
                            .padding(3.dp)
                            .selectableGroup()
                    ) {
                        listOf("Day", p.cycleUnit.singular).forEachIndexed { index, label ->
                            val selected = cycleMuscles == (index == 1)
                            Box(
                                Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                                    )
                                    .selectable(
                                        selected,
                                        role = Role.Tab,
                                        onClick = { cycleMuscles = index == 1 },
                                    )
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                val included =
                    if (cycleMuscles) p.days.flatMap { it.exercises } else day.exercises
                val groups =
                    included
                        .flatMap { planned ->
                            val target = planned.cycles.first()
                            if (target.skip) emptyList()
                            else
                                exercises
                                    .find { it.id == planned.exerciseId }
                                    ?.muscles
                                    .orEmpty()
                                    .map { it to target.sets.size }
                        }
                        .groupBy({ it.first }, { it.second })
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    groups.forEach { (muscle, counts) ->
                        Surface(
                            shape = OF.shape,
                            color = OF.top,
                            border = BorderStroke(1.dp, OF.line),
                        ) {
                            Row(
                                Modifier.width(210.dp).padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MuscleImage(muscle, Modifier.size(72.dp))
                                Column(Modifier.padding(start = 10.dp)) {
                                    Text(muscle)
                                    Text(
                                        "${counts.size} exercise${if (counts.size == 1) "" else "s"}",
                                        color = OF.muted,
                                        fontSize = 12.sp,
                                    )
                                    Text(
                                        "${counts.sum()} set${if (counts.sum() == 1) "" else "s"}",
                                        color = OF.muted,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${day.exercises.size} ${if (day.exercises.size == 1) "Exercise" else "Exercises"}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton({ onPick(day.id) }) {
                    Text("Add Exercises", textDecoration = TextDecoration.Underline)
                }
            }
        }
        items(day.exercises, key = { it.id }) { planned ->
            val e = exercises.find { it.id == planned.exerciseId }
            var exerciseMenu by remember(planned.id) { mutableStateOf(false) }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (e != null) ExerciseImage(e, Modifier.size(56.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            e?.title ?: "Exercise",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            (e?.muscles.orEmpty() + e?.secondary.orEmpty())
                                .distinct()
                                .forEach { muscle ->
                                    val primary = muscle in e?.muscles.orEmpty()
                                    Surface(
                                        color = if (primary) OF.elevated else Color.Transparent,
                                        shape = RoundedCornerShape(3.dp),
                                        border =
                                            if (primary) null else BorderStroke(1.dp, OF.line),
                                    ) {
                                        Text(
                                            muscle,
                                            Modifier.padding(
                                                horizontal = 5.dp,
                                                vertical = 2.dp,
                                            ),
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                        }
                    }
                    Box {
                        IconButton({ exerciseMenu = true }) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                "Exercise options for ${e?.name ?: "exercise"}",
                            )
                        }
                        DropdownMenu(exerciseMenu, { exerciseMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Remove Exercise") },
                                onClick = {
                                    runPersistenceAction {
                                        editProgramDay(vm, day.id) {
                                            it.copy(
                                                exercises =
                                                    it.exercises.filterNot { item ->
                                                        item.id == planned.id
                                                    }
                                            )
                                        }
                                        exerciseMenu = false
                                    }
                                },
                            )
                            listOf(-1 to "Move Up", 1 to "Move Down").forEach { (delta, label)
                                ->
                                val index = day.exercises.indexOf(planned)
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    enabled = index + delta in day.exercises.indices,
                                    onClick = {
                                        runPersistenceAction {
                                            editProgramDay(vm, day.id) { d ->
                                                val list = d.exercises.toMutableList()
                                                val item = list.removeAt(index)
                                                list.add(index + delta, item)
                                                d.copy(exercises = list)
                                            }
                                            exerciseMenu = false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Surface(
                    onClick = { onSelectTarget(planned.id) },
                    color = OF.top,
                    shape = OF.shape,
                    border = BorderStroke(1.dp, OF.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("${p.cycleCount} ${p.cycleUnit.plural}")
                        val first = planned.cycles.first()
                        Text(
                            if (first.skip) "Skipped"
                            else
                                "${first.sets.size} Standard ${if (first.sets.size == 1) "Set" else "Sets"}",
                            color = OF.muted,
                        )
                        if (
                            planned.cycles
                                .map { it.copy(sets = it.sets.map { s -> s.copy(id = "") }) }
                                .distinct()
                                .size > 1
                        )
                            Text(
                                "${p.cycleUnit.singular}-specific targets",
                                color = OF.muted,
                                fontSize = 12.sp,
                            )
                    }
                }
                p.deloadPlacement?.let { placement ->
                    val target = planned.targetForDeload(placement, e)
                    TextButton(
                        { onSelectDeload(planned.id) },
                        enabled = target != null,
                    ) {
                        Text("Deload · ${if (placement in planned.deloadTargets) "Custom targets" else "Derived targets"}")
                    }
                    if (target == null) Text(
                        "Deload unavailable: exercise metric information is missing.",
                        color = OF.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
