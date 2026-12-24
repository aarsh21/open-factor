package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun ExerciseSettingsScreen(
    exercise: Exercise,
    defaults: ExerciseDefaults,
    workoutRestSeconds: Int,
    onBack: () -> Unit,
    onSave: (ExerciseDefaults) -> Unit,
    info: @Composable (onClose: () -> Unit) -> Unit,
    onDuplicate: () -> Unit,
    onArchive: (Boolean) -> Unit,
) {
    var editor by rememberSaveable(exercise.id, exercise.archived) { mutableStateOf(DefaultEditor.CLOSED) }
    Column(Modifier.fillMaxSize()) {
        PageHeading(exercise.title, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            SectionTitle("General")
            OpenRows {
                Column {
                    if (!exercise.archived) {
                        ListItem(
                            headlineContent = { Text("Info") },
                            supportingContent = { Text("Instructions, details and history") },
                            leadingContent = { Icon(Icons.Rounded.Info, null) },
                            trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
                            modifier = Modifier.clickable { editor = DefaultEditor.INFO },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                        ListItem(
                            headlineContent = { Text("Exercise note") },
                            supportingContent = { Text(defaults.note.ifBlank { "Display a note every time you work out with this exercise." }) },
                            leadingContent = { Icon(Icons.Rounded.EditNote, null) },
                            trailingContent = { Text(if (defaults.note.isBlank()) "Add" else "Edit", color = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.clickable { editor = DefaultEditor.NOTE },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                        ListItem(
                            headlineContent = { Text("Do not recommend") },
                            supportingContent = { Text("Keep this exercise in Deprioritized. Automatic program generation is not available yet.") },
                            leadingContent = { Icon(Icons.Rounded.Block, null) },
                            trailingContent = { Switch(defaults.doNotRecommend, null) },
                            modifier = Modifier.toggleable(defaults.doNotRecommend, role = Role.Switch) {
                                runPersistenceAction { onSave(defaults.copy(doNotRecommend = it)) }
                            },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                        ListItem(
                            headlineContent = { Text("Edit duplicate") },
                            supportingContent = { Text("To edit all available exercise properties, create a duplicate.") },
                            leadingContent = { Icon(Icons.Rounded.ContentCopy, null) },
                            trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
                            modifier = Modifier.clickable(onClick = onDuplicate),
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                    if (exercise.custom) {
                        ListItem(
                            headlineContent = { Text(if (exercise.archived) "Unarchive exercise" else "Archive exercise") },
                            supportingContent = {
                                Text(if (exercise.archived) "Make this exercise available in your custom library and search again."
                                    else "Hide this exercise from your custom library and search without changing your history.")
                            },
                            leadingContent = { Icon(if (exercise.archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, null) },
                            modifier = Modifier.clickable { runPersistenceAction { onArchive(!exercise.archived) } },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            }
            if (!exercise.archived) {
                SectionTitle("Overrides")
                OpenRows {
                    ListItem(
                        headlineContent = { Text("Rest timer") },
                        supportingContent = { Text(defaults.restSeconds?.let { "${it}s" } ?: "Default · ${workoutRestSeconds}s") },
                        leadingContent = { Icon(Icons.Rounded.Timer, null) },
                        trailingContent = { Text("Edit", color = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { editor = DefaultEditor.REST },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
                TextButton(
                    { runPersistenceAction { onSave(defaults.withoutOverrides()) } },
                    enabled = defaults.hasOverrides,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text("Remove all exercise level overrides") }
                Text(
                    "Rest timer changes apply to new entries. Program rest targets take priority. Existing entries keep their workout notes and timers. Exercise notes stay pinned to the exercise, separate from workout history.",
                    Modifier.padding(vertical = 16.dp), color = OF.muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    if (exercise.archived || editor == DefaultEditor.CLOSED) return
    if (editor == DefaultEditor.INFO) {
        info { editor = DefaultEditor.CLOSED }
    } else {
        val rest = editor == DefaultEditor.REST
        var text by rememberSaveable(exercise.id, editor) {
            mutableStateOf(if (rest) defaults.restSeconds?.toString().orEmpty() else defaults.note)
        }
        val valid = !rest || text.isBlank() || text.toIntOrNull()?.let { it in 0..1800 } == true
        AlertDialog(
            onDismissRequest = { editor = DefaultEditor.CLOSED },
            title = { Text(if (rest) "Rest timer" else "Exercise note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (rest) "Override the workout rest timer for new entries." else "This note stays pinned to the exercise and is not copied into workout history.")
                    InputField(
                        text, { text = it }, Modifier.fillMaxWidth(),
                        label = { Text(if (rest) "Rest seconds" else "Note") },
                        minLines = if (rest) 1 else 3,
                        maxLines = if (rest) 1 else 6,
                        singleLine = rest,
                        isError = !valid,
                        supportingText = { Text(if (rest) "0–1800; leave blank for Default" else "Leave blank to remove the note") },
                        keyboardOptions = KeyboardOptions(keyboardType = if (rest) KeyboardType.Number else KeyboardType.Text),
                    )
                }
            },
            confirmButton = {
                TextButton({
                    runPersistenceAction {
                        onSave(if (rest) defaults.copy(restSeconds = text.toIntOrNull()) else defaults.copy(note = text))
                        editor = DefaultEditor.CLOSED
                    }
                }, enabled = valid) { Text("Save") }
            },
            dismissButton = { TextButton({ editor = DefaultEditor.CLOSED }) { Text("Cancel") } },
        )
    }
}

private enum class DefaultEditor { CLOSED, INFO, NOTE, REST }
