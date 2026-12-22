package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Imports and saved-date edits need not leave the backing list in chronological order. */
internal fun recentWorkouts(history: List<Workout>): List<Workout> =
    history.distinctBy { it.id }.sortedByDescending { it.startedAt }.take(5)

private const val HomeTemplates = 4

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
    onOpenWorkout: (String) -> Unit,
    onPrograms: () -> Unit,
    onDraft: () -> Unit,
) {
    var delete by remember { mutableStateOf<Routine?>(null) }
    val today = rememberToday()
    val week = remember(data.active, data.history, exercises, today) { data.trainingWeek(exercises, today = today) }
    val catalog = remember(exercises) { exercises.associateBy { it.id } }
    val recent = remember(data.history) { recentWorkouts(data.history) }
    val next = remember(data.history, data.routines, data.templateSplits) { data.upNext() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            PageHeading("Workout", actions = {
                RoundAction(Icons.Rounded.History, "Workout history", onHistory)
            })
        }
        item {
            val active = data.active
            if (active != null) ActiveWorkoutPoster(active, catalog, onResume)
            else if (next != null) UpNextPoster(next, catalog, today) { onRoutine(next.routine) }
            else OpenDayPoster(today, onStart)
        }
        item {
            Column(Modifier.padding(horizontal = 18.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (data.active == null && next != null) QuietAction("Start workout", Icons.Rounded.Add, onStart, Modifier.weight(1f))
                    QuietAction("Programs", Icons.Rounded.CalendarMonth, onPrograms, Modifier.weight(1f))
                }
                if (data.workoutDraft != null && data.active == null)
                    QuietAction("Continue workout draft", Icons.Rounded.Edit, onDraft, Modifier.fillMaxWidth())
            }
        }
        item { TrainingWeekView(week, onHistory, Modifier.padding(top = 12.dp)) }
        item { Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Templates", "Browse", onTemplates) } }
        if (data.routines.isEmpty()) item {
            Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietAction("Browse splits", null, onTemplates, Modifier.weight(1f))
                QuietAction("Create template", null, onNewRoutine, Modifier.weight(1f))
            }
        }
        items(data.routines.take(HomeTemplates), key = { it.id }) { routine ->
            TemplateRow(routine, catalog, data.active == null, { onRoutine(routine) }, onExercise,
                { onEditRoutine(routine) }, { delete = routine }, Modifier.itemMotion(this))
        }
        if (data.routines.isNotEmpty()) item {
            TextButton(onTemplates, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("All templates (${data.routines.size})"); Icon(Icons.Rounded.ChevronRight, null) }
        }
        if (data.history.isNotEmpty()) {
            item { Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Recent workouts", "All", onHistory) } }
            items(recent, key = { "history-${it.id}" }) { workout ->
                Row(
                    Modifier.itemMotion(this).fillMaxWidth().actionRow { onOpenWorkout(workout.id) }.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(workout.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text("${counted(workout.completedWorkingSets(), "set")} · ${workout.volumeKg().displayVolume(data.preferences.pounds)}",
                            color = OF.muted, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"))
                    }
                    Text(relativeDay(workout.localDate(), today), color = OF.muted, style = MaterialTheme.typography.bodySmall)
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
