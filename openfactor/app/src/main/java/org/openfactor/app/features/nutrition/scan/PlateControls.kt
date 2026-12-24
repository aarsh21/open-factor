package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The camera also takes a photo of a meal once somebody can read it. [note] is what will be said along with it. */
internal class PlateReader(
    val note: String,
    val onNote: () -> Unit,
    private val editing: () -> Boolean,
    private val read: (ByteArray) -> Unit,
) {
    // Hold the bytes in the scanner's coroutine while the note sheet is open. Leaving cancels it.
    suspend fun deliver(photo: ByteArray) {
        snapshotFlow(editing).first { !it }
        read(photo)
    }
}

/** One camera or gallery request owns the scanner through decoding and delivery. */
@Stable
internal class Shutter(picking: Boolean = false) {
    private enum class Input { IDLE, PICKER, GALLERY, CAMERA }
    private var input by mutableStateOf(if (picking) Input.PICKER else Input.IDLE)
    private var bound by mutableStateOf(false)
    val busy get() = input != Input.IDLE
    val pressed get() = input == Input.CAMERA
    val picking get() = input == Input.PICKER
    var failed by mutableStateOf(false)
        private set

    fun bound() { bound = true }
    fun unbound() { bound = false }

    fun pick(launch: () -> Unit) {
        if (busy) return
        input = Input.PICKER
        failed = false
        try { launch() } catch (_: android.content.ActivityNotFoundException) {
            cancelPick()
            failed = true
        }
    }

    fun cancelPick() { if (picking) input = Input.IDLE }

    suspend fun receive(gallery: Boolean, load: suspend () -> ByteArray?, deliver: suspend (ByteArray) -> Unit) {
        if (input != (if (gallery) Input.PICKER else Input.IDLE)) return
        input = if (gallery) Input.GALLERY else Input.CAMERA
        failed = false
        try {
            val photo = load()
            if (photo != null) deliver(photo) else failed = true
        } finally {
            input = Input.IDLE
        }
    }

    val use: ImageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(android.util.Size(2560, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build()

    suspend fun take(edge: Int): ByteArray? {
        withTimeoutOrNull(5_000) { snapshotFlow { bound }.first { it } } ?: return null
        val worker = Executors.newSingleThreadExecutor()
        return try {
            suspendCancellableCoroutine { waiting ->
                use.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) = waiting.resume(image.use {
                        val buffer = it.planes[0].buffer
                        mealPhoto(ByteArray(buffer.remaining()).also(buffer::get), it.imageInfo.rotationDegrees, it.cropRect, edge)
                    })
                    override fun onError(exception: ImageCaptureException) = waiting.resume(null)
                })
            }
        } finally { worker.shutdown() }
    }
}

@Composable
internal fun rememberShutter() = rememberSaveable(
    // Android can return a picker result to a rebuilt screen. In-memory work belongs to the old one.
    saver = Saver<Shutter, Boolean>(save = { it.picking }, restore = { Shutter(it) }),
) { Shutter() }

/** What the person knows and the camera cannot see, the shutter, and a barcode typed by hand. The camera reads barcodes by itself. */
@Composable
internal fun PlateControls(plate: PlateReader, shutter: Shutter, camera: Boolean, onType: () -> Unit) {
    Row(Modifier.padding(bottom = 10.dp).clip(OF.action).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button, onClick = plate.onNote).heightIn(min = 48.dp).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.EditNote, null, Modifier.size(22.dp), tint = Color.White)
        Text(plate.note.ifEmpty { "Add a note" }, Modifier.semantics { if (plate.note.isNotEmpty()) contentDescription = "Note: ${plate.note}" }, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    ShutterRow(shutter, camera, LONG_EDGE, plate::deliver) {
        IconButton(onType, Modifier.size(56.dp)) { Icon(Icons.Rounded.Keyboard, "Type a barcode", Modifier.size(26.dp), tint = Color.White) }
    }
}

/** A photo already taken, the shutter, and whatever else the page has to offer beside it. */
@Composable
internal fun ShutterRow(shutter: Shutter, camera: Boolean, edge: Int, onPhoto: suspend (ByteArray) -> Unit, end: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = LocalFeel.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) shutter.cancelPick()
        else scope.launch(start = CoroutineStart.UNDISPATCHED) {
            shutter.receive(gallery = true, { withContext(Dispatchers.IO) { context.mealPhoto(uri, edge) } }, onPhoto)
        }
    }
    if (shutter.failed) Text("That photo couldn’t be read", Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        if (shutter.busy) Spacer(Modifier.size(56.dp))
        else IconButton({ shutter.pick { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.PhotoLibrary, "Choose a photo", Modifier.size(26.dp), tint = Color.White)
        }
        if (camera && (!shutter.busy || shutter.pressed)) ShutterButton(shutter.pressed) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                shutter.receive(gallery = false, { feel.play(Touch.KEY); shutter.take(edge) }, onPhoto)
            }
        } else Spacer(Modifier.size(76.dp))
        if (shutter.busy) Spacer(Modifier.size(56.dp)) else end()
    }
}

@Composable
private fun ShutterButton(taking: Boolean, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val held by press.collectIsPressedAsState()
    val inner by animateFloatAsState(if (held || taking) .82f else 1f, if (LocalAppMotionEnabled.current) tween(AppMotion.Quick, easing = AppMotion.EaseOut) else snap(), label = "shutter")
    val lit = OF.food
    Spacer(Modifier.size(76.dp).semantics { contentDescription = "Take photo" }.clickable(press, null, role = Role.Button, onClick = onClick).drawBehind {
        drawCircle(Color.White, size.minDimension / 2 - 2.dp.toPx(), style = Stroke(3.dp.toPx()))
        drawCircle(if (taking) lit else Color.White, (size.minDimension / 2 - 8.dp.toPx()) * inner)
    })
}
