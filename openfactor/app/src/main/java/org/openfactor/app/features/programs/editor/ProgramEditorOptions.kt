package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProgramOptions(
    p: TrainingProgram,
    onDismiss: () -> Unit,
    onSave: (TrainingProgram) -> Unit,
) {
    // Saveable: rotation recreates the activity and must not drop unsaved settings.
    var name by rememberSaveable { mutableStateOf(p.name) }
    var color by rememberSaveable { mutableLongStateOf(p.color) }
    var icon by rememberSaveable { mutableStateOf(p.icon) }
    var count by rememberSaveable { mutableIntStateOf(p.cycleCount) }
    var deload by rememberSaveable { mutableStateOf(p.deloadPlacement) }
    var reducing by rememberSaveable { mutableStateOf(false) }
    fun save() = onSave(p.resizeCycles(count).copy(name = name.trim(), color = color, icon = icon, deloadPlacement = deload))
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.top,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding().padding(18.dp)) {
            Text("Program Settings", style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Number of ${p.cycleUnit.plural}", Modifier.weight(1f))
                    IconButton({ count-- }, enabled = count > 1) {
                        Icon(Icons.Rounded.Remove, "Fewer ${p.cycleUnit.plural.lowercase()}")
                    }
                    Text("$count")
                    IconButton({ count++ }, enabled = count < 52) {
                        Icon(Icons.Rounded.Add, "More ${p.cycleUnit.plural.lowercase()}")
                    }
                }
                Text(
                    "New ${p.cycleUnit.plural.lowercase()} copy the final targets. Reducing the count removes trailing targets when saved.",
                    color = OF.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Deload", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup()) {
                    listOf(null, ProgramDeload.FIRST, ProgramDeload.LAST).forEach { placement ->
                        val label = when (placement) {
                            null -> "None"
                            ProgramDeload.FIRST -> "First ${p.cycleUnit.singular}"
                            ProgramDeload.LAST -> "Last ${p.cycleUnit.singular}"
                        }
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = deload == placement,
                                role = Role.RadioButton,
                                onClick = { deload = placement },
                            ).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = deload == placement, onClick = null)
                            Text(label, Modifier.padding(start = 12.dp))
                        }
                    }
                }
                Text("Adds a separate deload without replacing normal ${p.cycleUnit.plural.lowercase()}. Changes apply to this draft when you save.", color = OF.muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    name,
                    { name = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Program name") },
                )
                Text("Color & Icon", style = MaterialTheme.typography.titleMedium)
                ProgramColorChoices(color, icon) { color = it }
                ProgramIconChoices(icon) { icon = it }
            }
            PrimaryAction(
                "Save",
                { if (count < p.cycleCount) reducing = true else save() },
                enabled = name.isNotBlank(),
            )
            TextButton(onDismiss, Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
    if (reducing)
        ConfirmDialog(
            "Remove trailing ${p.cycleUnit.plural.lowercase()}?",
            "Targets after ${p.cycleUnit.singular.lowercase()} $count will be removed from this draft. Saved programs and workout history stay unchanged until you save the program.",
            "Remove",
            { reducing = false },
            {
                reducing = false
                save()
            },
        )
}
