package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal sealed interface BackupTask {
    data object Idle : BackupTask
    data object Picking : BackupTask
    data object Reading : BackupTask
    data class Confirm(val prepared: PreparedPhotoBackup) : BackupTask
    data object Restoring : BackupTask
}

@Composable
internal fun BusyDialog(title: String, text: String) {
    AlertDialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(32.dp))
                Text(text)
            }
        },
        confirmButton = {},
    )
}

@Composable
internal fun RestTimerDialog(p: Preferences, vm: WorkoutViewModel, onDismiss: () -> Unit) {
    var seconds by rememberSavedText { p.restSeconds.toString() }
    var automatic by rememberSaveable { mutableStateOf(p.autoRest) }
    val validSeconds = seconds.toIntOrNull()?.let { it in 0..1800 } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rest timer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                InputField(
                    seconds,
                    { seconds = it },
                    label = { Text("Seconds (0–1800)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                PreferenceSwitch("Start after completing a set", "", automatic) { automatic = it }
            }
        },
        confirmButton = {
            TextButton(
                {
                    runPersistenceAction {
                        vm.commands.settings {
                            it.copy(
                                restSeconds = seconds.toInt().coerceIn(0, 1800),
                                autoRest = automatic,
                            )
                        }
                        onDismiss()
                    }
                },
                enabled = validSeconds,
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun VideoStreamingSettings(p: Preferences, vm: WorkoutViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exercise videos") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Downloaded and bundled videos always play automatically. Choose when other videos may stream.",
                    color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    VideoStreaming.entries.forEach { option ->
                        PreferenceChoice(option.label, p.videoStreaming == option, option.description) {
                            runPersistenceAction { vm.commands.settings { it.copy(videoStreaming = option) } }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

@Composable
fun WorkoutSettings(p: Preferences, vm: WorkoutViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Workout settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PreferenceSwitch("Rate effort after exercise", "Ask for reps left after all sets are logged", p.rateEffortAfterExercise) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(rateEffortAfterExercise = checked) } }
                }
                if (p.rateEffortAfterExercise) Column(Modifier.selectableGroup()) {
                    EffortPromptTiming.entries.forEach { timing ->
                        PreferenceChoice(timing.label, p.effortPromptTiming == timing) { runPersistenceAction { vm.commands.settings { it.copy(effortPromptTiming = timing) } } }
                    }
                }
                PreferenceSwitch("Advance after exercise", "Move to unfinished exercises after the last set", p.exerciseAutoNext) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(exerciseAutoNext = checked) } }
                }
                PreferenceSwitch("Keep screen on", "Keep the screen on while the workout logger is visible", p.keepAlive) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(keepAlive = checked) } }
                }
                PreferenceSwitch("Workout timer", "Show elapsed time during workout sessions", p.showWorkoutTimer) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(showWorkoutTimer = checked) } }
                }
                PreferenceSwitch("Workout keypad", "Enter set values with the in-app keypad instead of the system keyboard", p.workoutKeypad) { checked ->
                    runPersistenceAction { vm.commands.settings { it.copy(workoutKeypad = checked) } }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

@Composable
internal fun AboutInfoDialog(onDismiss: () -> Unit) = InfoDialog(
    "Open Factor",
    "Open Factor ${BuildConfig.VERSION_NAME}\n\nWorkouts, progress photos and preferences stay on this device. Exercise demonstrations can stream over HTTPS and use a local cache. Health Connect is optional.\n\nBack up your data before uninstalling or clearing app storage.",
    onDismiss,
)

@Composable
internal fun LicensesInfoDialog(onDismiss: () -> Unit) = InfoDialog(
    "Licenses & attribution",
    "Application code: MIT License.\n\nExercise demonstration videos: thank you to Jeff Nippard. AndroidX, Kotlin and Material icons are used under their respective open source licenses.\n\nLocally imported reference content retains its original ownership and is not relicensed by this application. See the repository's asset provenance records.",
    onDismiss,
)
