package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun SupersetDialog(workout: Workout, currentId: String, catalog: List<Exercise>, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) {
    var selected by rememberSaveable(currentId) { mutableStateOf(setOf(currentId)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create superset") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Choose at least two exercises. Existing group memberships for these exercises will be replaced.")
            workout.exercises.forEach { exercise ->
                Row(Modifier.fillMaxWidth().toggleable(exercise.id in selected, role = Role.Checkbox) {
                    selected = if (it) selected + exercise.id else selected - exercise.id
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(exercise.id in selected, null)
                    Text(catalog.find { it.id == exercise.exerciseId }?.title ?: "Exercise", Modifier.weight(1f))
                }
            }
        } },
        confirmButton = { TextButton({ runPersistenceAction { onSave(selected) } }, enabled = selected.size >= 2) { Text("Create") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun SessionNotesDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var notes by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(title) }, minLines = 3) },
        confirmButton = { TextButton({ runPersistenceAction { onSave(notes) } }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private val TargetTextSaver = androidx.compose.runtime.saveable.Saver<Map<String, List<String>>, java.util.ArrayList<String>>(
    save = { map -> map.flatMapTo(java.util.ArrayList()) { (id, fields) -> listOf(id) + fields } },
    restore = { flat -> flat.chunked(4).associate { it[0] to it.drop(1) } },
)

@Composable
internal fun WorkoutTargetsDialog(
    exercise: SessionExercise,
    maxRir: Int,
    onDismiss: () -> Unit,
    onSave: (Map<String, WorkingSetTarget>, Int?) -> Unit,
) {
    val sets = remember { exercise.logicalSets().map { it.root }.filterNot { it.warmup } }
    // Typed targets survive rotation: saved as set id -> [min, max, RIR] text.
    var values by rememberSaveable(exercise.id, stateSaver = TargetTextSaver) {
        mutableStateOf(sets.associate { it.id to listOf(
            it.targetRepsMin?.toString().orEmpty(),
            it.targetRepsMax?.toString().orEmpty(),
            it.targetRir?.toString().orEmpty(),
        ) })
    }
    var rest by rememberSaveable(exercise.id) { mutableStateOf(exercise.restSeconds?.toString().orEmpty()) }
    val parsed = values.mapValues { (_, fields) ->
        WorkingSetTarget(fields[0].toIntOrNull(), fields[1].toIntOrNull(), fields[2].toIntOrNull())
    }
    val valid = values.values.all { fields ->
        fields.all { it.isBlank() || it.toIntOrNull() != null }
    } && parsed.values.all { it.isValid(maxRir) } &&
        (rest.isBlank() || rest.toIntOrNull()?.let { it in 0..1800 } == true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Workout Targets") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Today's targets apply only to this workout. Set minimum/maximum reps and RIR, or leave fields blank for no target.")
                sets.forEachIndexed { index, set ->
                    Text("Working set ${index + 1}", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Reps Min" to "Min", "Reps Max" to "Max", "RIR" to "RIR").forEachIndexed { field, (description, label) ->
                            OutlinedTextField(
                                values[set.id]?.get(field).orEmpty(),
                                { text ->
                                    values = values + (set.id to (values[set.id] ?: listOf("", "", "")).toMutableList().apply { this[field] = text })
                                },
                                Modifier.weight(1f).semantics {
                                    contentDescription = "Set ${index + 1} $description target"
                                },
                                label = { Text(label) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    rest, { rest = it }, Modifier.fillMaxWidth(),
                    label = { Text("Set Rest Timers (seconds)") },
                    supportingText = { Text("0–1800; blank uses workout settings") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                if (!valid) Text("Use positive ordered rep bounds, RIR 0–$maxRir and rest 0–1800.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({ runPersistenceAction { onSave(parsed, rest.toIntOrNull()) } }, enabled = valid) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
