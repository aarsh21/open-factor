package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun FinishBlockedDialog(
    message: String,
    entryId: String?,
    onSelectExercise: (String) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Fix logged sets first") },
        text = { Text(message) },
        confirmButton = {
            TextButton({
                entryId?.let(onSelectExercise)
                onClose()
            }) { Text("Show set") }
        },
        dismissButton = { TextButton(onClose) { Text("Close") } },
    )
}

/** The only destructive end to a session, and the only place that asks for a hold. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscardWorkoutDialog(workout: Workout, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val done = workout.completedSets()
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.card) {
        SheetBody("Discard workout?", if (done == 0) "Nothing has been logged yet." else
            "${counted(done, "logged set")} will be lost. This can't be undone.") {
            HoldToConfirm("Hold to discard", "Discard workout", onConfirm)
            TextButton(onDismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Keep training") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FinishWorkoutDialog(
    workout: Workout,
    finishing: Boolean,
    finishError: String?,
    saveTemplate: Boolean,
    canSaveTemplate: Boolean,
    onSaveTemplateChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
) {
    val done = workout.completedSets()
    val open = remember(workout.exercises) { workout.exercises.sumOf { it.logicalSets().size } - done }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.card) {
        SheetBody("Finish workout?", "${counted(done, "set")} logged." +
            if (open > 0) " ${counted(open, "planned set")} not logged." else "") {
            if (canSaveTemplate) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(saveTemplate, enabled = !finishing, role = Role.Switch, onValueChange = onSaveTemplateChange),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Save as workout template", Modifier.weight(1f))
                Switch(saveTemplate, null, enabled = !finishing)
            }
            finishError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            PrimaryAction(if (finishing) "Saving…" else "Finish", onSubmit, Modifier.padding(top = 4.dp), enabled = !finishing)
            TextButton(onDismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !finishing) { Text("Keep training") }
        }
    }
}

@Composable
private fun SheetBody(title: String, detail: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(detail, Modifier.padding(bottom = 8.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge)
        content()
    }
}
