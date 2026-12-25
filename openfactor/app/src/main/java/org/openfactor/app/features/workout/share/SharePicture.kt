package org.openfactor.app

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A finished picture on its way out: to another app, or into the phone's own pictures. A photo is a JPEG, flat colour a PNG. */
internal class SharePicture(private val image: ImageBitmap, private val photo: Boolean, private val name: String) {
    private val type = if (photo) "image/jpeg" else "image/png"
    private val file = "$name.${if (photo) "jpg" else "png"}"

    private fun write(out: OutputStream) {
        // What the layer hands over may live in graphics memory only.
        val pixels = image.asAndroidBitmap().let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
        if (!pixels.compress(if (photo) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 95, out)) throw IOException("The picture was not written")
    }

    /** Android's own sheet: every app that takes a picture is in it, and only the chosen one may read this file. */
    suspend fun sheet(context: Context): Intent = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }
        // An app may still be reading the last one, so only pictures from other days go.
        folder.listFiles { old -> old.lastModified() < System.currentTimeMillis() - DAY }?.forEach { it.delete() }
        // Its own file every time: whoever was sent the last one can still read that one, and must never find this in its place.
        val target = File.createTempFile("$name-", ".${if (photo) "jpg" else "png"}", folder)
        target.outputStream().use(::write)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }, null)
    }

    /** Needs no permission from Android 10 on; before that it is not offered. */
    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun keep(context: Context): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file)
            put(MediaStore.Images.Media.MIME_TYPE, type)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Open Factor")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No place for the picture")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("No place for the picture")).use(::write)
            // Something else was chosen while it was written: the one nobody wants any more is not shown to anybody.
            ensureActive()
            if (resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) != 1) throw IOException("The picture was not kept")
        } catch (failure: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
        uri
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        val canKeep get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
