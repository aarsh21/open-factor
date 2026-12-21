package org.openfactor.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter

/** Imports and saved-date edits need not leave the backing list in chronological order. */
internal fun recentWorkouts(history: List<Workout>): List<Workout> =
    history.distinctBy { it.id }.sortedByDescending { it.startedAt }.take(5)

/** Logging is the default destination. Planning and analytics remain one action away. */
@Composable
fun WorkoutHome(
    data: AppData,
    exercises: List<Exercise>,
    onStart: () -> Unit,
    onResume: () -> Unit,
    onExercise: (String) -> Unit,
    onRoutine: (Routine) -> Unit,
    onNewRoutine: () -> Unit,
    onTemplates: () -> Unit,
    onEditRoutine: (Routine) -> Unit,
    onDeleteRoutine: (String) -> Unit,
    onHistory: () -> Unit,
    onPrograms: () -> Unit,
    onDraft: () -> Unit,
) {
    var delete by remember { mutableStateOf<Routine?>(null) }
    val today = rememberToday()
    val week = remember(data.active, data.history, exercises, today) { data.trainingWeek(exercises, today = today) }
    val catalog = remember(exercises) { exercises.associateBy { it.id } }
    val recent = remember(data.history) { recentWorkouts(data.history) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            PageHeading("Workout", actions = {
                RoundAction(Icons.Rounded.History, "Workout history", onHistory)
            })
        }
        item {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val active = data.active
                if (active != null) {
                    // The session in flight is the one thing on this page that is live; it gets the one panel.
                    Column(
                        Modifier.fillMaxWidth().clip(OF.shape).background(OF.card).hairline().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Eyebrow("IN PROGRESS", color = OF.accent)
                            Text(active.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        PrimaryAction("Resume workout", onResume, icon = Icons.Rounded.PlayArrow)
                    }
                } else {
                    PrimaryAction("Start workout", onStart, icon = Icons.Rounded.Add)
                }
                if (data.workoutDraft != null && active == null) OutlinedButton(
                    onDraft, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(0.5.dp, OF.line),
                ) {
                    Text("Continue workout draft")
                }
                Row(
                    Modifier.fillMaxWidth().clip(OF.shape).background(OF.card).hairline()
                        .actionRow(onClick = onPrograms)
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(22.dp), tint = OF.muted)
                    Text("Programs", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
                }
                WeeklyWorkoutCard(week, onHistory)
                SectionTitle("Templates", "Browse", onTemplates)
            }
        }
        if (data.routines.isEmpty()) item {
            Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onTemplates, Modifier.weight(1f).heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.5.dp, OF.line)) { Text("Browse splits") }
                OutlinedButton(onNewRoutine, Modifier.weight(1f).heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.5.dp, OF.line)) { Text("Create template") }
            }
        }
        items(data.routines.take(3), key = { it.id }) { routine ->
            var menu by remember { mutableStateOf(false) }
            Surface(Modifier.itemMotion(this).padding(horizontal = 18.dp).fillMaxWidth(), shape = OF.shape, color = OF.top,
                border = BorderStroke(0.5.dp, OF.line)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(routine.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Manage ${routine.name}") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Edit template") }, { menu = false; onEditRoutine(routine) })
                                DropdownMenuItem({ Text("Delete template") }, { menu = false; delete = routine })
                            }
                        }
                    }
                    val entries = routine.exerciseIds.mapNotNull(catalog::get)
                    var expanded by rememberSaveable(routine.id) { mutableStateOf(false) }
                    Column {
                        (if (expanded) entries else entries.take(4)).forEach { exercise ->
                            Row(
                                Modifier.fillMaxWidth().actionRow { onExercise(exercise.id) }.heightIn(min = 52.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ExerciseImage(exercise, Modifier.size(40.dp))
                                Text(exercise.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (entries.size > 4) {
                        TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
                            val extra = entries.size - 4
                            Text(if (expanded) "See less" else "See more (+$extra ${if (extra == 1) "exercise" else "exercises"})")
                            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                        }
                    }
                    PrimaryAction("Start ${routine.name}", { onRoutine(routine) }, enabled = data.active == null)
                }
            }
        }
        if (data.routines.isNotEmpty()) item {
            TextButton(onTemplates, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("All templates (${data.routines.size})"); Icon(Icons.Rounded.ChevronRight, null) }
        }
        if (data.history.isNotEmpty()) {
            item { Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Recent workouts", "All", onHistory) } }
            items(recent, key = { "history-${it.id}" }) { workout ->
                Row(
                    Modifier.itemMotion(this).fillMaxWidth().actionRow(onClick = onHistory).padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = OF.complete)
                    Text(workout.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(workout.localDate().format(DateTimeFormatter.ofPattern("d MMM")), color = OF.muted,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
                    Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
                }
            }
        }
    }
    delete?.let { routine ->
        ConfirmDialog("Delete ${routine.name}?", "Your saved workouts stay in History.", "Delete", { delete = null }, {
            onDeleteRoutine(routine.id)
            delete = null
        })
    }
}
