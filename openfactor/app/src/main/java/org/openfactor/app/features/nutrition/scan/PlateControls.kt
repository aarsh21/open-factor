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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The camera also takes a photo of a meal once somebody can read it. [reader] is who, [note] what will be said along with it. */
internal class PlateReader(val reader: String, val note: String, val onNote: () -> Unit, val onPhoto: (ByteArray) -> Unit)

/** One photo, in memory only. It never becomes a file in the phone's gallery. */
@Stable
internal class Shutter {
    var pressed by mutableStateOf(false)
    /** The camera can take a picture. Somebody quicker than the camera is only kept waiting, not told that it failed. */
    var open by mutableStateOf(false)
    val use: ImageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(android.util.Size(2560, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build()

    suspend fun take(edge: Int): ByteArray? {
        withTimeoutOrNull(5_000) { snapshotFlow { open }.first { it } } ?: return null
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
internal fun rememberShutter() = remember { Shutter() }

/** What the person knows and the camera cannot see, the shutter, and a barcode typed by hand. The camera reads barcodes by itself. */
@Composable
internal fun PlateControls(plate: PlateReader, shutter: Shutter?, onType: () -> Unit) {
    Row(Modifier.padding(bottom = 10.dp).clip(OF.action).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button, onClick = plate.onNote).heightIn(min = 48.dp).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.EditNote, null, Modifier.size(22.dp), tint = Color.White)
        Text(plate.note.ifEmpty { "Add a note" }, Modifier.semantics { if (plate.note.isNotEmpty()) contentDescription = "Note: ${plate.note}" }, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    ShutterRow(shutter, LONG_EDGE, plate.onPhoto) {
        IconButton(onType, Modifier.size(56.dp)) { Icon(Icons.Rounded.Keyboard, "Type a barcode", Modifier.size(26.dp), tint = Color.White) }
    }
}

/** A photo already taken, the shutter, and whatever else the page has to offer beside it. */
@Composable
internal fun ShutterRow(shutter: Shutter?, edge: Int, onPhoto: (ByteArray) -> Unit, end: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = LocalFeel.current
    var failed by remember { mutableStateOf(false) }
    // Without a camera the page already says so.
    val usable by rememberUpdatedState(shutter != null)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val photo = withContext(Dispatchers.IO) { context.mealPhoto(uri, edge) }
            failed = photo == null
            photo?.let(onPhoto)
        }
    }
    fun take(with: Shutter) {
        if (with.pressed) return
        with.pressed = true
        failed = false
        feel.play(Touch.KEY)
        scope.launch {
            val photo = with.take(edge)
            failed = photo == null && usable
            if (photo != null) onPhoto(photo) else with.pressed = false
        }
    }
    if (failed) Text("That photo couldn’t be read", Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.PhotoLibrary, "Choose a photo", Modifier.size(26.dp), tint = Color.White)
        }
        if (shutter != null) ShutterButton(shutter.pressed) { take(shutter) } else Spacer(Modifier.size(76.dp))
        end()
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
