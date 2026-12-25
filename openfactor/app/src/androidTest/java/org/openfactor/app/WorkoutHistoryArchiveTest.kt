package org.openfactor.app

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutHistoryArchiveTest {
    private fun withStore(block: (Context, String, File, WorkoutStore) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-archive-test-${newId()}"
        val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
        val directory = File(context.filesDir, "workout-history/$hash")
        try { block(context, name, directory, WorkoutStore(context, name)) }
        finally {
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences("${name}_recovery")
            directory.deleteRecursively()
            copiesOf(directory).deleteRecursively()
        }
    }

    private fun history(count: Int) = List(count) { index ->
        Workout(id = "synthetic-$index", name = "Synthetic workout $index", startedAt = 1_700_000_000_000L + index * 86_400_000L,
            finishedAt = 1_700_003_600_000L + index * 86_400_000L,
            exercises = List(5) { exercise -> SessionExercise(id = "e-$index-$exercise", exerciseId = "bench",
                sets = List(4) { set -> LoggedSet(id = "s-$index-$exercise-$set", weightKg = 50.0, reps = 8, completed = true) }) })
    }

    @Test fun uncommittedFilesArePrunedOnlyOnceAllSnapshotReferencesAreKnown() = withStore { context, name, directory, _ ->
        val archive = WorkoutHistoryArchive(context, name)
        val committed = archive.encode(AppData(history = history(1)))
        archive.prune(committed, null, false)
        archive.encode(AppData(history = history(2)))
        fun files() = directory.listFiles().orEmpty().count { it.extension == "json" }
        assertEquals(2, files())
        archive.prune(committed, "unreadable", false)
        assertEquals(2, files())
        archive.prune(committed, null, false)
        assertEquals(1, files())
        assertEquals(1, archive.decode(committed).history.size)
    }

    @Test fun largeHistoryIsNotRewrittenForLoggerEditsAndBackupStaysSelfContained() = withStore { context, name, directory, store ->
        var data = AppData(history = history(1_000), active = Workout(name = "Live workout"))
        val initial = System.nanoTime()
        store.save(data)
        val initialMs = (System.nanoTime() - initial) / 1_000_000.0
        val archives = directory.listFiles()!!.associate { it.name to it.length() }
        assertEquals("a few weeks to a file", 32, archives.size)
        directory.listFiles()!!.forEach { assertTrue(it.setLastModified(1_000L)) }
        val edits = List(5) { index ->
            data = data.copy(active = data.active!!.copy(notes = "Typed value $index"))
            val start = System.nanoTime()
            store.save(data)
            (System.nanoTime() - start) / 1_000_000.0
        }
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)!!
        assertTrue("Hot snapshot must not grow with saved sets", raw.length < 8_192)
        assertEquals(0, JSONObject(raw).getJSONArray("history").length())
        assertEquals(archives, directory.listFiles()!!.associate { it.name to it.length() })
        assertTrue("Unchanged history archives must not be rewritten", directory.listFiles()!!.all { it.lastModified() == 1_000L })
        assertEquals(data, WorkoutStore(context, name).load())
        assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
        assertThrows(IllegalArgumentException::class.java) { DataCodec.decode(raw) }
        Log.i("OpenFactorPerformance", "1000 workouts / 20000 sets: first save=${initialMs}ms; live saves=${edits}ms; hot=${raw.length} bytes; archives=${archives.values.sum()} bytes")
    }

    @Test fun finishingAWorkoutRewritesOnlyTheNewestFileOfALongHistory() = withStore { context, name, directory, store ->
        val all = history(200).reversed()
        store.save(AppData(history = all.drop(1)))
        val opened = WorkoutStore(context, name)
        assertEquals(all.drop(1), opened.load().history)
        directory.listFiles()!!.forEach { assertTrue(it.setLastModified(1_000L)) }
        opened.save(AppData(history = all))
        assertEquals("only one file was written", 1, directory.listFiles()!!.count { it.lastModified() > 1_000L })
        assertEquals(all, WorkoutStore(context, name).load().history)
        val edited = all.map { if (it.id == "synthetic-10") it.copy(notes = "Corrected") else it }
        directory.listFiles()!!.forEach { assertTrue(it.setLastModified(1_000L)) }
        opened.save(AppData(history = edited))
        assertEquals("an old workout touches its own file", 1, directory.listFiles()!!.count { it.lastModified() > 1_000L })
        assertEquals(edited, WorkoutStore(context, name).load().history)
    }

    /** Versions up to 0.22.1 kept every workout in one archive. */
    @Test fun aHistoryInOneFileOpensAsItIsAndIsDividedOnceItChanges() = withStore { context, name, directory, store ->
        val all = history(100).reversed()
        val bytes = DataCodec.encodeHistory(all).toByteArray()
        val key = StorageRecoverySnapshot.digest(bytes)
        assertTrue(directory.mkdirs())
        File(directory, "$key.json").writeBytes(bytes)
        val raw = DataCodec.document(AppData()).put("storageHistory", key).toString()
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("data", raw).commit())
        assertEquals(all, store.load().history)
        store.save(AppData(history = all, active = Workout(name = "Live workout")))
        assertEquals("nothing to rewrite yet", key, JSONObject(prefs.getString("data", null)!!).getString("storageHistory"))
        val more = listOf(Workout(id = "new", name = "New", startedAt = 1_800_000_000_000L, finishedAt = 1_800_000_060_000L)) + all
        store.save(AppData(history = more))
        assertTrue("the startup checkpoint still needs its file", File(directory, "$key.json").isFile)
        assertEquals(more, WorkoutStore(context, name).load().history)
    }

    @Test fun aDamagedFileOfWorkoutsCostsOnlyThoseWorkouts() = withStore { context, name, directory, store ->
        val all = history(100).reversed()
        store.save(AppData(history = all, preferences = Preferences(pounds = true)))
        val keys = JSONObject(context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)!!).getJSONArray("storageHistory")
        assertEquals(4, keys.length())
        damageWithItsCopy(directory, keys.getString(2))
        val recovered = WorkoutStore(context, name)
        val loaded = recovered.load()
        assertEquals(all.take(36) + all.drop(68), loaded.history)
        assertTrue(loaded.preferences.pounds)
        assertTrue("the person is told", recovered.recovery()!!.historyUnavailable)
        assertEquals("the damaged bytes are kept for export", "damaged", File(directory, "${keys.getString(2)}.json").readText())
    }

    /** Whoever sees the data can rely on both. A store that opens it again takes the newer data along. */
    @Test fun whatWasOpenedIsTheCheckpointBeforeAnyoneSeesIt() = withStore { context, name, _, store ->
        val recovery = context.getSharedPreferences("${name}_recovery", Context.MODE_PRIVATE)
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val file = File(context.dataDir, "shared_prefs/${name}_recovery.xml")
        store.save(AppData(history = history(2)))
        for (count in listOf(2, 40)) {
            val data = AppData(history = history(count))
            store.save(data)
            assertEquals(data, WorkoutStore(context, name).load())
            assertEquals(prefs.getString("data", null), recovery.getString("data_last_good", null))
            val named = JSONObject(prefs.getString("data", null)!!).get("storageHistory").let { if (it is JSONArray) it.getString(0) else it.toString() }
            assertTrue("on disk, not only in memory", named in file.readText())
        }
        assertTrue(prefs.edit().putString("data", "damaged primary").commit())
        assertEquals(history(40), WorkoutStore(context, name).load().history)
    }

    @Test fun aCheckpointThatCannotBeWrittenRemovesNoFileAndIsTriedAgain() = withStore { context, name, directory, store ->
        val recovery = context.getSharedPreferences("${name}_recovery", Context.MODE_PRIVATE)
        val first = AppData(history = history(2))
        store.save(first)
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)
        val key = JSONObject(raw!!).getString("storageHistory")
        whileUnwritable(context, "${name}_recovery") {
            assertEquals(first, store.load())
            val changed = AppData(history = history(3).drop(1))
            store.save(changed)
            assertTrue("nothing on disk names the opened snapshot yet", File(directory, "$key.json").isFile)
            assertEquals(changed, WorkoutStore(context, name).load())
            store.save(changed.copy(preferences = Preferences(pounds = true)))
            assertTrue(File(directory, "$key.json").isFile)
            assertNull("the checkpoint on disk is an older one, whose photos nobody knows", store.recoveryPhotoReferences())
        }
        store.save(AppData(history = history(4).drop(2)))
        assertTrue("written as soon as it can be", File(context.dataDir, "shared_prefs/${name}_recovery.xml").readText().contains("storageHistory"))
        assertTrue(JSONObject(recovery.getString("data_last_good", null)!!).getString("storageHistory") + ".json" in directory.list()!!)
        assertEquals(emptySet<String>(), store.recoveryPhotoReferences())
    }

    /** Accepted as a shorter history, the next save would remove the files that the list no longer names. */
    @Test fun aSnapshotThatLostSomeOfItsFilesRecoversTheCheckpointAndRemovesNothing() = withStore { context, name, directory, store ->
        val data = AppData(history = history(100).reversed())
        store.save(data)
        assertEquals(data, store.load())
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val raw = prefs.getString("data", null)!!
        val files = directory.list()!!.toSet()
        for (left in 0..3) {
            val json = JSONObject(raw)
            json.put("storageHistory", JSONArray(List(left) { json.getJSONArray("storageHistory").getString(it) }))
            assertTrue(prefs.edit().putString("data", json.toString()).commit())
            val recovered = WorkoutStore(context, name)
            assertEquals(data.history, recovered.load().history)
            assertTrue(recovered.recovery()!!.restoredPreviousData)
            recovered.save(data.copy(preferences = Preferences(pounds = true)))
            assertTrue(directory.list()!!.toSet().containsAll(files))
            assertEquals(data.history, WorkoutStore(context, name).load().history)
        }
    }

    /** One big file was written afresh with every finished workout, which repaired it. Files that are kept have to as well. */
    @Test fun aFileDamagedSinceItWasReadIsRepairedWhenAWorkoutIsFinished() {
        for ((inOneFile, damaged) in listOf(true to 1, false to 1, false to 4)) withStore { context, name, directory, store ->
            val all = history(101).reversed()
            val before = all.drop(1)
            if (inOneFile) {
                val bytes = DataCodec.encodeHistory(before).toByteArray()
                val key = StorageRecoverySnapshot.digest(bytes)
                assertTrue(directory.mkdirs())
                File(directory, "$key.json").writeBytes(bytes)
                val raw = DataCodec.document(AppData()).put("storageHistory", key).toString()
                assertTrue(context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("data", raw).commit())
            } else store.save(AppData(history = before))
            val opened = WorkoutStore(context, name)
            assertEquals(before, opened.load().history)
            val files = JSONObject(context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)!!).get("storageHistory")
            // The oldest first: finishing a workout has no other reason to write those.
            (if (files is JSONArray) List(files.length()) { files.getString(it) }.takeLast(damaged) else listOf(files.toString()))
                .forEach { damageWithItsCopy(directory, it) }
            opened.save(AppData(history = all))
            val reopened = WorkoutStore(context, name)
            assertEquals(all, reopened.load().history)
            assertNull(reopened.recovery())
        }
    }

    /** The files of past years are shared by the saved data and its checkpoint, so each has a copy of its own. */
    @Test fun aFileLostAfterAWorkoutWasFinishedIsReadFromItsCopyAndRepaired() = withStore { context, name, directory, store ->
        val all = history(101).reversed()
        val bytes = DataCodec.encodeHistory(all.drop(1)).toByteArray()
        val key = StorageRecoverySnapshot.digest(bytes)
        assertTrue(directory.mkdirs())
        File(directory, "$key.json").writeBytes(bytes)
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("data", DataCodec.document(AppData()).put("storageHistory", key).toString()).commit())
        store.load()
        store.save(AppData(history = all))
        fun names(folder: File) = folder.list()!!.toSet()
        fun intact(folder: File) = JSONObject(prefs.getString("data", null)!!).getJSONArray("storageHistory").let { keys ->
            List(keys.length()) { keys.getString(it) }.all { StorageRecoverySnapshot.digest(File(folder, "$it.json").readBytes()) == it }
        }
        assertTrue("the old file is still in use", "$key.json" in names(directory))
        assertEquals(names(directory), names(copiesOf(directory)))
        val losses: List<(File) -> Unit> = listOf({ it.writeText("damaged") }, { check(it.setReadable(false)) }, { check(it.delete()) })
        for (folder in listOf(directory, copiesOf(directory))) for (lose in losses) {
            folder.listFiles()!!.forEach(lose)
            val reopened = WorkoutStore(context, name)
            val loaded = reopened.load()
            assertEquals(all, loaded.history)
            assertNull("nothing is missing", reopened.recovery())
            reopened.save(loaded.copy(preferences = Preferences(pounds = !loaded.preferences.pounds)))
            if (folder == directory) assertTrue("repaired by the next save, whatever it is about", intact(directory))
            reopened.save(AppData(history = all.map { if (it.id == "synthetic-3") it.copy(notes = "Edited ${newId()}") else it }))
            reopened.save(AppData(history = all))
            assertTrue(intact(directory) && intact(copiesOf(directory)))
        }
        WorkoutStore(context, name).run { save(load().copy(preferences = Preferences())) }
        assertEquals("copies are removed with their files", names(directory), names(copiesOf(directory)))
    }

    @Test fun anActiveWorkoutIsFoundInTheCheckpointWhenThePrimaryIsDamaged() = withStore { context, name, _, store ->
        assertNull(store.loadActive())
        val data = AppData(history = history(2), active = Workout(name = "Live workout"))
        store.save(data)
        assertEquals(data.active, store.loadActive())
        store.load()
        assertTrue(context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("data", "damaged primary").commit())
        assertEquals(data.active, WorkoutStore(context, name).loadActive())
        WorkoutStore(context, name).save(data.copy(active = null))
        assertNull(WorkoutStore(context, name).loadActive())
    }

    /** A snapshot that still carries its records itself: the next save has to give them files. */
    @Test fun recordsKeptInTheSnapshotSurviveTheNextSave() = withStore { context, name, _, store ->
        val data = AppData(history = history(3), nutrition = foodLog(40))
        assertTrue(context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("data", DataCodec.encode(data)).commit())
        val changed = store.load().copy(preferences = Preferences(pounds = true))
        store.save(changed)
        assertEquals(data.copy(preferences = Preferences(pounds = true)), WorkoutStore(context, name).load())
    }

    @Test fun inlineStorageMigratesWithoutChangingRecordsOrLosingTheCheckpoint() = withStore { context, name, directory, store ->
        val data = AppData(history = history(3), active = Workout(name = "Continue me"))
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("data", DataCodec.encode(data)).commit())
        assertEquals(data, store.load())
        val changed = data.copy(preferences = data.preferences.copy(pounds = true))
        store.save(changed)
        assertEquals(1, directory.listFiles()!!.size)
        assertEquals(changed, WorkoutStore(context, name).load())
        assertTrue(prefs.edit().putString("data", "damaged primary").commit())
        assertEquals(changed, WorkoutStore(context, name).load())
    }

    @Test fun damagedArchiveRecoversStartupCheckpointAndExportsTheExactOriginalAndArchiveBytes() = withStore { context, name, directory, store ->
        val first = AppData(history = history(2))
        store.save(first)
        assertEquals(first, store.load())
        val second = first.copy(history = history(3))
        store.save(second)
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val raw = prefs.getString("data", null)!!
        val key = JSONObject(raw).getString("storageHistory")
        val damaged = "damaged history bytes"
        damageWithItsCopy(directory, key, damaged)
        val recovered = WorkoutStore(context, name)
        assertEquals(first, recovered.load())
        assertTrue(recovered.recovery()!!.restoredPreviousData)
        recovered.save(first.copy(preferences = first.preferences.copy(pounds = true)))
        val zip = ByteArrayOutputStream().also(recovered::exportRecovery).toByteArray()
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                entries[entry.name] = input.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(entries.filterKeys { it.startsWith("original-") }.values.contains(raw))
        assertEquals(damaged, entries["history/$key.json"])
        assertEquals(2, directory.listFiles()!!.size)
    }

    @Test fun concurrentStoreReadersAndHistoryPruningNeverReportFalseCorruption() = withStore { context, name, _, writer ->
        val original = AppData(history = history(40))
        writer.save(original)
        val reader = WorkoutStore(context, name)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val writing = workers.submit {
                repeat(20) { index -> writer.save(original.copy(history = original.history.map { it.copy(notes = "Revision $index") })) }
            }
            val reading = workers.submit {
                repeat(20) {
                    assertEquals(40, reader.load().history.size)
                    assertNull(reader.recovery())
                }
            }
            writing.get(30, java.util.concurrent.TimeUnit.SECONDS)
            reading.get(30, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(40, WorkoutStore(context, name).load().history.size)
        } finally { workers.shutdownNow() }
    }

    @Test fun pruningRetainsCurrentAndStartupHistoriesAndMissingArchiveNeverLoadsAnEmptyHistory() = withStore { context, name, directory, store ->
        val first = AppData(history = history(1))
        store.save(first)
        assertEquals(first, store.load())
        store.save(first.copy(history = history(2)))
        val latest = first.copy(history = history(3))
        store.save(latest)
        assertEquals(2, directory.listFiles()!!.size)
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)!!
        val key = JSONObject(raw).getString("storageHistory")
        assertTrue(File(directory, "$key.json").delete())
        assertTrue(File(copiesOf(directory), "$key.json").delete())
        assertEquals(first, WorkoutStore(context, name).load())
    }

    private fun foodLog(days: Int) = NutritionLog(List(days * 5) { index ->
        val food = Food("of:dal", "Dal tadka", Nutrients.of(83.0, 4.0, 11.6, 2.7, null, 1.0), listOf(FoodMeasure("katori", 150.0)))
        val date = java.time.LocalDate.of(2025, 1, 1).plusDays(index / 5L)
        FoodEntry("food-$index", date, Meal.entries[index % 4], food.serving(count = 1.0 + index % 3), date.toEpochDay() * 86_400_000L + index)
    }.sortedBy { it.date })

    @Test fun twoYearsOfFoodOnlyRewriteTheMonthThatChanged() = withStore { context, name, directory, store ->
        var data = AppData(history = history(2), nutrition = foodLog(730).copy(goals = NutritionGoals(2000, 90)))
        store.save(data)
        val before = directory.listFiles()!!.associate { it.name to it.length() }
        assertEquals("one file a month and one for workouts", 25, before.size)
        directory.listFiles()!!.forEach { assertTrue(it.setLastModified(1_000L)) }
        val last = data.nutrition.entries.last()
        data = data.copy(nutrition = data.nutrition.copy(entries = data.nutrition.entries + last.copy(id = "new", loggedAt = last.loggedAt + 1)))
        val start = System.nanoTime()
        store.save(data)
        val saveMs = (System.nanoTime() - start) / 1_000_000.0
        assertEquals("only one file was written", 1, directory.listFiles()!!.count { it.lastModified() > 1_000L })
        assertTrue(context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)!!.length < 8_192)
        assertEquals(data, WorkoutStore(context, name).load())
        val exported = DataCodec.encode(data)
        assertEquals("a backup carries everything itself", data, DataCodec.decode(exported))
        Log.i("OpenFactorPerformance", "3650 food entries: one more saved in ${saveMs}ms; ${before.values.sum()} bytes on disk; backup ${exported.length} bytes")
    }

    @Test fun aDamagedFoodMonthNeverCostsTheWorkoutsOrTheOtherMonths() = withStore { context, name, directory, store ->
        val data = AppData(history = history(3), nutrition = foodLog(60))
        store.save(data)
        val raw = context.getSharedPreferences(name, Context.MODE_PRIVATE).getString("data", null)!!
        val february = JSONObject(raw).getJSONObject("storageFood").getString("2025-02")
        File(directory, "$february.json").writeText("damaged")
        val recovered = WorkoutStore(context, name)
        val loaded = recovered.load()
        assertEquals(data.history, loaded.history)
        assertEquals(data.nutrition.entries.filter { it.date.monthValue != 2 }, loaded.nutrition.entries)
        assertTrue("the person is told", recovered.recovery() != null)
        assertTrue("the damaged bytes are kept for export", File(directory, "$february.json").isFile)
    }
}
