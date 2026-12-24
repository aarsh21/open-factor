package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressPhotoEditor(
    record: ProgressPhotoRecord?,
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val id = rememberSaveable { record?.id ?: newId() }
    var date by rememberSaveable { mutableStateOf((record?.date ?: LocalDate.now()).toString()) }
    var references by rememberSaveable {
        mutableStateOf(PhotoPosition.entries.map { record?.photos?.get(it) ?: "" })
    }
    var notes by rememberSaveable { mutableStateOf(record?.notes ?: "") }
    var error by rememberSaveable { mutableStateOf("") }
    var copying by remember { mutableStateOf(false) }
    var panel by rememberSaveable(id) { mutableStateOf<PhotoPanel>(PhotoPanel.Edit) }
    fun edit() { panel = PhotoPanel.Edit }
    val scope = rememberCoroutineScope()
    val entryFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val visibility = vm.data.collectAsState().value.preferences.dataVisibility
    val visiblePositions = PhotoPosition.entries.filter { visibility.isVisible(it.key + "Photo") }
    fun attach(index: Int, reference: String) {
        references = references.mapIndexed { i, previous -> if (i == index) reference else previous }
        vm.cleanPhotos(references.filter(String::isNotEmpty))
        error = ""
    }
    val camera = rememberPoseCamera(vm.photoStore, { error = it }) { position, reference -> attach(position.ordinal, reference); true }
    val busy = copying || camera.busy || panel is PhotoPanel.Pick
    fun leave() {
        camera.discard()
        vm.cleanPhotos()
        onBack()
    }
    LaunchedEffect(id) { vm.cleanPhotos(references.filter { it.isNotEmpty() }) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val selected = (panel as? PhotoPanel.Pick)?.index ?: return@rememberLauncherForActivityResult
            edit()
            if (uri != null) {
                copying = true
                scope.launch {
                    val result =
                        withContext(Dispatchers.IO) { runCatching { vm.photoStore.attach(uri) } }
                    result
                        .onSuccess { attach(selected, it) }
                        .onFailure { error = it.message ?: "Could not attach photo" }
                    copying = false
                }
            }
        }
    ModalBottomSheet(
        onDismissRequest = { if (!busy) leave() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.background,
        dragHandle = {
            Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp, 4.dp).background(OF.line, RoundedCornerShape(2.dp)))
            }
        },
    ) {
        // Start on the sheet's close control, never the Notes text field. Older Android
        // windows otherwise restore input focus and open the keyboard over the pose choices.
        LaunchedEffect(id) {
            entryFocus.requestFocus()
            keyboard?.hide()
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 720.dp).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton({ leave() }, modifier = Modifier.focusProperties { canFocus = true }.focusRequester(entryFocus), enabled = !busy) { Icon(Icons.Rounded.Close, "Close photos") }
                TextButton(
                    {
                        panel = PhotoPanel.Date(date)
                    },
                    Modifier.weight(1f).semantics { contentDescription = "Change photo date" },
                    enabled = !busy,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                LocalDate.parse(date)
                                    .dayTitle(rememberToday()),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Icon(Icons.Rounded.ArrowDropDown, null)
                        }
                    }
                }
                if (record != null)
                    IconButton({ panel = PhotoPanel.Delete }, enabled = !busy) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete photo record")
                    }
                else Spacer(Modifier.width(48.dp))
            }
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.bleed(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    visiblePositions.forEach { position ->
                        // Keep the full draft indexed by pose, not by visible slot order.
                        val index = position.ordinal
                        val reference = references[index]
                        PhotoPositionSlot(
                            modifier = Modifier.weight(1f),
                            position = position,
                            reference = reference,
                            store = vm.photoStore,
                            enabled = !busy,
                            menuOpen = (panel as? PhotoPanel.Menu)?.index == index,
                            onTake = { camera.take(position) },
                            onPick = {
                                panel = PhotoPanel.Pick(index)
                                runCatching { picker.launch(arrayOf("image/*")) }.onFailure { edit(); error = "Could not open photos" }
                            },
                            onView = { panel = PhotoPanel.View(position) },
                            onOpenMenu = { panel = PhotoPanel.Menu(index) },
                            onDismissMenu = { if (panel is PhotoPanel.Menu) edit() },
                            onRemove = {
                                references = references.mapIndexed { i, value -> if (i == index) "" else value }
                                error = ""
                            },
                        )
                    }
                }
                if (visiblePositions.size < PhotoPosition.entries.size)
                    Text(
                        if (visiblePositions.isEmpty())
                            "All photo slots are hidden in Data visibility. Existing photos stay saved."
                        else "Hidden photo slots stay saved. Change their visibility in Settings.",
                        color = OF.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                InputField(
                    notes, { if (it.length <= 4000) notes = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Notes") },
                    minLines = 2, maxLines = 4, enabled = !busy,
                )
                if (copying)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text("Copying photo…")
                    }
            }
            if (references.any(String::isNotEmpty) || error.isNotEmpty()) BodySaveFooter(error, enabled = !busy) {
                runCatching {
                        val photos =
                            PhotoPosition.entries
                                .mapIndexedNotNull { index, position ->
                                    references[index]
                                        .takeIf { it.isNotEmpty() }
                                        ?.let { position to it }
                                }
                                .toMap()
                        vm.commands.saveProgressPhotos(
                            ProgressPhotoRecord(id, LocalDate.parse(date), photos, notes.trim())
                        )
                        onSaved()
                    }
                    .onFailure { error = it.message ?: "Could not save photos" }
            }
        }
    }
    (panel as? PhotoPanel.Date)?.let { draft ->
        ProgressPhotoDateDialog(
            draft.value,
            { panel = PhotoPanel.Date(it) },
            {
                date = draft.value
                edit()
                error = ""
            },
            { edit() },
        )
    }
    if (panel == PhotoPanel.Delete)
        ProgressPhotoDeleteDialog({ edit() }) {
            runCatching {
                    vm.commands.deleteProgressPhotos(id)
                    onSaved()
                }
                .onFailure { error = it.message ?: "Could not delete photos" }
            edit()
        }
    (panel as? PhotoPanel.View)?.position?.let { position ->
        PhotoViewerDialog(
            "${position.label}, ${LocalDate.parse(date).dayTitle(rememberToday()).inSentence()}",
            vm.photoStore,
            references[position.ordinal],
            "${position.label} photo",
        ) { edit() }
    }
}

private sealed interface PhotoPanel : java.io.Serializable {
    data object Edit : PhotoPanel
    data object Delete : PhotoPanel
    data class View(val position: PhotoPosition) : PhotoPanel
    data class Pick(val index: Int) : PhotoPanel
    data class Menu(val index: Int) : PhotoPanel
    data class Date(val value: String) : PhotoPanel
}
