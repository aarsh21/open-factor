package org.openfactor.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun WorkoutSessionHeader(
    workout: Workout,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onWorkoutSettings: () -> Unit,
    onGymSettings: () -> Unit,
    onFinish: () -> Unit,
    onRename: () -> Unit,
    onNotes: () -> Unit,
    onDiscard: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(OF.background).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(onBack) { Icon(Icons.Rounded.KeyboardArrowDown, "Minimize workout") }
        Column(Modifier.weight(1f)) {
            Text(workout.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val finishPress = remember { MutableInteractionSource() }
        // Always reachable, but only the loudest thing here once there is nothing left to log.
        val ready = remember(workout.exercises) { workout.completedSets() > 0 && workout.upNextExercise(null) == null }
        val scheme = MaterialTheme.colorScheme
        val fill by animateColorAsState(if (ready) scheme.primary else OF.elevated, tween(AppMotion.State), label = "finish surface")
        val ink by animateColorAsState(if (ready) scheme.onPrimary else scheme.onSurface, tween(AppMotion.State), label = "finish label")
        Button(
            { focus.clearFocus(); onFinish() },
            Modifier.pressFeedback(finishPress, enabled = workout.completedSets() > 0),
            enabled = workout.completedSets() > 0,
            contentPadding = PaddingValues(horizontal = 16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink),
            interactionSource = finishPress,
        ) { Text("Finish") }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Workout options") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Workout settings") },
                    onClick = { menu = false; onWorkoutSettings() },
                )
                DropdownMenuItem(
                    text = { Text("Gym settings") },
                    onClick = { menu = false; onGymSettings() },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            if (workout.phase == WorkoutPhase.ACTIVE) "Pause workout" else "Resume workout"
                        )
                    },
                    onClick = {
                        menu = false
                        runPersistenceAction { vm.commands.pauseWorkout(workout.phase == WorkoutPhase.ACTIVE) }
                    },
                )
                DropdownMenuItem(
                    text = { Text("Minimize workout") },
                    onClick = {
                        menu = false
                        onBack()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Finish workout") },
                    enabled = workout.completedSets() > 0,
                    onClick = {
                        menu = false
                        focus.clearFocus()
                        onFinish()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Rename workout") },
                    onClick = {
                        menu = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Workout notes") },
                    onClick = { menu = false; onNotes() },
                )
                DropdownMenuItem(
                    text = { Text("Save as workout template") },
                    // An empty session would save an empty template.
                    enabled = workout.exercises.isNotEmpty(),
                    onClick = {
                        menu = false
                        runPersistenceAction { vm.commands.saveRoutine(workout.name, workout.exercises.map { it.exerciseId }) }
                    },
                )
                DropdownMenuItem(
                    text = { Text("Discard workout") },
                    onClick = {
                        menu = false
                        onDiscard()
                    },
                )
            }
        }
    }
}
