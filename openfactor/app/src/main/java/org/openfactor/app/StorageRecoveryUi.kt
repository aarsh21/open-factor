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

@Composable
fun StorageRecoveryAlert(vm: WorkoutViewModel) {
    val recovery by vm.storageRecovery.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val exported = exportStorageRecovery(context, uri, vm)
            busy = false
            if (exported) vm.dismissStorageRecovery() else error = "Could not export. Choose another location and try again."
        }
    }
    val state = recovery ?: return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Saved data needs attention") },
        text = {
            Text(error ?: when {
                state.restoredPreviousData ->
                    "An earlier saved snapshot was recovered. Recent changes may be missing. The unreadable original is preserved. Export it for safekeeping, or restore your latest backup in Settings."
                state.historyUnavailable ->
                    "Some past workouts or food logs could not be read; your other data was loaded. The original is preserved. Export it for safekeeping, then restore a backup or the export in Settings."
                else -> "Your saved data could not be read. The original is preserved. Export it for safekeeping, then restore a backup in Settings. Recovery exports remain available there."
            })
        },
        confirmButton = { TextButton({ export.launch("open-factor-storage-recovery.zip") }, enabled = !busy) { Text(if (busy) "Exporting…" else "Export original") } },
        dismissButton = { TextButton(vm::dismissStorageRecovery, enabled = !busy) { Text("Continue") } },
    )
}

@Composable
fun StorageRecoveryExportRow(vm: WorkoutViewModel, snackbar: SnackbarHostState) {
    var available by remember { mutableStateOf(vm.hasStorageRecovery) }
    if (!available) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val exported = exportStorageRecovery(context, uri, vm)
            busy = false
            available = vm.hasStorageRecovery
            snackbar.showSnackbar(if (exported) "Recovery originals exported" else "Could not export. Choose another location and try again.")
        }
    }
    SettingsRow(Icons.Rounded.FileDownload, "Export recovery originals", "Restore Backup accepts this export") {
        if (!busy) export.launch("open-factor-storage-recovery.zip")
    }
    SettingsRow(Icons.Rounded.DeleteOutline, "Discard recovery originals", "Storage cleanup is paused until they are exported or discarded") {
        if (!busy) confirmDiscard = true
    }
    if (confirmDiscard) ConfirmDialog(
        "Discard recovery originals?",
        "The preserved unreadable data, its workout history archives and photos only it uses will be deleted from this device. Export them first if you may need them.",
        "Discard",
        onDismiss = { confirmDiscard = false },
        onConfirm = {
            confirmDiscard = false
            busy = true
            scope.launch {
                val discarded = withContext(Dispatchers.IO) { runCatching { vm.discardStorageRecovery() }.getOrDefault(false) }
                busy = false
                available = vm.hasStorageRecovery
                snackbar.showSnackbar(if (discarded) "Recovery originals discarded" else "Could not discard. Try again.")
            }
        },
    )
}
