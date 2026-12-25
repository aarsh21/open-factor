package org.openfactor.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Write the recovery export, truncating any existing document. A failed write deletes the partial
 * document; only a successfully closed export retires the preserved originals.
 */
private suspend fun exportStorageRecovery(context: Context, uri: Uri, vm: WorkoutViewModel): Boolean = withContext(Dispatchers.IO) {
    val written = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use(vm::exportStorageRecovery) ?: error("Could not open file")
    }
    val digests = written.getOrNull()
    if (digests == null) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        return@withContext false
    }
    // The user's file is complete even if retiring the originals fails; they then simply remain.
    runCatching { vm.completeStorageRecoveryExport(digests) }
    true
}

private enum class RecoveryStep { IDLE, PICKING, EXPORTING, CONFIRM_DISCARD, DISCARDING }

@Composable
private fun rememberRecoveryStep() = rememberSaveable(
    stateSaver = androidx.compose.runtime.saveable.Saver<RecoveryStep, RecoveryStep>(
        save = { it.takeIf { step -> step == RecoveryStep.PICKING || step == RecoveryStep.CONFIRM_DISCARD } },
        restore = { it },
    ),
) { mutableStateOf(RecoveryStep.IDLE) }

@Composable
fun StorageRecoveryAlert(vm: WorkoutViewModel) {
    val recovery by vm.storageRecovery.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val operation = rememberRecoveryStep()
    val chooseFile = recoveryPicker(vm, operation) { exported ->
        if (exported) vm.dismissStorageRecovery() else error = "Could not export. Choose another location and try again."
    }
    val state = recovery ?: return
    val busy = operation.value != RecoveryStep.IDLE
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Saved data needs attention") },
        text = {
            Text(error ?: when {
                state.restoredPreviousData ->
                    "Some of your saved data could not be read, and an earlier version filled in for it. Recent changes may be missing. The unreadable original is preserved. Export it for safekeeping, or restore your latest backup in Settings."
                state.historyUnavailable ->
                    "Some past workouts or food logs could not be read; your other data was loaded. The original is preserved. Export it for safekeeping, then restore your latest backup in Settings."
                else -> "Your saved data could not be read. The original is preserved. Export it for safekeeping, then restore a backup in Settings. Recovery exports remain available there."
            })
        },
        confirmButton = { TextButton(chooseFile, enabled = !busy) { Text(if (busy) "Exporting…" else "Export original") } },
        dismissButton = { TextButton(vm::dismissStorageRecovery, enabled = !busy) { Text("Continue") } },
    )
}

@Composable
fun StorageRecoveryExportRow(vm: WorkoutViewModel, snackbar: SnackbarHostState) {
    var available by remember { mutableStateOf(vm.hasStorageRecovery) }
    if (!available) return
    val scope = rememberCoroutineScope()
    val operation = rememberRecoveryStep()
    var step by operation
    val chooseFile = recoveryPicker(vm, operation) { exported ->
        available = vm.hasStorageRecovery
        snackbar.showSnackbar(if (exported) "Recovery originals exported" else "Could not export. Choose another location and try again.")
    }
    SettingsRow(Icons.Rounded.FileDownload, "Export recovery originals", "What could not be read, for safekeeping") {
        chooseFile()
    }
    SettingsRow(Icons.Rounded.DeleteOutline, "Discard recovery originals", "Storage cleanup is paused until they are exported or discarded") {
        if (step == RecoveryStep.IDLE) step = RecoveryStep.CONFIRM_DISCARD
    }
    if (step == RecoveryStep.CONFIRM_DISCARD) ConfirmDialog(
        "Discard recovery originals?",
        "The preserved unreadable data, its workout history archives and photos only it uses will be deleted from this device. Export them first if you may need them.",
        "Discard",
        onDismiss = { step = RecoveryStep.IDLE },
        onConfirm = {
            if (step != RecoveryStep.CONFIRM_DISCARD) return@ConfirmDialog
            step = RecoveryStep.DISCARDING
            scope.launch {
                val discarded = withContext(Dispatchers.IO) { runCatching { vm.discardStorageRecovery() }.getOrDefault(false) }
                step = RecoveryStep.IDLE
                available = vm.hasStorageRecovery
                snackbar.showSnackbar(if (discarded) "Recovery originals discarded" else "Could not discard. Try again.")
            }
        },
    )
}

@Composable
private fun recoveryPicker(
    vm: WorkoutViewModel, operation: MutableState<RecoveryStep>, report: suspend (Boolean) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by operation
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (step != RecoveryStep.PICKING) return@rememberLauncherForActivityResult
        step = if (uri == null) RecoveryStep.IDLE else RecoveryStep.EXPORTING
        if (uri != null) scope.launch {
            val exported = exportStorageRecovery(context, uri, vm)
            step = RecoveryStep.IDLE
            report(exported)
        }
    }
    return {
        if (step == RecoveryStep.IDLE) {
            step = RecoveryStep.PICKING
            try { picker.launch("open-factor-storage-recovery.zip") }
            catch (_: android.content.ActivityNotFoundException) {
                step = RecoveryStep.IDLE
                scope.launch { report(false) }
            }
        }
    }
}
