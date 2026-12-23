package org.openfactor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Enough to tell dal from sambar, and small enough to send over a weak connection. */
internal const val LONG_EDGE = 1280
/** Small print in a table has to stay apart. */
internal const val PRINT_EDGE = 2000
private const val MOST_BYTES = 40_000_000

/**
 * The picture that is sent, drawn anew: smaller, upright, and with nothing from the original file but its pixels. No
 * place, time or phone goes with it. Null when it is not a picture this phone can read.
 */
internal fun mealPhoto(original: ByteArray, turned: Int? = null, crop: Rect? = null, edge: Int = LONG_EDGE): ByteArray? = try {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(original, 0, original.size, it) }
    if (size.outWidth <= 0 || size.outHeight <= 0) null else {
        val part = crop?.let { Rect(it) }?.takeIf { it.intersect(0, 0, size.outWidth, size.outHeight) && it.width() > 0 && it.height() > 0 } ?: Rect(0, 0, size.outWidth, size.outHeight)
        val sample = Integer.highestOneBit((maxOf(part.width(), part.height()) / edge).coerceAtLeast(1))
        BitmapFactory.decodeByteArray(original, 0, original.size, BitmapFactory.Options().apply { inSampleSize = sample })?.let { pixels ->
            drawn(pixels, part, pixels.width.toFloat() / size.outWidth, turned ?: original.rotation(), edge).also { pixels.recycle() }
        }
    }
} catch (_: OutOfMemoryError) { null } catch (_: IllegalArgumentException) { null }

private fun drawn(pixels: Bitmap, part: Rect, sampled: Float, turned: Int, edge: Int): ByteArray {
    val scale = (edge / (maxOf(part.width(), part.height()) * sampled)).coerceAtMost(1f)
    val width = part.width() * sampled * scale
    val height = part.height() * sampled * scale
    val sideways = turned % 180 != 0
    val page = Bitmap.createBitmap((if (sideways) height else width).toInt().coerceAtLeast(1), (if (sideways) width else height).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val place = Matrix().apply {
        postTranslate(-part.left * sampled, -part.top * sampled)
        postScale(scale, scale)
        postTranslate(-width / 2, -height / 2)
        postRotate(turned.toFloat())
        postTranslate(page.width / 2f, page.height / 2f)
    }
    Canvas(page).run { drawColor(Color.WHITE); drawBitmap(pixels, place, Paint(Paint.FILTER_BITMAP_FLAG)) }
    return ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.JPEG, 82, it); page.recycle() }.toByteArray()
}

@Suppress("DEPRECATION")
private fun ByteArray.rotation(): Int = runCatching {
    when (ExifInterface(inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }
}.getOrDefault(0)

/** A picture chosen from the phone. Only this one is read; the app cannot see the rest. */
internal fun Context.mealPhoto(uri: Uri, edge: Int = LONG_EDGE): ByteArray? = runCatching { contentResolver.openInputStream(uri)?.use { it.upTo(MOST_BYTES) } }.getOrNull()?.let { mealPhoto(it, edge = edge) }

private fun InputStream.upTo(most: Int): ByteArray? {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return bytes.toByteArray()
        bytes.write(buffer, 0, count)
        if (bytes.size() > most) return null
    }
}
