package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ProgramEditorSaveActions(p: TrainingProgram, vm: WorkoutViewModel, onSaved: () -> Unit) {
    val ready = p.name.isNotBlank()
    fun save(activate: Boolean) = runPersistenceAction { vm.commands.saveProgram(activate); onSaved() }
    Row(Modifier.padding(horizontal = Gutter, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryAction("Save and use", { save(true) }, Modifier.weight(1f), enabled = ready)
        QuietAction("Just save", null, { save(false) }, Modifier.heightIn(min = 52.dp), enabled = ready)
    }
}
