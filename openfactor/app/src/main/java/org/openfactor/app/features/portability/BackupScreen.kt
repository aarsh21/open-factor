package org.openfactor.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The whole app in one file, and everything that goes in it said by name. */
@Composable
internal fun BackupScreen(vm: WorkoutViewModel, snackbar: SnackbarHostState, under: Dp, onChoose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by vm.data.collectAsState()
    var saving by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            saving = true
            scope.launch {
                // Leaving the page never stops the file half way.
                val result = withContext(Dispatchers.IO + NonCancellable) { writeDocument(context, uri) { vm.export(it) } }
                saving = false
                snackbar.showSnackbar(if (result.isSuccess) "Everything is saved in the file" else "Couldn’t save the file: ${result.exceptionOrNull()?.message}")
            }
        }
    }
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxSize().padding(bottom = under)) {
        Column(Modifier.weight(1f).fillMaxWidth().background(OF.accent).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp)) {
            FitText("Everything", PosterTitle.copy(fontSize = if (roomy()) 76.sp else 60.sp), color = ink)
            Spacer(Modifier.heightIn(min = if (roomy()) 20.dp else 10.dp))
            (remember(data) { data.whatIsSaved() } + "Goals and settings").forEach { Text(it, Modifier.padding(vertical = 3.dp), color = ink, style = MaterialTheme.typography.titleLarge) }
        }
        Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Said before the file exists, because afterwards it is out of the app's hands.
            Text("The file is not encrypted, so keep it private. Your sign-in and AI key are never in it.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            PrimaryAction(if (saving) "Saving…" else "Save to a file", { save.launch("open-factor-${LocalDate.now()}.json") }, enabled = !saving)
            QuietAction("Choose what to include", null, onChoose, Modifier.fillMaxWidth(), enabled = !saving)
        }
    }
}

/** Replaces the document's contents, or leaves no document at all: a half-written file must never pass for a whole one. */
internal fun writeDocument(context: Context, uri: Uri, write: (OutputStream) -> Unit): Result<Unit> = runCatching {
    // Truncate: a provider may hand back an existing, longer document.
    context.contentResolver.openOutputStream(uri, "wt")?.use(write) ?: error("Choose another folder")
}.onFailure { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }
