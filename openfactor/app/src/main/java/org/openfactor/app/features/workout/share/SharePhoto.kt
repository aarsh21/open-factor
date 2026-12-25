package org.openfactor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size as PixelSize
import coil3.toBitmap
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WIDTH = (360 * ShareDensity).toInt()
private const val HEIGHT = (640 * ShareDensity).toInt()
/** Of a panorama, or a long screenshot, only the middle is kept: more than twice the picture is more than a phone has room for. */
private const val MOST = 2
/** Never more pixels than this are read, whatever the shape of the photo: it is as much as a phone's own photos have. */
internal const val LARGEST = 12_000_000.0
private const val THUMB = 132
private const val WORKERS = 4
/** Rows graded at a time. */
private const val STRIP = 64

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
    /** How often it was moved by hand: a new photo that starts in the middle was not. */
    var moves by mutableIntStateOf(0)
    /** The photo that [place] is about. */
    internal var placed: String? = null
    /** What [picture] is of. Null for no photo. */
    internal var ready by mutableStateOf<Pair<Uri, PhotoLook>?>(null)

    /** Waits until the picture is of what was asked for, and not of what was chosen before it. */
    suspend fun settled(wanted: () -> Pair<Uri, PhotoLook>?) { snapshotFlow { ready == wanted() }.first { it } }

    internal companion object {
        /** The photo is read again after the phone was turned, and stands where it was put. */
        val Saver = listSaver<SharePhoto, Any>({ shown -> listOf(shown.place.zoom, shown.place.x, shown.place.y, shown.placed.orEmpty()) }) { (zoom, x, y, of) ->
            SharePhoto().apply { place = PhotoPlace(zoom as Float, x as Float, y as Float); placed = (of as String).ifEmpty { null } }
        }
    }
}

/** Which part of a photo a picture shows: how far in, and the point of it, from 0 to 1, that is in the middle. */
internal data class PhotoPlace(val zoom: Float = 1f, val x: Float = .5f, val y: Float = .5f) {
    /** The photo in a frame of [width] by [height]: always filled, however far it was pushed. */
    fun within(photo: ImageBitmap, width: Float, height: Float): Rect {
        val scale = maxOf(width / photo.width, height / photo.height) * zoom
        // At least the frame: a rounding error short of it is an edge that shows.
        val wide = (photo.width * scale).coerceAtLeast(width)
        val high = (photo.height * scale).coerceAtLeast(height)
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
                val moved = shown.place.moved(photo, size.width.toFloat(), size.height.toFloat(), event.calculatePan(), event.calculateZoom())
                if (moved != shown.place) { shown.place = moved; shown.moves++ }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
internal fun rememberSharePhoto(photo: Uri?, look: PhotoLook, onUnreadable: () -> Unit): SharePhoto {
    val context = LocalContext.current
    val shown = rememberSaveable(saver = SharePhoto.Saver) { SharePhoto() }
    var source by remember { mutableStateOf<Pair<Uri, Bitmap>?>(null) }
    LaunchedEffect(photo) {
        source = null
        if (photo == null) { shown.picture = null; shown.looks = emptyMap(); shown.ready = null; shown.placed = null; return@LaunchedEffect }
        val read = withContext(Dispatchers.Default) { context.sharePhoto(photo) }
        if (read == null) { onUnreadable(); return@LaunchedEffect }
        shown.looks = withContext(Dispatchers.Default) {
            val small = read.cut(THUMB, THUMB * 6 / 5)
            PhotoLook.entries.associateWith { small.graded(it).asImageBitmap() }
        }
        source = photo to read
    }
    LaunchedEffect(source, look) {
        val (from, pixels) = source ?: return@LaunchedEffect
        val graded = withContext(Dispatchers.Default) { pixels.graded(look).asImageBitmap() }
        // Another photo starts in the middle, and not where the last one was pushed to.
        if (shown.placed != "$from") shown.place = PhotoPlace()
        shown.placed = "$from"
        shown.picture = graded
        shown.ready = from to look
    }
    return shown
}

/** The longer side to read a photo at: enough to fill the tallest picture whichever way up it is, and never more than there is room for. */
internal fun sideToRead(width: Int, height: Int): Int {
    if (width < 1 || height < 1) return HEIGHT * MOST
    val longer = maxOf(width, height)
    val shorter = minOf(width, height)
    var side = (longer * minOf(1.0, HEIGHT / shorter.toDouble(), sqrt(LARGEST / (longer.toDouble() * shorter)))).toInt().coerceAtLeast(1)
    // The other side is rounded to whole pixels, up at the most.
    while (side > 1 && side * ceil(side.toDouble() * shorter / longer) > LARGEST) side--
    return side
}

private fun Context.sideToRead(uri: Uri): Int {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // A photo that cannot be opened is reported by the request that needs all of it.
    runCatching { contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) } }
    return sideToRead(size.outWidth, size.outHeight)
}

/** Upright, at least as large as the tallest picture, and in memory a table can be applied to. */
internal suspend fun Context.sharePhoto(uri: Uri): Bitmap? {
    val side = sideToRead(uri)
    // Fitted, and not filled: what is outside a filled frame would be read into memory too.
    val request = ImageRequest.Builder(this).data(uri).size(side, side).maxBitmapSize(PixelSize(side, side)).scale(Scale.FIT).precision(Precision.INEXACT)
        .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
    val read = SingletonImageLoader.get(this).execute(request).image?.toBitmap() ?: return null
    return if (read.width > WIDTH * MOST || read.height > HEIGHT * MOST) read.cut(read.width.coerceAtMost(WIDTH * MOST), read.height.coerceAtMost(HEIGHT * MOST)) else read
}

/** The middle of it, filled to [width] by [height]. */
private fun Bitmap.cut(width: Int, height: Int): Bitmap {
    val from = this
    val scale = maxOf(width / from.width.toFloat(), height / from.height.toFloat())
    val place = Matrix().apply { setScale(scale, scale); postTranslate((width - from.width * scale) / 2, (height - from.height * scale) / 2) }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(from, place, Paint(Paint.FILTER_BITMAP_FLAG)) }
}

/** In strips, so a look nobody is waiting for any more stops, and only a strip of the photo is held a second time. */
private suspend fun Bitmap.graded(look: PhotoLook): Bitmap {
    val table = look.table ?: return this
    val from = this
    val graded = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    coroutineScope {
        repeat(WORKERS) { worker ->
            launch {
                val strip = IntArray(width * STRIP)
                for (top in worker * STRIP until height step WORKERS * STRIP) {
                    ensureActive()
                    val rows = minOf(STRIP, from.height - top)
                    from.getPixels(strip, 0, from.width, 0, top, from.width, rows)
                    table.grade(strip, 0, from.width * rows)
                    graded.setPixels(strip, 0, from.width, 0, top, from.width, rows)
                }
            }
        }
    }
    return graded
}
