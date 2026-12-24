package org.openfactor.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** What the released 0.22.1 brought back after damage, every later version has to bring back too. */
@RunWith(AndroidJUnit4::class)
class ArchiveProtectionTest {
    private class Fixture(val context: Context, val name: String, val directory: File) {
        var free = 0L
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val snapshot get() = JSONObject(prefs.getString("data", null)!!)
        val workouts get() = snapshot.get("storageHistory").let { if (it is JSONArray) List(it.length()) { at -> it.getString(at) } else listOf(it.toString()) }
        fun month(month: String): String = snapshot.getJSONObject("storageFood").getString(month)
        fun store() = WorkoutStore(context, name)
        fun file(key: String) = File(directory, "$key.json")
        fun copy(key: String) = File(copiesOf(directory), "$key.json")

        /** The way versions up to 0.22.1 kept it: every workout in one file, which the startup checkpoint names as well. */
        fun openedFrom0221(history: List<Workout>): String {
            val bytes = DataCodec.encodeHistory(history).toByteArray()
            val key = StorageRecoverySnapshot.digest(bytes)
            check(directory.mkdirs())
            file(key).writeBytes(bytes)
            check(prefs.edit().putString("data", DataCodec.document(AppData()).put("storageHistory", key).toString()).commit())
            return key
        }
    }

    private fun withFixture(test: (Fixture) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "archive-protection-${newId()}"
        val directory = File(context.filesDir, "workout-history/${StorageRecoverySnapshot.digest(name.toByteArray())}")
        try { test(Fixture(context, name, directory)) }
        finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences("${name}_recovery")
            listOf(directory, copiesOf(directory)).forEach { it.setExecutable(true); it.setReadable(true); it.deleteRecursively() }
        }
    }

    private fun history(count: Int) = List(count) { index ->
        Workout(id = "w-$index", name = "Workout $index", startedAt = 1_700_000_000_000L + index * 86_400_000L,
            finishedAt = 1_700_003_600_000L + index * 86_400_000L)
    }.reversed()

    private fun eaten(id: String, month: Int) = FoodEntry(id, LocalDate.of(2026, month, 2), Meal.LUNCH,
        FoodServing.quick("Dal", Nutrients.of(300.0, 12.0, 40.0, 9.0)), loggedAt = month * 1_000L)

    private fun export(store: WorkoutStore): Map<String, ByteArray> {
        val bytes = ByteArrayOutputStream().also { store.exportRecovery(it) }.toByteArray()
        return buildMap { ZipInputStream(bytes.inputStream()).use { zip -> while (true) put((zip.nextEntry ?: break).name, zip.readBytes()) } }
    }

    @Test fun aCompleteButOlderCheckpointDoesNotHideWhatWasSavedSince() {
        for (checkpointNeedsItsCopy in listOf(true, false)) withFixture { f ->
            val first = history(1)
            f.store().save(AppData(history = first))
            assertEquals(first, f.store().load().history)
            val old = f.workouts.single()
            val (january, february) = eaten("jan", 1) to eaten("feb", 2)
            f.store().save(AppData(history = history(2), nutrition = NutritionLog(listOf(january, february)), preferences = Preferences(pounds = true)))
            f.file(f.month("2026-02")).writeText("damaged")
            if (checkpointNeedsItsCopy) f.file(old).writeText("damaged")
            val recovering = f.store()
            val loaded = recovering.load()
            assertEquals(AppData(history = history(2), nutrition = NutritionLog(listOf(january)), preferences = Preferences(pounds = true)), loaded)
            assertNotNull("the person is told", recovering.recovery())
            recovering.save(loaded.copy(preferences = Preferences()))
            assertEquals(loaded.copy(preferences = Preferences()), f.store().load())
        }
    }

    @Test fun aListOfFoodThatWasLostIsFilledFromTheCheckpoint() = withFixture { f ->
        val known = AppData(history = history(2), nutrition = NutritionLog(listOf(eaten("jan", 1))))
        f.store().save(known)
        assertEquals(known, f.store().load())
        f.store().save(known.copy(history = history(3)))
        assertTrue(f.prefs.edit().putString("data", f.snapshot.put("storageFood", JSONObject()).toString()).commit())
        assertEquals(known.copy(history = history(3)), f.store().load())
    }

    /** The saved history and its checkpoint share the files of past years. Without copies, one damaged file would cost both. */
    @Test fun whereNoCopyCanBeKeptTheWholeHistoryIsWrittenOnceMore() = withFixture { f ->
        val old = f.openedFrom0221(history(64))
        copiesOf(f.directory).writeText("in the way")
        val store = f.store()
        assertEquals(history(64), store.load().history)
        store.save(AppData(history = history(65)))
        assertFalse(old in f.workouts)
        assertTrue(f.file(old).delete())
        assertEquals(history(65), f.store().load().history)
        assertNull(f.store().recovery())
        // The other way round, the checkpoint is what is left.
        store.save(AppData(history = history(66)))
        f.workouts.forEach { assertTrue(f.file(it).delete()) }
        assertEquals(history(65), f.store().load().history)
        // As soon as there can be copies again, only a few weeks are written.
        assertTrue(copiesOf(f.directory).delete())
        f.store().run { save(load().copy(history = history(67))) }
        assertTrue(f.workouts.size > 1)
        assertTrue(f.workouts.all { f.file(it).isFile && f.copy(it).isFile })
    }

    /** Divided the same way again, the history arrives at files of the same names: those that the checkpoint relies on. */
    @Test fun aHistoryThatIsDividedAgainSharesNoFileWithTheCheckpointWithoutCopies() = withFixture { f ->
        f.store().save(AppData(history = history(200)))
        copiesOf(f.directory).run { deleteRecursively(); writeText("in the way") }
        val store = f.store()
        assertEquals(history(200), store.load().history)
        val checkpoint = f.workouts.toSet()
        store.save(AppData(history = history(201)))
        assertEquals(emptySet<String>(), checkpoint intersect f.workouts.toSet())
        val corrected = history(201).map { if (it.id == "w-60") it.copy(notes = "Corrected") else it }
        store.save(AppData(history = corrected))
        assertEquals(emptySet<String>(), checkpoint intersect f.workouts.toSet())
        checkpoint.forEach { assertTrue(f.file(it).delete()) }
        assertEquals(corrected, f.store().load().history)
        assertNull(f.store().recovery())
    }

    /** A full phone that refuses to save. With [relief], it has room again as soon as the store looks for some. */
    private fun Fixture.crowded(relief: Boolean = true, block: (WorkoutStore) -> Unit) {
        val inTheWay = listOf("xml", "xml.bak").map { File(context.dataDir, "shared_prefs/$name.$it") }
        val store = WorkoutStore(context, name) { if (relief) inTheWay.forEach { it.deleteRecursively() }; free }
        store.load()
        inTheWay.forEach { it.delete(); check(File(it, "something").mkdirs()) }
        try { block(store) } finally { inTheWay.filter { it.isDirectory }.forEach { it.deleteRecursively() } }
    }

    @Test fun whatIsOnlyThereForSafetyMakesWayForASaveThatDoesNotFit() {
        for (copiesFail in listOf(false, true)) withFixture { f ->
            val old = f.openedFrom0221(history(64))
            if (copiesFail) copiesOf(f.directory).writeText("in the way")
            f.crowded { store ->
                store.save(AppData(history = history(65)))
                assertEquals("neither copies nor the whole history once more", 2, f.directory.list()!!.size)
                assertTrue(copiesOf(f.directory).list().orEmpty().isEmpty())
                assertTrue(old in f.workouts)
                assertEquals(history(65), f.store().load().history)
                copiesOf(f.directory).delete()
                store.save(AppData(history = history(66)))
                assertTrue("the next change tries again", f.workouts.all { f.file(it).isFile && f.copy(it).isFile })
                assertEquals(history(66), f.store().load().history)
            }
        }
    }

    @Test fun aSaveThatFailsWithRoomToSpareKeepsEveryCopy() = withFixture { f ->
        f.openedFrom0221(history(64))
        val store = f.store()
        store.load()
        store.save(AppData(history = history(65)))
        val copies = copiesOf(f.directory).list()!!.toSet()
        whileUnwritable(f.context, f.name) {
            assertThrows(IOException::class.java) { store.save(AppData(history = history(65), preferences = Preferences(pounds = true))) }
        }
        assertEquals(copies, copiesOf(f.directory).list()!!.toSet())
        assertEquals(history(65), f.store().load().history)
    }

    @Test fun whatWasRefusedIsKeptTwiceWithTheNextWorkout() = withFixture { f ->
        f.openedFrom0221(history(64))
        f.crowded { store ->
            val known = AppData(history = history(65))
            store.save(known)
            store.save(known.copy(preferences = Preferences(pounds = true)))
            assertFalse("settings do not wait for copies", f.workouts.any { f.copy(it).exists() })
            store.save(AppData(history = history(66)))
            assertTrue(f.workouts.all { f.copy(it).isFile })
        }
    }

    @Test fun whatWasRemovedForRoomIsBackWithTheFirstSaveThatFindsPlenty() = withFixture { f ->
        f.store().save(AppData(history = history(65)))
        f.crowded { store ->
            val known = store.load()
            store.save(known.copy(preferences = Preferences(pounds = true)))
            assertFalse(f.workouts.any { f.copy(it).exists() })
            f.free = 1L shl 30
            store.save(known)
            assertTrue(f.workouts.size > 1 && f.workouts.all { f.copy(it).isFile })
        }
    }

    /** What makes room and what tries again never takes a damaged file for a good one. */
    @Test fun aRefusedSaveNeverCostsTheOnlyGoodCopy() = withFixture { f ->
        f.store().save(AppData(history = history(65)))
        f.crowded { store ->
            val known = store.load()
            val damaged = f.workouts.last()
            f.file(damaged).writeText("damaged")
            store.save(known.copy(preferences = Preferences(pounds = true)))
            assertEquals("only the copy that is needed stays", listOf("$damaged.json"), copiesOf(f.directory).list()!!.toList())
            f.free = 1L shl 30
            store.save(known)
            assertEquals(known, f.store().load())
            store.save(AppData(history = history(66)))
            assertTrue(f.workouts.all { f.file(it).isFile && f.copy(it).isFile })
            assertEquals(history(66), f.store().load().history)
            assertNull(f.store().recovery())
        }
    }

    /** The food could not be written after the workout was: the next save still looks after both, whatever happened since. */
    @Test fun aSaveThatBrokeOffInTheMiddleIsStillProtectedByTheNext() = listOf(false, true).forEach { damaged -> withFixture { f ->
        val old = f.openedFrom0221(history(64))
        val store = f.store()
        store.load()
        val both = AppData(history = history(65), nutrition = NutritionLog(listOf(eaten("jan", 1))))
        val month = File(f.directory, "${StorageRecoverySnapshot.digest(NutritionCodec.encodeEntries(both.nutrition.entries).toString().toByteArray())}.json")
        val inTheWay = listOf("", ".bak", ".new").map { File(month.path + it) }.onEach { check(File(it, "something").mkdirs()) }
        assertThrows(IOException::class.java) { store.save(both) }
        inTheWay.forEach { it.deleteRecursively() }
        if (damaged) f.file(old).writeText("damaged")
        store.save(both)
        if (!damaged) assertTrue(f.workouts.all { f.copy(it).isFile })
        assertEquals(both, f.store().load())
    } }

    /** A history in one file, written again because it was missing, is not one that is only there for safety. */
    @Test fun aRefusedSaveNeverRemovesTheOnlyFile() = withFixture { f ->
        val old = f.openedFrom0221(history(32))
        copiesOf(f.directory).writeText("in the way")
        f.crowded(relief = false) { store ->
            assertTrue(f.file(old).delete())
            assertThrows(IOException::class.java) { store.save(AppData(history = history(32), preferences = Preferences(pounds = true))) }
            assertTrue(f.file(old).isFile)
            assertEquals(history(32), f.store().load().history)
        }
    }

    @Test fun aSaveThatFailsForAnotherReasonThanRoomKeepsEveryCopy() = withFixture { f ->
        val store = WorkoutStore(f.context, f.name) { 0L }
        try {
            store.save(AppData(history = history(65)))
            val known = store.load()
            store.connect("session", known)
            val copies = copiesOf(f.directory).list()!!.toSet()
            assertTrue(copies.isNotEmpty())
            assertThrows(IllegalArgumentException::class.java) { store.save(known.copy(history = known.history + known.history.last())) }
            assertTrue(copiesOf(f.directory).list()!!.toSet().containsAll(copies))
            assertEquals(known, f.store().load())
        } finally {
            store.ledger.close()
            f.context.deleteDatabase("${f.name}-sync.db")
        }
    }

    /** The file is gone when the workout is finished, and written again under the name that the checkpoint knows. */
    @Test fun aFileThatIsWrittenAgainForTheCheckpointIsNotSharedWithItEither() = withFixture { f ->
        val old = f.openedFrom0221(history(32))
        copiesOf(f.directory).writeText("in the way")
        val store = f.store()
        store.load()
        assertTrue(f.file(old).delete())
        store.save(AppData(history = history(33)))
        assertFalse(old in f.workouts)
        f.file(old).writeText("damaged")
        assertEquals(history(33), f.store().load().history)
    }

    @Test fun aWorkoutThatWasFinishedAndLostIsStillGoingInTheCheckpoint() = withFixture { f ->
        val going = Workout(id = "going", name = "Going", startedAt = 1_800_000_000_000L)
        f.store().save(AppData(active = going))
        val store = f.store()
        assertEquals(going, store.load().active)
        store.save(AppData(history = listOf(going.copy(finishedAt = 1_800_003_600_000L))))
        damageWithItsCopy(f.directory, f.workouts.single())
        val recovering = f.store()
        assertEquals(going, recovering.load().active)
        assertEquals(1, recovering.recovery()!!.originalCount)
    }

    /** What the phone held before a backup was restored is another history: kept to be exported, never mixed in. */
    @Test fun aRestoredBackupIsNotMixedWithWhatItReplaced() {
        for (workoutsAreLost in listOf(false, true)) withFixture { f ->
            val before = AppData(history = history(3), nutrition = NutritionLog(listOf(eaten("old", 1))))
            f.store().save(before)
            val store = f.store()
            assertEquals(before, store.load())
            val backup = AppData(active = history(3)[0].copy(finishedAt = null), history = history(2),
                nutrition = NutritionLog(listOf(eaten("jan", 1), eaten("feb", 2))))
            store.beforeRestore()
            store.save(backup)
            f.file(f.month("2026-01")).writeText("damaged")
            if (workoutsAreLost) damageWithItsCopy(f.directory, f.workouts.single())
            val recovering = f.store()
            assertEquals(if (workoutsAreLost) before else backup.copy(nutrition = NutritionLog(listOf(eaten("feb", 2)))), recovering.load())
            assertEquals(if (workoutsAreLost) 1 else 2, recovering.recovery()!!.originalCount)
        }
        // From the next start on, the checkpoint belongs to the restored data and fills in again.
        withFixture { f ->
            f.store().save(AppData(history = history(1)))
            f.store().run { load(); beforeRestore(); save(AppData(history = history(4), nutrition = NutritionLog(listOf(eaten("jan", 1))))) }
            val known = f.store().load()
            f.store().run { load(); save(known.copy(preferences = Preferences(pounds = true))) }
            f.prefs.edit().putString("data", f.snapshot.put("storageFood", JSONObject()).toString()).commit()
            assertEquals(known.copy(preferences = Preferences(pounds = true)), f.store().load())
        }
    }

    /** Before Android 11, a file is renamed to its backup while it is written again. The phone can turn off right then. */
    @Test fun aWriteThatWasCutShortLosesNothing() = withFixture { f ->
        val known = AppData(history = history(40), nutrition = NutritionLog(listOf(eaten("jan", 1))))
        f.store().save(known)
        val keys = f.workouts + f.month("2026-01")
        fun cutShort(folder: File) = folder.listFiles()!!.forEach { assertTrue(it.renameTo(File("${it.path}.bak"))) }
        copiesOf(f.directory).deleteRecursively()
        cutShort(f.directory)
        val opened = f.store()
        assertEquals(known, opened.load())
        assertNull(opened.recovery())
        assertEquals(keys.map { "$it.json" }.toSet(), f.directory.list()!!.toSet())
        // An export takes them along as well.
        f.file(f.month("2026-01")).writeText("damaged")
        val recovering = f.store()
        recovering.load()
        cutShort(f.directory)
        assertEquals(keys.map { "history/$it.json" }.toSet(), export(recovering).keys.filter { it.startsWith("history/") }.toSet())
        // Leftovers of files that nothing needs any more are removed with them.
        assertTrue(recovering.discardRecovery())
        File(f.directory, "${"0".repeat(64)}.json.bak").writeText("old")
        recovering.save(AppData(history = history(41)))
        f.store().run { save(load().copy(preferences = Preferences(pounds = true))) }
        assertEquals(f.workouts.map { "$it.json" }.toSet(), f.directory.list()!!.toSet())
    }

    /** Once an export succeeds, the originals and their files are removed. */
    @Test fun anExportFailsWhenItCannotEvenLookAtAFile() = withFixture { f ->
        f.store().save(AppData(history = history(2)))
        assertTrue(f.prefs.edit().putString("data", "{\"schemaVersion\":99}").commit())
        val recovering = f.store()
        recovering.load()
        val everything = export(recovering)
        assertEquals(2, everything.size)
        assertTrue(f.directory.setExecutable(false))
        assertEquals("its copy is as good", everything.keys, export(recovering).keys)
        assertTrue(copiesOf(f.directory).setExecutable(false))
        assertThrows(IOException::class.java) { export(recovering) }
        listOf(f.directory, copiesOf(f.directory)).forEach { assertTrue(it.setExecutable(true)); assertTrue(it.setReadable(false)) }
        assertThrows(IOException::class.java) { export(recovering) }
        assertTrue(recovering.hasRecoveryPayloads())
    }
}
