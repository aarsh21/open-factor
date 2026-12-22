package org.openfactor.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import org.json.JSONObject

/**
 * The one meal that is not logged yet, with its photo, outside the log and outside every backup. Both are deleted when
 * the meal is logged or thrown away, and anything left behind is deleted after a day.
 */
internal class MealKeep(context: Context) {
    private val folder = File((context.applicationContext ?: context).noBackupFilesDir, "meal-draft")
    private val record = AtomicFile(File(folder, "meal.json"))
    private val picture = AtomicFile(File(folder, "photo.jpg"))

    class Kept(val draft: MealDraft, val photo: ByteArray?)

    @Synchronized fun load(now: Long): Kept? = try {
        if (!folder.isDirectory) null else {
            val draft = MealDraft.fromJson(JSONObject(String(record.readFully()))).reopened()
            require(now - draft.startedAt in 0..DAY)
            Kept(draft, if (draft.photo) picture.readFully() else null)
        }
    } catch (_: Exception) { clear(); null }

    /** False when there was no room. The meal is still on the screen, so nothing stops because of it. */
    @Synchronized fun save(draft: MealDraft): Boolean = record.put(draft.json().toString().toByteArray())
    @Synchronized fun savePhoto(photo: ByteArray): Boolean = picture.put(photo)
    @Synchronized fun clear() { folder.deleteRecursively() }

    private fun AtomicFile.put(bytes: ByteArray): Boolean = try {
        folder.mkdirs()
        val output = startWrite()
        try { output.write(bytes); finishWrite(output); true } catch (_: IOException) { failWrite(output); false }
    } catch (_: IOException) { false }

    private companion object { const val DAY = 24 * 60 * 60 * 1000L }
}
