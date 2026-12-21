package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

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

@Composable
internal fun DiscardWorkoutDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDialog(
        "Discard Workout?",
        "This removes the current session and its sets.",
        "Discard",
        onDismiss,
        onConfirm,
    )
}

@Composable
internal fun FinishWorkoutDialog(
    completedSets: Int,
    finishing: Boolean,
    finishError: String?,
    saveTemplate: Boolean,
    onSaveTemplateChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Finish Workout?") },
        text = {
            Column {
                Text("Save $completedSets completed sets to history?")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saveTemplate, onSaveTemplateChange, enabled = !finishing)
                    Text("Save as workout template")
                }
                if (finishing) LinearProgressIndicator(Modifier.fillMaxWidth())
                finishError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onSubmit, enabled = !finishing) {
                Text(if (finishing) "Saving…" else "Finish")
            }
        },
        dismissButton = { TextButton(onDismiss, enabled = !finishing) { Text("Keep Training") } },
    )
}
