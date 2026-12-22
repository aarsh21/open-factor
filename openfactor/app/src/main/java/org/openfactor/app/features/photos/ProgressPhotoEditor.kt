package org.openfactor.app

import android.Manifest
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }
    var captureReady by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<PhotoPosition?>(null) }
    var photoMenu by remember { mutableIntStateOf(-1) }
    var choosingDate by rememberSaveable { mutableStateOf(false) }
    var proposedDate by rememberSaveable { mutableStateOf(date) }
    val scope = rememberCoroutineScope()
    val entryFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val visibility = vm.data.collectAsState().value.preferences.dataVisibility
    val visiblePositions = PhotoPosition.entries.filter { visibility.isVisible(it.key + "Photo") }
    fun leave() {
        pendingCapture?.let { vm.photoStore.discardCapture(it) }
        pendingCapture = null
        captureReady = false
        vm.cleanPhotos()
        onBack()
    }
    LaunchedEffect(id) { vm.cleanPhotos(references.filter { it.isNotEmpty() }) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                busy = true
                scope.launch {
                    val result =
                        withContext(Dispatchers.IO) { runCatching { vm.photoStore.attach(uri) } }
                    result
                        .onSuccess { reference ->
                            references =
                                references.mapIndexed { index, previous ->
                                    if (index == selected) reference else previous
                                }
                            vm.cleanPhotos(references.filter { it.isNotEmpty() })
                            error = ""
                        }
                        .onFailure { error = it.message ?: "Could not attach photo" }
                    busy = false
                }
            }
        }
    val context = androidx.compose.ui.platform.LocalContext.current
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val name = pendingCapture
        if (name != null) {
            if (!captured) {
                vm.photoStore.discardCapture(name)
                pendingCapture = null
                captureReady = false
            } else captureReady = true
        }
    }
    // The ready result and its stage filename survive recreation. Keep the source until the
    // reference reaches saveable editor state; cancelling this coroutine must not consume it.
    LaunchedEffect(pendingCapture, captureReady) {
        val name = pendingCapture ?: return@LaunchedEffect
        if (!captureReady) return@LaunchedEffect
        busy = true
        try {
            val reference = withContext(Dispatchers.IO) { vm.photoStore.importCapture(name) }
            references = references.mapIndexed { index, previous -> if (index == selected) reference else previous }
            vm.cleanPhotos(references.filter(String::isNotEmpty))
            vm.photoStore.discardCapture(name)
            pendingCapture = null
            captureReady = false
            error = ""
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            vm.photoStore.discardCapture(name)
            pendingCapture = null
            captureReady = false
            error = failure.message ?: "Could not save camera photo. Try again or choose from your library."
        } finally { busy = false }
    }
    fun openCamera() {
        if (busy || pendingCapture != null) return
        runCatching {
            val name = vm.photoStore.createCapture()
            captureReady = false
            pendingCapture = name
            camera.launch(vm.photoStore.captureUri(name))
        }.onFailure {
            pendingCapture?.let(vm.photoStore::discardCapture)
            pendingCapture = null
            captureReady = false
            error = "No camera is available. Choose a photo from your library."
        }
    }
    // The scanner declares the camera permission, and Android then asks for it here too.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else error = "The camera isn’t allowed. Choose a photo from your library, or allow it in your phone’s settings."
    }
    fun takePhoto(index: Int) {
        if (busy || pendingCapture != null) return
        selected = index
        if (context.cameraAllowed()) openCamera() else permission.launch(android.Manifest.permission.CAMERA)
    }
    ModalBottomSheet(
        onDismissRequest = { if (!busy && pendingCapture == null) leave() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.card,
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
                IconButton({ leave() }, modifier = Modifier.focusProperties { canFocus = true }.focusRequester(entryFocus), enabled = !busy && pendingCapture == null) { Icon(Icons.Rounded.Close, "Close photos") }
                TextButton(
                    {
                        proposedDate = date
                        choosingDate = true
                    },
                    Modifier.weight(1f).semantics { contentDescription = "Change photo date" },
                    enabled = !busy && pendingCapture == null,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                LocalDate.parse(date)
                                    .format(DateTimeFormatter.ofPattern("dd/MM/uuuu")),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Icon(Icons.Rounded.ArrowDropDown, null)
                        }
                        Text(
                            "Progress Photos",
                            color = OF.muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (record != null)
                    IconButton({ deleting = true }, enabled = !busy && pendingCapture == null) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete photo record")
                    }
                else Spacer(Modifier.width(48.dp))
            }
            HorizontalDivider(color = OF.line)
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    visiblePositions.forEach { position ->
                        // Keep the full draft indexed by pose, not by visible slot order.
                        val index = position.ordinal
                        val reference = references[index]
                        PhotoPositionSlot(
                            modifier = Modifier.weight(1f),
                            position = position,
                            reference = reference,
                            store = vm.photoStore,
                            enabled = !busy && pendingCapture == null,
                            menuOpen = photoMenu == index,
                            onTake = { takePhoto(index) },
                            onPick = {
                                selected = index
                                picker.launch(arrayOf("image/*"))
                            },
                            onView = { viewing = position },
                            onOpenMenu = { photoMenu = index },
                            onDismissMenu = { photoMenu = -1 },
                            onRemove = {
                                references = references.mapIndexed { i, value -> if (i == index) "" else value }
                                error = ""
                            },
                        )
                    }
                    if (visiblePositions.isNotEmpty())
                        repeat(PhotoPosition.entries.size - visiblePositions.size) {
                            Spacer(Modifier.weight(1f))
                        }
                }
                if (visiblePositions.size < PhotoPosition.entries.size)
                    Text(
                        if (visiblePositions.isEmpty())
                            "All photo slots are hidden in Data Visibility. Existing photos stay saved."
                        else "Hidden photo slots stay saved. Change their visibility in Settings.",
                        color = OF.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                InputField(
                    notes, { if (it.length <= 4000) notes = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Notes") },
                    minLines = 2, maxLines = 4, enabled = !busy && pendingCapture == null,
                )
                if (busy)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text("Copying photo…")
                    }
                Text(
                    "Private originals · backups include image metadata",
                    color = OF.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            BodySaveFooter(error, enabled = !busy && pendingCapture == null) {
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
    if (choosingDate)
        ProgressPhotoDateDialog(
            proposedDate,
            { proposedDate = it },
            {
                date = proposedDate
                choosingDate = false
                error = ""
            },
            { choosingDate = false },
        )
    if (deleting)
        ProgressPhotoDeleteDialog({ deleting = false }) {
            runCatching {
                    vm.commands.deleteProgressPhotos(id)
                    onSaved()
                }
                .onFailure { error = it.message ?: "Could not delete photos" }
            deleting = false
        }
    viewing?.let { position ->
        PhotoViewerDialog(
            "${position.label} · $date",
            vm.photoStore,
            references[position.ordinal],
            "${position.label} photo",
        ) { viewing = null }
    }
}
