package org.openfactor.app

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface RestoreStep {
    data object Idle : RestoreStep
    data object Picking : RestoreStep
    data object Reading : RestoreStep
    class Choosing(val file: PreparedPhotoBackup, val changes: List<RestoreChange>) : RestoreStep
    data object Restoring : RestoreStep
}

/** From picking a file to having it in the app. */
internal class RestoreFlow(
    private val vm: WorkoutViewModel,
    private val scope: CoroutineScope,
    private val state: MutableState<RestoreStep>,
    private val open: () -> Unit,
    private val say: suspend (String) -> Unit,
    private val offerUndo: OfferUndo,
) {
    private var step by state
    val busy get() = step != RestoreStep.Idle
    val progress get() = when (step) {
        RestoreStep.Reading -> "Reading backup…"
        RestoreStep.Restoring -> "Restoring backup…"
        else -> ""
    }

    fun pick() {
        if (busy) return
        step = RestoreStep.Picking
        try { open() } catch (_: ActivityNotFoundException) {
            step = RestoreStep.Idle
            scope.launch { say("Couldn’t open the file picker.") }
        }
    }

    fun picked(uri: Uri?, read: (Uri) -> PreparedPhotoBackup) {
        if (step != RestoreStep.Picking) return
        if (uri == null) { step = RestoreStep.Idle; return }
        step = RestoreStep.Reading
        scope.launch(Dispatchers.IO) {
            var file: PreparedPhotoBackup? = null
            try {
                file = read(uri)
                val ready = RestoreStep.Choosing(file, vm.restoreChanges(file))
                withContext(Dispatchers.Main) { step = ready; file = null }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                withContext(Dispatchers.Main) { step = RestoreStep.Idle }
                say("Couldn’t read this file: ${error.message}")
            } finally {
                file?.close()
            }
        }
    }

    fun close() {
        val choosing = step as? RestoreStep.Choosing ?: return
        step = RestoreStep.Idle
        choosing.file.close()
    }

    /** Photos, the full history and the checks after it are written off the main thread, and finish even when the page is left. */
    private fun <T> restore(work: (PreparedPhotoBackup) -> T, done: suspend (T) -> Unit) {
        val file = (step as? RestoreStep.Choosing)?.file ?: return
        step = RestoreStep.Restoring
        scope.launch(Dispatchers.Main.immediate, CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) { runCatching { file.use(work) } }
            step = RestoreStep.Idle
            result.fold({ done(it) }) { say("Restore failed: ${it.message}") }
        }
    }

    private fun replace() = restore(vm::restore) { say("Backup restored") }

    private fun add(chosen: List<RestoreChange>) = restore({ file -> vm.restoreParts(file, chosen.mapTo(HashSet()) { it.part }) }) { undo ->
        val message = if (chosen.size > 2) "Restored" else "Restored ${chosen.map { it.inSentence() }.inWords()}"
        if (undo == null) say("Nothing was new")
        else offerUndo(message, undo::possible) { withContext(Dispatchers.IO + NonCancellable) { runPersistenceAction { vm.commands.undoRestore(undo) } } }
    }

    /** True while the file is on screen instead of the page it was picked from. */
    @Composable
    fun Page(under: Dp): Boolean {
        if (step == RestoreStep.Restoring) BusyDialog("Restoring backup…", "Keep Open Factor open until the restore finishes.")
        val choosing = step as? RestoreStep.Choosing ?: return false
        // A sync can bring something while the page is open, and then there is something to lose.
        val data by vm.data.collectAsState()
        val empty = remember(data) { vm.nothingToLose(data) }
        RestoreScreen(choosing.file.contents, choosing.changes, empty, under, ::replace, ::add, ::close)
        return true
    }
}

@Composable
internal fun rememberRestore(vm: WorkoutViewModel, snackbar: SnackbarHostState, offerUndo: OfferUndo): RestoreFlow {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val offer by rememberUpdatedState(offerUndo)
    // Android can return the picker result to a recreated activity. Prepared files belong to the old one.
    val state = rememberSaveable(stateSaver = Saver<RestoreStep, Boolean>(
        save = { if (it == RestoreStep.Picking) true else null }, restore = { RestoreStep.Picking },
    )) { mutableStateOf<RestoreStep>(RestoreStep.Idle) }
    lateinit var flow: RestoreFlow
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        flow.picked(uri) { context.contentResolver.openInputStream(it)?.use(vm.photoStore::prepare) ?: error("Choose another file") }
    }
    flow = remember(vm, snackbar) {
        RestoreFlow(vm, scope, state, { picker.launch(arrayOf("application/json", "text/plain", "application/zip", "application/octet-stream")) },
            { snackbar.showSnackbar(it) }, { message, possible, undo -> offer(message, possible, undo) })
    }
    DisposableEffect(flow) { onDispose { flow.close() } }
    return flow
}
