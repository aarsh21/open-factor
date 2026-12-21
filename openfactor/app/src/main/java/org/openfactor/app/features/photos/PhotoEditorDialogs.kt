package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate

@Composable
internal fun ProgressPhotoDateDialog(
    proposedDate: String,
    onDateChange: (String) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record date") },
        text = { BodyDateField(proposedDate, onDateChange) },
        confirmButton = {
            TextButton(
                onApply,
                enabled = runCatching { LocalDate.parse(proposedDate) }.isSuccess,
            ) {
                Text("Apply date")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun ProgressPhotoDeleteDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ConfirmDialog(
        "Delete progress photos?",
        "This removes this dated record and any private images not used by another saved record. Your original files are unchanged.",
        "Delete",
        onDismiss,
        onConfirm,
    )
}

@Composable
internal fun PhotoViewerDialog(
    title: String,
    store: ProgressPhotoStore,
    reference: String,
    label: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = OF.background) {
            Column(Modifier.safeDrawingPadding()) {
                PageHeading(title, onDismiss)
                PhotoImage(
                    store,
                    reference,
                    label,
                    Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}
