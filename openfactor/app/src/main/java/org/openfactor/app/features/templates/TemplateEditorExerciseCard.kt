package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun TemplateEditorExerciseCard(
    input: TemplateTargetInput,
    exercise: Exercise?,
    index: Int,
    targetCount: Int,
    templateName: String,
    hasReps: Boolean,
    expanded: Boolean,
    previewable: Boolean,
    onPreview: () -> Unit,
    onToggleExpanded: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onEdit: (TemplateTargetInput) -> Unit,
) {
    val title = exercise?.title ?: "Unavailable exercise"
    var menu by remember { mutableStateOf(false) }
    OpenRows(inset = 14.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (exercise != null) ExerciseImage(exercise, Modifier.size(52.dp))
                Column(Modifier.weight(1f).then(if (previewable) Modifier.actionRow(onClick = onPreview) else Modifier)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(templateTargetSummary(input), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                    if (input.note.isNotBlank() && !expanded) Row(Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(TemplateNoteIcon, null, Modifier.size(14.dp), tint = OF.muted)
                        Text(input.note.trim(), color = OF.muted, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onToggleExpanded) {
                    Icon(Icons.Rounded.Tune, "Edit targets for $title")
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Manage $title") }
                    DropdownMenu(menu, { menu = false }) {
                        listOf(-1 to "Move up", 1 to "Move down").forEach { (delta, label) ->
                            DropdownMenuItem({ Text(label) }, {
                                onMove(delta)
                                menu = false
                            }, enabled = index + delta in 0 until targetCount)
                        }
                        DropdownMenuItem({ Text("Remove exercise") }, { onRemove(); menu = false })
                    }
                }
            }
            if (expanded) {
                fun edit(value: TemplateTargetInput) = onEdit(value)
                val invalid = input.target(hasReps) == null
                val setsInvalid = input.setCount == null
                val restInvalid = input.rest.isNotBlank() && input.rest.toIntOrNull()?.let { it !in 0..1800 } != false
                val rangeReversed = input.min.toIntOrNull()?.let { low -> input.max.toIntOrNull()?.let { low > it } } == true
                val minInvalid = rangeReversed || (input.min.isNotBlank() && input.min.toIntOrNull()?.let { it !in 1..9999 } != false)
                val maxInvalid = rangeReversed || (input.max.isNotBlank() && input.max.toIntOrNull()?.let { it !in 1..9999 } != false)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TemplateNumberField("Sets", input.sets, { edit(input.copy(sets = it)) }, Modifier.weight(1f), setsInvalid)
                    TemplateNumberField("Rest (seconds)", input.rest, { edit(input.copy(rest = it)) }, Modifier.weight(1f), restInvalid)
                }
                TemplateNumberField("Warm-up sets", input.warmups, { edit(input.copy(warmups = it)) }, Modifier.fillMaxWidth(), input.warmupCount == null)
                if (hasReps) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TemplateNumberField("Min reps", input.min, { edit(input.copy(min = it)) }, Modifier.weight(1f), minInvalid)
                    TemplateNumberField("Max reps", input.max, { edit(input.copy(max = it)) }, Modifier.weight(1f), maxInvalid)
                }
                val noteTooLong = input.note.trim().length > TEMPLATE_NOTE_LIMIT
                InputField(input.note, { edit(input.copy(note = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("Template note") }, leadingIcon = { Icon(TemplateNoteIcon, null) },
                    placeholder = { Text("Only for this template, e.g. slow tempo") },
                    supportingText = { Text(if (noteTooLong) "Use $TEMPLATE_NOTE_LIMIT characters or fewer."
                        else "Shows when you start ${templateName.trim().ifBlank { "this template" }}.") },
                    isError = noteTooLong, maxLines = 5)
                if (invalid && !noteTooLong) Text(when {
                    input.warmupCount == null -> "Enter up to 30 warm-up sets."
                    setsInvalid -> "Enter 1–30 sets."
                    restInvalid -> "Rest must be 0–1800 seconds."
                    rangeReversed -> "Minimum reps cannot exceed maximum reps."
                    else -> "Enter 1–9999 reps or leave the target blank."
                }, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun TemplateNumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, error: Boolean) {
    InputField(value, onChange, modifier, label = { Text(label) }, singleLine = true, isError = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}
