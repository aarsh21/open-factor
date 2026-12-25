package org.openfactor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WIDTH = (360 * ShareDensity).toInt()
private const val HEIGHT = (640 * ShareDensity).toInt()
/** Of a panorama only the middle is kept: more than this is more than a phone has room for. */
private const val WIDEST = 3000
private const val THUMB = 132
private const val WORKERS = 4

/** The chosen photo as it stands in the picture. While another look is worked out the last one stays. */
@Stable
internal class SharePhoto {
    var picture by mutableStateOf<ImageBitmap?>(null)
        internal set
    /** The same photo, small, in every look. */
    var looks by mutableStateOf<Map<PhotoLook, ImageBitmap>>(emptyMap())
        internal set
    /** Pinched and moved with two fingers. */
    var place by mutableStateOf(PhotoPlace())
    internal var settled by mutableStateOf(true)

    suspend fun settled() { snapshotFlow { settled }.first { it } }
}

/** Which part of a photo a picture shows: how far in, and the point of it, from 0 to 1, that is in the middle. */
internal data class PhotoPlace(val zoom: Float = 1f, val x: Float = .5f, val y: Float = .5f) {
    /** The photo in a frame of [width] by [height]: always filled, however far it was pushed. */
    fun within(photo: ImageBitmap, width: Float, height: Float): Rect {
        val scale = maxOf(width / photo.width, height / photo.height) * zoom
        val wide = photo.width * scale
        val high = photo.height * scale
        return Rect(Offset((width / 2 - x * wide).coerceIn(width - wide, 0f), (height / 2 - y * high).coerceIn(height - high, 0f)), Size(wide, high))
    }

    fun moved(photo: ImageBitmap, width: Float, height: Float, pan: Offset, by: Float): PhotoPlace {
        val zoomed = copy(zoom = (zoom * by).coerceIn(1f, 4f))
        val now = zoomed.within(photo, width, height)
        val kept = zoomed.copy(x = (width / 2 - now.left - pan.x) / now.width, y = (height / 2 - now.top - pan.y) / now.height)
        // What was pushed past the edge is not remembered, or the way back would start with nothing moving.
        return kept.within(photo, width, height).let { kept.copy(x = (width / 2 - it.left) / it.width, y = (height / 2 - it.top) / it.height) }
    }
}

/** One finger turns the page, two move the photo. */
internal fun Modifier.placePhoto(shown: SharePhoto): Modifier = pointerInput(shown) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val photo = shown.picture
            if (photo != null && event.changes.count { it.pressed } > 1) {
                shown.place = shown.place.moved(photo, size.width.toFloat(), size.height.toFloat(), event.calculatePan(), event.calculateZoom())
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
internal fun rememberSharePhoto(photo: Uri?, look: PhotoLook, onUnreadable: () -> Unit): SharePhoto {
    val context = LocalContext.current
    val shown = remember { SharePhoto() }
    var source by remember { mutableStateOf<Pair<Uri, Bitmap>?>(null) }
    LaunchedEffect(photo) {
        if (photo == null) { source = null; shown.picture = null; shown.looks = emptyMap(); shown.settled = true; return@LaunchedEffect }
        shown.settled = false
        shown.place = PhotoPlace()
        val read = context.sharePhoto(photo)
        if (read == null) { shown.settled = true; onUnreadable(); return@LaunchedEffect }
        shown.looks = withContext(Dispatchers.Default) {
            val small = read.cut(THUMB, THUMB * 6 / 5)
            PhotoLook.entries.associateWith { small.graded(it).asImageBitmap() }
        }
        source = photo to read
    }
    LaunchedEffect(source, look) {
        val (from, pixels) = source ?: return@LaunchedEffect
        if (from != photo) return@LaunchedEffect
        shown.settled = false
        shown.picture = withContext(Dispatchers.Default) { pixels.graded(look).asImageBitmap() }
        shown.settled = true
    }
    return shown
}

/** Upright, at least as large as the tallest picture, and in memory a table can be applied to. */
private suspend fun Context.sharePhoto(uri: Uri): Bitmap? = SingletonImageLoader.get(this).execute(
    ImageRequest.Builder(this).data(uri).size(WIDTH, HEIGHT).scale(Scale.FILL).allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build(),
).image?.toBitmap()?.let { if (it.width > WIDEST) it.cut(WIDEST, it.height) else it }

/** The middle of it, filled to [width] by [height]. */
private fun Bitmap.cut(width: Int, height: Int): Bitmap {
    val from = this
    val scale = maxOf(width / from.width.toFloat(), height / from.height.toFloat())
    val place = Matrix().apply { setScale(scale, scale); postTranslate((width - from.width * scale) / 2, (height - from.height * scale) / 2) }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(from, place, Paint(Paint.FILTER_BITMAP_FLAG)) }
}

private suspend fun Bitmap.graded(look: PhotoLook): Bitmap {
    val table = look.table ?: return this
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    coroutineScope {
        val part = pixels.size / WORKERS + 1
        repeat(WORKERS) { worker -> launch { table.grade(pixels, (worker * part).coerceAtMost(pixels.size), ((worker + 1) * part).coerceAtMost(pixels.size)) } }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
