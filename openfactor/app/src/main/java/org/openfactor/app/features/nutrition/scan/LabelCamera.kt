package org.openfactor.app

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

private class PackFront(val bytes: ByteArray, val picture: ImageBitmap?)
private val ThumbShape = RoundedCornerShape(12.dp)

/** Two photos, one after the other: whose pack it is, and what is in it. The first can be skipped or taken again. */
@Composable
internal fun LabelCamera(onClose: () -> Unit, onRead: (front: ByteArray?, table: ByteArray) -> Unit) {
    val access = rememberCameraAccess()
    val shutter = rememberShutter()
    var capture by remember { mutableStateOf<PackCapture>(PackCapture.Front) }
    val second = capture as? PackCapture.Table
    val table = second != null
    val front = second?.front
    val landed = second?.landed == true
    var thumb by remember { mutableStateOf<Rect?>(null) }
    fun back() { if (table) { capture = PackCapture.Front; thumb = null } else onClose() }
    CameraPage("Pack camera", "Close camera", access, ::back, shutter, null) {
        Column(Modifier.align(Alignment.BottomCenter).cameraFoot(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val motion = LocalAppMotionEnabled.current
            AnimatedContent(table, Modifier.fillMaxWidth(), {
                if (motion) fadeIn(tween(AppMotion.Step, AppMotion.Quick)) + slideInVertically(tween(AppMotion.Step, AppMotion.Quick, AppMotion.EaseOut)) { it / 4 } togetherWith fadeOut(tween(AppMotion.Quick))
                else EnterTransition.None togetherWith ExitTransition.None
            }, label = "pack step") { second ->
                FitText(if (second) "Nutrition table" else "Front of the pack", PosterTitle.copy(fontSize = 44.sp), Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, Color.White)
            }
            if (!access.live) CameraNeeded(access, "Use the camera", "Both photos are sent to the AI you connected and are not kept.", "Choose photos you already have.")
            ShutterRow(shutter, access.live, if (table) PRINT_EDGE else LONG_EDGE, { photo ->
                if (table) onRead(front?.bytes, photo)
                else {
                    val taken = PackFront(photo, BitmapFactory.decodeByteArray(photo, 0, photo.size)?.asImageBitmap())
                    capture = PackCapture.Table(taken, !motion)
                }
            }) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    val taken = front
                    if (!table) TextButton({ capture = PackCapture.Table(null, true) }, contentPadding = PaddingValues(0.dp)) { Text("Skip", color = Color.White, maxLines = 1, softWrap = false) }
                    else if (taken?.picture != null) Image(taken.picture, null, Modifier.size(56.dp).onPlaced { thumb = it.boundsInRoot() }.graphicsLayer { alpha = if (landed) 1f else 0f }.clip(ThumbShape)
                        .semantics { contentDescription = "Take the front again" }.clickable(role = Role.Button, onClick = ::back), contentScale = ContentScale.Crop)
                }
            }
        }
        val taken = front?.picture
        if (taken != null && !landed) Landing(taken, { thumb }) { if (capture === second) capture = second.copy(landed = true) }
    }
}

/** The photo just taken goes where it is kept, so the empty camera is seen to ask for the next one. */
@Composable
private fun Landing(picture: ImageBitmap, to: () -> Rect?, onLanded: () -> Unit) {
    val way = remember { Animatable(0f) }
    LaunchedEffect(Unit) { way.animateTo(1f, tween(AppMotion.Surface, easing = AppMotion.Drawer)); onLanded() }
    Image(picture, null, Modifier.layout { measurable, room ->
        val end = to() ?: Rect(0f, 0f, room.maxWidth.toFloat(), room.maxHeight.toFloat())
        val at = way.value
        val width = lerp(room.maxWidth.toFloat(), end.width, at).roundToInt()
        val height = lerp(room.maxHeight.toFloat(), end.height, at).roundToInt()
        val placed = measurable.measure(Constraints.fixed(width, height))
        layout(room.maxWidth, room.maxHeight) { placed.place(lerp(0f, end.left, at).roundToInt(), lerp(0f, end.top, at).roundToInt()) }
    }.graphicsLayer { shape = RoundedCornerShape((12 * way.value).dp); clip = true }, contentScale = ContentScale.Crop)
}

private sealed interface PackCapture {
    data object Front : PackCapture
    data class Table(val front: PackFront?, val landed: Boolean) : PackCapture
}
