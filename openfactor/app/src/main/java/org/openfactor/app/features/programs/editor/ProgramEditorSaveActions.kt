package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ProgramEditorSaveActions(p: TrainingProgram, vm: WorkoutViewModel, onSaved: () -> Unit) {
    Column(
        Modifier.background(OF.top).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            {
                runPersistenceAction {
                    vm.commands.saveProgram(false)
                    onSaved()
                }
            },
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = p.name.isNotBlank(),
            shape = RoundedCornerShape(8.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = OF.elevated,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
        ) {
            Text("Save to Library")
        }
        PrimaryAction(
            "Activate Program",
            {
                runPersistenceAction {
                    vm.commands.saveProgram(true)
                    onSaved()
                }
            },
            enabled = p.name.isNotBlank(),
        )
    }
}
