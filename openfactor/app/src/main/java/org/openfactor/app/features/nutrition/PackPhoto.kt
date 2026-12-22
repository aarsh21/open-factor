package org.openfactor.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize

/** What can be done with a pack that is being copied. */
internal class PackActions(val photograph: () -> Unit, val stop: () -> Unit, val again: () -> Unit, val connection: () -> Unit, val byHand: () -> Unit)

/** The table stays in sight above the form, so each number can be held against it. Pinched and dragged like a photo. */
@Composable
internal fun PackPhoto(picture: ImageBitmap?, height: Dp, onBack: () -> Unit, onRetake: (() -> Unit)?) {
    var zoom by remember(picture) { mutableFloatStateOf(1f) }
    var moved by remember(picture) { mutableStateOf(Offset.Zero) }
    var room by remember { mutableStateOf(Size.Zero) }
    fun place(scale: Float, by: Offset, around: Offset) {
        val image = picture ?: return
        val next = (zoom * scale).coerceIn(1f, 5f)
        val fit = maxOf(room.width / image.width, room.height / image.height)
        val spare = Offset((image.width * fit * next - room.width).coerceAtLeast(0f) / 2, (image.height * fit * next - room.height).coerceAtLeast(0f) / 2)
        val aim = around - room.center
        val to = aim - (aim - moved) * (next / zoom) + by
        moved = Offset(to.x.coerceIn(-spare.x, spare.x), to.y.coerceIn(-spare.y, spare.y))
        zoom = next
    }
    Box(Modifier.fillMaxWidth().height(height).background(OF.elevated).clipToBounds().onSizeChanged { room = it.toSize(); place(1f, Offset.Zero, room.center) }) {
        if (picture != null) Image(picture, "The nutrition table", Modifier.fillMaxSize()
            .pointerInput(picture) { detectTransformGestures { center, pan, scale, _ -> place(scale, pan, center) } }
            .pointerInput(picture) { detectTapGestures(onDoubleTap = { place(if (zoom > 1.5f) 1f / zoom else 2.5f, Offset.Zero, it) }) }
            // Covers the strip itself, and lets go of what falls outside only here, so a drag can bring it in.
            .graphicsLayer {
                val fit = maxOf(size.width / picture.width, size.height / picture.height) / minOf(size.width / picture.width, size.height / picture.height)
                scaleX = zoom * fit; scaleY = zoom * fit
                translationX = moved.x; translationY = moved.y
            }, contentScale = ContentScale.Fit)
        IconButton(onBack, Modifier.padding(10.dp).clip(CircleShape).background(OF.background)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        if (onRetake != null) IconButton(onRetake, Modifier.align(Alignment.TopEnd).padding(10.dp).clip(CircleShape).background(OF.background)) { Icon(Icons.Rounded.PhotoCamera, "Photograph it again") }
    }
}

/** What became of the photo, in the page's own voice. */
@Composable
internal fun PackAnswer(scan: LabelScan, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
    val who = scan.by.ifEmpty { "the provider" }
    val problem = scan.problem.takeIf { scan.phase == MealPhase.FAILED }
    Text(when {
        problem != null -> problem.title(who).replaceFirstChar(Char::uppercase)
        scan.phase == MealPhase.READING -> "Reading"
        scan.noTable -> "No nutrition table found"
        else -> "Check it with the pack"
    }, Modifier.semantics { heading() }, style = PosterTitle.copy(fontSize = 36.sp))
    val detail = when {
        problem != null -> problem.detail(who)
        scan.phase == MealPhase.READING -> if (scan.by.isEmpty()) "" else "Sent to ${scan.by}"
        scan.noTable -> ""
        else -> "Copied by $who"
    }
    Text(detail, Modifier.padding(top = 2.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge)
    if (scan.cut && !scan.noTable) Text("The answer broke off, so a line may be missing", Modifier.padding(top = 2.dp), color = OF.foodMark, style = MaterialTheme.typography.bodyMedium)
}

/** The one thing to do next: stop, put it right, or nothing because the form itself is next. */
@Composable
internal fun PackFoot(scan: LabelScan, on: PackActions) {
    when {
        scan.phase == MealPhase.READING -> QuietAction("Stop", null, on.stop, Modifier.fillMaxWidth().heightIn(min = 52.dp))
        else -> {
            when {
                scan.noTable -> PrimaryAction("Photograph it again", on.photograph)
                scan.problem == AiProblem.KEY || scan.problem == AiProblem.LOST_KEY -> PrimaryAction("Change the key", on.connection)
                scan.problem?.inSettings == true -> PrimaryAction("Choose a model", on.connection)
                else -> PrimaryAction("Try again", on.again)
            }
            QuietAction("Type it in", null, on.byHand, Modifier.fillMaxWidth())
        }
    }
}
