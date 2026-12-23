package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Part of the data, for reading somewhere else. It starts with all of it, so leaving something out is a choice. */
@Composable
internal fun ChooseExportScreen(vm: WorkoutViewModel, snackbar: SnackbarHostState, under: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var frameName by rememberSaveable { mutableStateOf(ExportTimeFrame.ALL_TIME.name) }
    var keys by rememberSaveable { mutableStateOf(ExportCategory.entries.map { it.key }) }
    /** The day the picker was opened on: a file asked for before midnight is about that day. */
    var asked by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val frame = ExportTimeFrame.valueOf(frameName)
    val selected = ExportCategory.entries.filter { it.key in keys }.toSet()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val day = asked.ifEmpty { null }?.let(LocalDate::parse) ?: LocalDate.now()
        asked = ""
        if (uri != null) {
            saving = true
            val request = ScopedExportRequest(frame, selected)
            val snapshot = vm.data.value
            scope.launch {
                val result = withContext(Dispatchers.IO + NonCancellable) {
                    writeDocument(context, uri) { out ->
                        out.bufferedWriter(Charsets.UTF_8).use { it.write(ScopedDataExport.document(snapshot, vm.catalog, request, day, ZoneId.systemDefault()).toString(2)) }
                    }
                }
                saving = false
                snackbar.showSnackbar(if (result.isSuccess) "Saved" else "Couldn’t save the file: ${result.exceptionOrNull()?.message}")
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter).padding(bottom = 18.dp)) {
            var choosing by remember { mutableStateOf(false) }
            Box(Modifier.padding(vertical = 10.dp)) {
                QuietButton({ choosing = true }, Modifier.fillMaxWidth(), enabled = !saving) {
                    val today = LocalDate.now()
                    Text(frame.label + (frame.dates(today)?.let { ": " + it.spoken(today) } ?: ""), Modifier.weight(1f))
                    Icon(Icons.Rounded.ExpandMore, null)
                }
                DropdownMenu(choosing, { choosing = false }) {
                    ExportTimeFrame.entries.reversed().forEach { option -> DropdownMenuItem({ Text(option.label) }, { frameName = option.name; choosing = false }) }
                }
            }
            ExportCategory.entries.groupBy { it.group }.forEach { (group, categories) ->
                val all = categories.all { it in selected }
                Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(group, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ keys = if (all) keys - categories.map { it.key }.toSet() else (keys + categories.map { it.key }).distinct() }, enabled = !saving) { Text(if (all) "None" else "All") }
                }
                categories.forEach { category ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(category in selected, enabled = !saving, role = Role.Checkbox) { on -> keys = if (on) keys + category.key else keys - category.key },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(category.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Checkbox(category in selected, null)
                    }
                }
            }
            Text("For reading elsewhere. Only a full backup can be put back into the app.", Modifier.padding(top = 16.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        }
        PrimaryAction(if (saving) "Saving…" else "Save to a file", {
            asked = LocalDate.now().toString()
            save.launch("open-factor-data-$asked.json")
        }, Modifier.padding(horizontal = Gutter).padding(top = 10.dp, bottom = under), enabled = !saving && selected.isNotEmpty())
    }
}
