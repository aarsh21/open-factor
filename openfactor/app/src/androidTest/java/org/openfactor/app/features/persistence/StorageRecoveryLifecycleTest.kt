package org.openfactor.app

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageRecoveryLifecycleTest {
    private class Fixture(val context: Context, val name: String, val archive: File, val photos: ProgressPhotoStore) {
        fun store() = WorkoutStore(context, name)
        val prefs get() = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val recoveryPrefs get() = context.getSharedPreferences("${name}_recovery", Context.MODE_PRIVATE)
        fun primaryHistoryKey(): String = JSONObject(prefs.getString("data", null)!!).getString("storageHistory")
    }

    private fun withFixture(test: (Fixture) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "storage-recovery-lifecycle-${newId()}"
        val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
        val archive = File(context.filesDir, "workout-history/$hash")
        val photoRoot = File(context.cacheDir, "recovery-photos-${newId()}").apply { check(mkdirs()) }
        try { test(Fixture(context, name, archive, ProgressPhotoStore(isolated(context, photoRoot)))) }
        finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences("${name}_recovery")
            archive.deleteRecursively()
            copiesOf(archive).deleteRecursively()
            photoRoot.deleteRecursively()
        }
    }

    private fun isolated(context: Context, root: File) = object : ContextWrapper(context) {
        override fun getNoBackupFilesDir() = root
    }

    private fun history(count: Int) = List(count) { index ->
        Workout(id = "w-$index", name = "Workout $index", startedAt = 1_700_000_000_000L + index * 86_400_000L,
            finishedAt = 1_700_003_600_000L + index * 86_400_000L)
    }

    private fun export(store: WorkoutStore, photos: ProgressPhotoStore? = null): Pair<ByteArray, Set<String>> {
        val output = ByteArrayOutputStream()
        val digests = store.exportRecovery(output) { zip -> photos?.exportRecoveryPhotos(zip) }
        return output.toByteArray() to digests
    }

    @Test fun damagedSharedHistoryKeepsOtherRecordsFlagsRecoveryAndNeverOverwritesTheOriginal() = withFixture { f ->
        val known = AppData(history = history(3), active = Workout(name = "Live"),
            gyms = listOf(GymProfile(name = "Home gym")), preferences = Preferences(pounds = true))
        f.store().save(known)
        assertEquals(known, f.store().load()) // Checkpoint now references the same history archive.
        val raw = f.prefs.getString("data", null)!!
        val key = f.primaryHistoryKey()
        damageWithItsCopy(f.archive, key, "damaged history bytes")
        val recovering = f.store()
        val loaded = recovering.load()
        assertEquals(known.copy(history = emptyList()), loaded)
        assertEquals(StorageRecovery(restoredPreviousData = false, originalCount = 1, historyUnavailable = true), recovering.recovery())
        assertNull(recovering.recoveryPhotoReferences())
        recovering.save(loaded.copy(preferences = loaded.preferences.copy(restSeconds = 90)))
        assertTrue(File(f.archive, "$key.json").isFile)
        val restarted = f.store()
        assertEquals(90, restarted.load().preferences.restSeconds)
        val (zip, _) = export(restarted)
        val entries = unzip(zip)
        assertEquals(raw, entries["original-${StorageRecoverySnapshot.digest(raw.toByteArray())}.json"]?.toString(Charsets.UTF_8))
        assertEquals("damaged history bytes", entries["history/$key.json"]?.toString(Charsets.UTF_8))
        // The only copy of the history is damaged: Restore refuses rather than restoring an empty history.
        assertThrows(IllegalArgumentException::class.java) { f.photos.prepare(zip.inputStream()).close() }
    }

    @Test fun confirmedExportRetiresOnlyExportedOriginalsThenResumesPruningAndPhotoCleanup() = withFixture { f ->
        f.store().save(AppData(history = history(1)))
        f.store().load()
        f.store().save(AppData(history = history(2)))
        val keys = f.archive.list()!!.toSet()
        assertEquals(2, keys.size)
        keys.forEach { damageWithItsCopy(f.archive, it.removeSuffix(".json")) }
        val recovering = f.store()
        val loaded = recovering.load()
        assertEquals(StorageRecovery(false, originalCount = 2, historyUnavailable = true), recovering.recovery())
        recovering.save(loaded)
        assertEquals(keys, f.archive.list()!!.toSet())
        assertEquals(loaded, f.store().load()) // Refreshes the checkpoint to the history-free snapshot.
        val store = f.store()
        val (_, exported) = export(store)
        assertEquals(2, exported.size)
        // An original preserved after that export is not retired by it.
        assertTrue(f.prefs.edit().putString("data", "{\"schemaVersion\":99}").commit())
        val later = f.store()
        later.load()
        assertEquals(3, later.recovery()!!.originalCount)
        assertTrue(later.completeRecoveryExport(exported))
        assertEquals(1, later.recovery()!!.originalCount)
        assertNull(later.recoveryPhotoReferences())
        assertTrue(later.discardRecovery())
        assertNull(later.recovery())
        assertFalse(later.hasRecoveryPayloads())
        assertNotNull(later.recoveryPhotoReferences())
        assertTrue("Pruning resumed after the originals were retired", f.archive.list().orEmpty().isEmpty())
        assertTrue(copiesOf(f.archive).list().orEmpty().isEmpty())
    }

    /** Once an export succeeds, the originals and their files are removed. One that lacks a file must not. */
    @Test fun anExportThatCannotReadAFileFailsAndKeepsEverything() = withFixture { f ->
        val food = FoodEntry("dal", java.time.LocalDate.of(2026, 1, 2), Meal.LUNCH, FoodServing.quick("Dal", Nutrients.of(300.0, 12.0, 40.0, 9.0)), loggedAt = 1_000)
        f.store().save(AppData(history = history(2)))
        f.store().load()
        val known = AppData(history = history(2), nutrition = NutritionLog(listOf(food)))
        f.store().save(known)
        val month = File(f.archive, "${JSONObject(f.prefs.getString("data", null)!!).getJSONObject("storageFood").getString("2026-01")}.json")
        val bytes = month.readBytes()
        assertTrue(month.setReadable(false))
        val recovering = f.store()
        recovering.save(recovering.load().copy(preferences = Preferences(pounds = true)))
        assertThrows(java.io.IOException::class.java) { export(recovering) }
        assertTrue(recovering.hasRecoveryPayloads())
        assertTrue(month.setReadable(true))
        val (zip, _) = export(recovering)
        assertArrayEquals(bytes, unzip(zip)["history/${month.name}"])
        f.photos.prepare(zip.inputStream()).use { assertEquals(known, it.data) }
        // A file of workouts that cannot be read is exported from its copy.
        assertTrue(File(f.archive, "${f.primaryHistoryKey()}.json").setReadable(false))
        assertEquals(unzip(zip).keys, unzip(export(recovering).first).keys)
    }

    /** One archive that both snapshots need is gone, and the newer one doesn't name its workouts properly either. */
    @Test fun theOlderSnapshotFillsInWhereTheListOfTheNewerOneIsDamaged() = withFixture { f ->
        val food = FoodEntry("dal", java.time.LocalDate.of(2026, 1, 2), Meal.LUNCH, FoodServing.quick("Dal", Nutrients.of(300.0, 12.0, 40.0, 9.0)), loggedAt = 1_000)
        val known = AppData(history = history(100).reversed(), nutrition = NutritionLog(listOf(food)))
        f.store().save(known)
        assertEquals(known, f.store().load())
        f.store().save(known.copy(preferences = Preferences(pounds = true)))
        val json = JSONObject(f.prefs.getString("data", null)!!)
        assertTrue(File(f.archive, "${json.getJSONObject("storageFood").getString("2026-01")}.json").delete())
        json.put("storageHistory", "not a digest").remove("storageHistoryChecksum")
        assertTrue(f.prefs.edit().putString("data", json.toString()).commit())
        val recovering = f.store()
        val loaded = recovering.load()
        assertEquals(known.history, loaded.history)
        assertTrue("with the newest settings", loaded.preferences.pounds)
        assertTrue(recovering.recovery()!!.historyUnavailable)
    }

    @Test fun restoreAcceptsTheRecoveryExportIncludingItsHistoryAndPhotos() = withFixture { f ->
        val bitmap = Bitmap.createBitmap(17, 23, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        val reference = f.photos.attach(bytes.inputStream())
        val known = AppData(history = history(2), progressPhotos = listOf(ProgressPhotoRecord(photos = mapOf(PhotoPosition.FRONT to reference))))
        f.store().save(known)
        assertEquals(known, f.store().load())
        assertTrue(f.prefs.edit().remove("data").commit()) // The checkpoint becomes the preserved original.
        val recovering = f.store()
        assertEquals(known, recovering.load())
        val (zip, _) = export(recovering, f.photos)
        assertTrue(unzip(zip).containsKey("photos/$reference"))
        val otherDevice = File(f.context.cacheDir, "recovery-restore-${newId()}").apply { check(mkdirs()) }
        try {
            val photos = ProgressPhotoStore(isolated(f.context, otherDevice))
            photos.prepare(zip.inputStream()).use { prepared ->
                assertEquals(known, prepared.data)
                prepared.install()
            }
            assertArrayEquals(bytes, photos.file(reference).readBytes())
            // An export without photos still restores the training data; missing photos are dropped.
            val (bare, _) = export(recovering)
            ProgressPhotoStore(isolated(f.context, File(otherDevice, "empty").apply { mkdirs() })).prepare(bare.inputStream()).use {
                assertEquals(known.copy(progressPhotos = emptyList()), it.data)
            }
        } finally { otherDevice.deleteRecursively() }
    }

    @Test fun loadActiveReadsOnlyThePrimaryMetadataWithoutRepairingAnything() = withFixture { f ->
        assertNull(f.store().loadActive())
        val active = Workout(name = "Resting", restUntil = 1_900_000_000_000)
        f.store().save(AppData(active = active, history = history(5)))
        assertEquals(active, f.store().loadActive())
        // No history archive read: removing it does not matter, and nothing is preserved or flagged.
        f.archive.deleteRecursively()
        val store = f.store()
        assertEquals(active, store.loadActive())
        assertNull(store.recovery())
        assertFalse(f.recoveryPrefs.contains("data_last_good"))
        val moved = active.copy(name = "Moved on")
        f.store().save(AppData(active = moved))
        assertEquals(moved, f.store().loadActive())
        // An unreadable primary falls back to the startup checkpoint's metadata, read-only.
        f.store().load()
        assertTrue(f.prefs.edit().putString("data", "not JSON").commit())
        assertEquals(moved, f.store().loadActive())
        assertEquals("not JSON", f.prefs.getString("data", null))
        assertFalse(f.store().hasRecoveryPayloads())
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes())
            }
        }
    }
}
