package org.openfactor.app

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
        Modifier.fillMaxWidth().background(OF.top).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(onBack) { Icon(Icons.Rounded.KeyboardArrowDown, "Minimize workout") }
        Column(Modifier.weight(1f)) {
            Text(workout.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val finishPress = remember { MutableInteractionSource() }
        Button(
            { focus.clearFocus(); onFinish() },
            Modifier.pressFeedback(finishPress, enabled = workout.completedSets() > 0),
            enabled = workout.completedSets() > 0,
            contentPadding = PaddingValues(horizontal = 16.dp),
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
                            if (workout.pausedAt == null) "Pause Workout" else "Resume Workout"
                        )
                    },
                    onClick = {
                        menu = false
                        runPersistenceAction { vm.commands.pauseWorkout(workout.pausedAt == null) }
                    },
                )
                DropdownMenuItem(
                    text = { Text("Minimize Workout") },
                    onClick = {
                        menu = false
                        onBack()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Finish Workout") },
                    enabled = workout.completedSets() > 0,
                    onClick = {
                        menu = false
                        focus.clearFocus()
                        onFinish()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Rename Workout") },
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
                    text = { Text("Save as Workout Template") },
                    // An empty session would save an empty template.
                    enabled = workout.exercises.isNotEmpty(),
                    onClick = {
                        menu = false
                        runPersistenceAction { vm.commands.saveRoutine(workout.name, workout.exercises.map { it.exerciseId }) }
                    },
                )
                DropdownMenuItem(
                    text = { Text("Discard Workout") },
                    onClick = {
                        menu = false
                        onDiscard()
                    },
                )
            }
        }
    }
}
