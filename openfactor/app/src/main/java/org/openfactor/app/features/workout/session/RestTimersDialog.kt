package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun RestTimersDialog(
    data: AppData,
    vm: WorkoutViewModel,
    timerSettingsError: Boolean,
    onTimerSettingsError: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rest timers") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                var seconds by rememberSaveable { mutableStateOf(data.preferences.restSeconds.toString()) }
                val duration = seconds.toIntOrNull()
                val durationError = seconds.isNotEmpty() && (duration == null || duration !in 0..1800)
                InputField(
                    seconds,
                    { value ->
                        seconds = value
                        value.toIntOrNull()?.takeIf { it in 0..1800 }?.let { valid -> runPersistenceAction { vm.commands.settings { it.copy(restSeconds = valid) } } }
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text("Rest duration (seconds)") },
                    isError = durationError,
                    supportingText = { Text(if (durationError) "Use 0–1800 seconds" else "Applies to your next completed set") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
                if (!vm.isLarp && !WorkoutNotifications.preciseTimersAllowed(context)) {
                    Text("Android may delay background alerts without precise timer access.", style = MaterialTheme.typography.bodyMedium, color = OF.muted)
                    TextButton({
                        onTimerSettingsError(runCatching { context.startActivity(WorkoutNotifications.preciseTimerSettings(context)) }.isFailure)
                    }) { Text("Precise timer alerts") }
                    if (timerSettingsError) Text("Open Android Settings → Apps → Open Factor → Alarms & reminders.", color = MaterialTheme.colorScheme.error)
                }
                listOf(
                    Triple("Use rest timers", data.preferences.autoRest, { checked: Boolean -> runPersistenceAction { vm.commands.settings { it.copy(autoRest = checked) } } }),
                    Triple("Rest after last warm-up set", data.preferences.restAfterLastWarmupSet, { checked: Boolean -> runPersistenceAction { vm.commands.settings { it.copy(restAfterLastWarmupSet = checked) } } }),
                    Triple("Rest between exercises", data.preferences.restBetweenExercises, { checked: Boolean -> runPersistenceAction { vm.commands.settings { it.copy(restBetweenExercises = checked) } } }),
                    Triple("Advance within supersets", data.preferences.supersetAutoNext, { checked: Boolean -> runPersistenceAction { vm.commands.settings { it.copy(supersetAutoNext = checked) } } }),
                ).forEach { (label, checked, change) ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = { change(it); Unit }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(label, Modifier.weight(1f))
                        Switch(checked, onCheckedChange = null)
                    }
                }
                Text("Rest between sides · ${data.preferences.restBetweenSidesPercent}%")
                Slider(
                    value = data.preferences.restBetweenSidesPercent.toFloat(),
                    onValueChange = { value -> runPersistenceAction { vm.commands.settings { it.copy(restBetweenSidesPercent = value.toInt()) } } },
                    valueRange = 0f..100f,
                    modifier = Modifier.semantics { contentDescription = "Rest between sides percentage" },
                )
                Text("0% skips side rest; 100% uses the full timer. Myo uses 15 seconds between components.", style = MaterialTheme.typography.bodySmall, color = OF.muted)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}
