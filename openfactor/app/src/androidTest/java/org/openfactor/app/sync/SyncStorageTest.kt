package org.openfactor.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val workout = Workout(name = "Synthetic", startedAt = 100, finishedAt = 200,
        exercises = listOf(SessionExercise(exerciseId = "custom1", sets = listOf(LoggedSet(weightKg = 70.5, reps = 8, completed = true)))))
    private val active = Workout(name = "Unfinished", notes = "local-only")
    private val data = AppData(active = active, history = listOf(workout))
    private val session = newId()

    private fun fixture(test: (WorkoutStore, String) -> Unit) {
        val name = "test-${newId()}"
        val store = WorkoutStore(context, name)
        try {
            store.save(data)
            store.catalogNames = { mapOf("custom1" to "Local bench") }
            store.connect(session, store.load())
            test(store, name)
        } finally { remove(name, store) }
    }

    private fun remove(name: String, store: WorkoutStore) {
        store.ledger.close()
        context.deleteDatabase("$name-sync.db")
        context.deleteSharedPreferences(name)
        context.deleteSharedPreferences("${name}_recovery")
        val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
        File(context.filesDir, "workout-history/$hash").let { listOf(it, copiesOf(it)) }.forEach { it.deleteRecursively() }
    }

    private fun result(batch: JSONArray, version: Long, status: String = "ok") = JSONArray().put(
        JSONObject().put("opId", batch.getJSONObject(0).getString("opId")).put("status", status).put("version", version),
    )

    @Test fun aDetachedLedgerWithSavedCredentialsAsksForReconnection() = fixture { store, _ ->
        val directory = File(context.cacheDir, "vault-${newId()}").apply { check(mkdirs()) }
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext() = this
            override fun getNoBackupFilesDir() = directory
        }
        try {
            SyncVault(isolated).save(SyncSession("https://sync.example.com", "user", "server", "account", session, "token", "gen"))
            store.ledger.detach()
            runBlocking {
                val commands = WorkoutCommands(data, this, store::save)
                val sync = HistorySync(isolated, this, store) { commands }
                sync.foreground()
                val result = withTimeout(5_000) { sync.state.first { it.error != null && !it.busy } }
                assertFalse(result.connected)
                assertEquals("Saved session changed. Sign in again to review history.", result.error)
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun aSetKindDifferenceIsVisibleBeforeChoosingAVersion() {
        val entry = workout.exercises.single()
        val failure = entry.sets.single().copy(kind = SetKind.FAILURE)
        val changed = workout.copy(exercises = listOf(entry.copy(sets = listOf(failure))))
        assertNotEquals(workout.conflictFacts(true), changed.conflictFacts(true))
        assertTrue(changed.conflictFacts(true).last().second.contains("Failure"))
    }

    /** Android keeps a refused change in memory. Believed there, saves would go where the next start doesn't look. */
    @Test fun aSwitchToSyncThatCannotBeWrittenKeepsSavingWhereARestartLooks() {
        val name = "test-${newId()}"
        val store = WorkoutStore(context, name)
        try {
            store.save(data)
            val opened = store.load()
            val file = File(context.dataDir, "shared_prefs/$name.xml")
            whileUnwritable(context, name) {
                assertThrows(PersistenceWriteException::class.java) { store.connect(session, opened) }
                assertEquals("still readable meanwhile", data, WorkoutStore(context, name).load())
            }
            val changed = data.copy(active = active.copy(notes = "written after the refusal"))
            store.save(changed)
            val saved = file.readText()
            assertTrue("written after the refusal" in saved)
            assertFalse("sync_storage_v1" in saved)

            whileUnwritable(context, "${name}_recovery") {
                assertThrows(IllegalStateException::class.java) { store.connect(session, changed) }
                val replaced = changed.copy(history = listOf(workout.copy(notes = "replaced")))
                store.save(replaced)
                store.save(changed)
                assertEquals(changed, WorkoutStore(context, name).load())
            }
            assertFalse("sync_storage_v1" in file.readText())
            store.connect(session, store.load())
            assertTrue("sync_storage_v1" in file.readText())
            assertEquals(changed, WorkoutStore(context, name).let { reopened -> reopened.load().also { reopened.ledger.close() } })
        } finally { remove(name, store) }
    }

    /** The app dies after the ledger was filled and before the switch to it: sync must not look connected. */
    @Test fun anInterruptedConnectionIsNotAConnection() {
        val name = "test-${newId()}"
        val store = WorkoutStore(context, name)
        try {
            store.save(data)
            val raw = context.getSharedPreferences(name, 0).getString("data", null)!!
            store.ledger.attach(raw, session, data.history, emptyMap())
            assertFalse(store.connected(session))
            assertFalse(WorkoutStore.usesLedger(context, name))
            val changed = data.copy(history = emptyList())
            store.save(changed)
            assertEquals(changed, store.load())
            store.connect(session, changed)
            assertTrue(store.connected(session))
            assertTrue(WorkoutStore.usesLedger(context, name))
            assertFalse(store.connected("another-account"))
            assertEquals("nothing left of the interrupted attempt", 0, store.ledger.pending())
        } finally { remove(name, store) }
    }

    @Test fun aTooLargeWorkoutDoesNotBlockTheNextOneOrItsOwnCorrection() = fixture { store, _ ->
        val large = workout.copy(notes = "x".repeat(300 * 1024))
        val other = workout.copy(id = newId())
        store.save(data.copy(history = listOf(large, other)))
        val ledger = store.ledger
        val first = ledger.batch(session)
        assertEquals(1, first.length())
        assertEquals(other.id, first.getJSONObject(0).getString("id"))
        ledger.acknowledge(session, first, result(first, 1))
        assertEquals(1, ledger.pending())
        assertEquals(0, ledger.batch(session).length())
        store.save(data.copy(history = listOf(workout, other)))
        val fixed = ledger.batch(session)
        assertEquals(workout.id, fixed.getJSONObject(0).getString("id"))
        assertEquals("", fixed.getJSONObject(0).getJSONObject("workout").optString("notes"))
    }

    @Test fun aRetrySaysTheSameThingAfterTheServerLearnedAboutPartialReps() = fixture { store, _ ->
        val done = workout.copy(exercises = listOf(SessionExercise(exerciseId = "row", sets = listOf(
            LoggedSet(id = "with", weightKg = 40.0, reps = 8, partialReps = 3, completed = true), LoggedSet(id = "without", weightKg = 40.0, reps = 8, completed = true)))))
        store.save(data.copy(history = listOf(done)))
        val ledger = store.ledger
        fun sets(batch: org.json.JSONArray) = (0 until batch.length()).map(batch::getJSONObject).single { it.getString("id") == done.id }.getJSONObject("workout").syncedSets()
        val first = ledger.batch(session, partialReps = false)
        assertTrue("an older server refuses the field, even empty", sets(first).none { it.has("partialReps") })
        assertEquals(first.toString(), ledger.batch(session, partialReps = true).toString())
        ledger.acknowledge(session, first, result(first, 1))
        store.save(data.copy(history = listOf(done.copy(name = "Again"))))
        val again = sets(ledger.batch(session))
        assertEquals(3, again[0].getInt("partialReps"))
        assertFalse("nothing is known of the other one, so nothing is said", again[1].has("partialReps"))
    }

    @Test fun partialRepsAreOnlySaidToBeGoneWhereSomebodyRemovedThem() = fixture { store, _ ->
        val ledger = store.ledger
        fun with(partials: Int?, name: String) = workout.copy(name = name, exercises = listOf(SessionExercise(id = "e", exerciseId = "row", sets = listOf(
            LoggedSet(id = "s", weightKg = 40.0, reps = 8, partialReps = partials, completed = true)))))
        var version = 0L
        fun sent(next: Workout): JSONObject {
            store.save(data.copy(history = listOf(next)))
            val batch = ledger.batch(session)
            ledger.acknowledge(session, batch, result(batch, ++version))
            return batch.getJSONObject(0).getJSONObject("workout").syncedSets().single()
        }
        ledger.batch(session).let { ledger.acknowledge(session, it, result(it, ++version)) }
        assertFalse(sent(with(null, "Never counted")).has("partialReps"))
        assertEquals(3, sent(with(3, "Counted")).getInt("partialReps"))
        assertTrue(sent(with(null, "Removed")).let { it.has("partialReps") && it.isNull("partialReps") })
        assertTrue("whoever missed that one hears it from the next", sent(with(null, "Renamed")).let { it.has("partialReps") && it.isNull("partialReps") })
        assertEquals(2, sent(with(2, "Counted again")).getInt("partialReps"))

        // Another phone took them out. This one passes it on, and what an older app leaves out changes nothing.
        fun receive(name: String, change: (JSONObject) -> Unit) {
            val body = DataCodec.workoutDocument(with(null, name)).also { it.syncedSets().forEach(change) }
            val page = ledger.page(session, JSONObject().put("cursor", version + 1).put("changes", JSONArray().put(JSONObject().put("id", workout.id).put("version", ++version).put("workout", body))))
            val now = store.load()
            ledger.install(page) { store.save(now.copy(history = page.merged(now))) }
        }
        receive("By an older app") { it.remove("partialReps") }
        assertEquals(2, store.load().history.single().exercises.single().sets.single().partialReps)
        receive("Taken out") { it.put("partialReps", JSONObject.NULL) }
        assertNull(store.load().history.single().exercises.single().sets.single().partialReps)
        receive("By an older app again") { it.remove("partialReps") }
        assertTrue(sent(with(null, "Renamed here")).let { it.has("partialReps") && it.isNull("partialReps") })

        // Two phones save the same thing at once, and the other one knew that they had been taken out.
        fun collide(next: Workout, partials: Any?, before: () -> Unit = {}): JSONObject {
            store.save(data.copy(history = listOf(next)))
            val batch = ledger.batch(session)
            before()
            val op = batch.getJSONObject(0)
            val theirs = JSONObject(op.getString("workout")).also { body -> body.syncedSets().forEach { if (partials == Unit) it.remove("partialReps") else it.put("partialReps", partials) } }
            ledger.acknowledge(session, batch, JSONArray().put(JSONObject().put("opId", op.getString("opId")).put("status", "conflict").put("version", ++version).put("workout", theirs)))
            assertTrue(ledger.conflicts().isEmpty())
            return op.getJSONObject("workout").syncedSets().single()
        }
        sent(with(4, "Counted anew"))
        receive("Never heard of it") { it.put("reps", 9) }
        assertFalse(collide(with(null, "Both renamed it"), JSONObject.NULL).has("partialReps"))
        assertTrue(sent(with(null, "Renamed after that")).let { it.has("partialReps") && it.isNull("partialReps") })
        // What was counted here in the meantime is newer.
        collide(with(null, "Both again"), JSONObject.NULL) { store.save(data.copy(history = listOf(with(5, "Counted meanwhile")))) }
        assertEquals(5, ledger.batch(session).also { ledger.acknowledge(session, it, result(it, ++version)) }.getJSONObject(0).getJSONObject("workout").syncedSets().single().getInt("partialReps"))
        assertFalse(sent(with(5, "Only renamed")).isNull("partialReps"))

        // An older app saved the same without them: they still go up, and nobody is asked to choose.
        collide(with(6, "Theirs says nothing"), Unit)
        assertEquals(1, ledger.pending())
        assertEquals(6, ledger.batch(session).also { ledger.acknowledge(session, it, result(it, ++version)) }.getJSONObject(0).getJSONObject("workout").syncedSets().single().getInt("partialReps"))
        store.save(data.copy(history = listOf(with(7, "Waiting"))))
        receive("Waiting") { it.remove("partialReps") }
        assertTrue(ledger.conflicts().isEmpty())
        assertEquals(7, ledger.batch(session).getJSONObject(0).getJSONObject("workout").syncedSets().single().getInt("partialReps"))
    }

    private fun counted(partials: Int?, name: String = "Mine", reps: Int = 8) = workout.copy(name = name, exercises = listOf(SessionExercise(id = "e", exerciseId = "row",
        sets = listOf(LoggedSet(id = "s", weightKg = 40.0, reps = reps, partialReps = partials, completed = true)))))
    private fun conflict(batch: JSONArray, theirs: Workout) = result(batch, 5, "conflict").also { it.getJSONObject(0).put("workout", DataCodec.workoutDocument(theirs)) }

    @Test fun theChosenVersionWithoutPartialRepsSaysThatThereAreNone() = fixture { store, _ ->
        store.save(data.copy(history = listOf(counted(null))))
        val ledger = store.ledger
        val batch = ledger.batch(session)
        ledger.acknowledge(session, batch, conflict(batch, counted(3)))
        val page = ledger.resolve(session, ledger.conflicts().single(), keep = true)
        ledger.install(page) { store.save(store.load()) }
        assertTrue(ledger.conflicts().isEmpty())
        val op = ledger.batch(session).getJSONObject(0)
        assertEquals(5, op.getInt("baseVersion"))
        assertTrue(op.getJSONObject("workout").syncedSets().single().let { it.has("partialReps") && it.isNull("partialReps") })
    }

    @Test fun aVersionToChooseFromHasEverythingAnOlderServerWasNotTold() = fixture { store, _ ->
        store.save(data.copy(history = listOf(counted(3))))
        val ledger = store.ledger
        val batch = ledger.batch(session, partialReps = false)
        ledger.acknowledge(session, batch, conflict(batch, counted(null, reps = 9)))
        assertEquals(3, ledger.conflicts().single().local!!.exercises.single().sets.single().partialReps)
        ledger.install(ledger.resolve(session, ledger.conflicts().single(), keep = true)) { store.save(store.load()) }
        // Too large for that server is no reason to forget them either.
        ledger.rejectedSize(session, ledger.batch(session, partialReps = false).getJSONObject(0))
        assertTrue(ledger.oversized())
        store.save(data.copy(history = listOf(counted(3, "Shorter"))))
        assertEquals(3, ledger.batch(session).getJSONObject(0).getJSONObject("workout").syncedSets().single().getInt("partialReps"))
    }

    @Test fun partialRepsTakenOutWhileAnUploadWithoutThemWasLostAreAskedAbout() = fixture { store, _ ->
        store.save(data.copy(history = listOf(counted(3))))
        val ledger = store.ledger
        val batch = ledger.batch(session, partialReps = false)
        val theirs = conflict(batch, counted(null))
        theirs.getJSONObject(0).getJSONObject("workout").syncedSets().single().put("partialReps", JSONObject.NULL)
        ledger.acknowledge(session, batch, theirs)
        assertEquals(3, ledger.conflicts().single().local!!.exercises.single().sets.single().partialReps)
    }

    @Test fun anOlderServerWithTheSameWorkoutIsNoReasonToAsk() = fixture { store, _ ->
        store.save(data.copy(history = listOf(counted(3))))
        val ledger = store.ledger
        val batch = ledger.batch(session, partialReps = false)
        ledger.acknowledge(session, batch, conflict(batch, counted(null)))
        assertTrue(ledger.conflicts().isEmpty())
        ledger.batch(session, partialReps = false).let { ledger.acknowledge(session, it, result(it, 6)) }
        assertEquals(0, ledger.pending())
    }

    @Test fun aLedgerFromTheLastReleaseIsOpenedWithItsWaitingChanges() {
        val name = "test-${newId()}"
        context.openOrCreateDatabase("$name-sync.db", 0, null).use { old ->
            old.execSQL("CREATE TABLE state (singleton INTEGER PRIMARY KEY CHECK(singleton=1), snapshot TEXT NOT NULL, session TEXT, cursor INTEGER NOT NULL DEFAULT 0, synced INTEGER)")
            old.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY NOT NULL, version INTEGER NOT NULL DEFAULT 0, dirty TEXT, flight TEXT, conflict TEXT, oversized INTEGER NOT NULL DEFAULT 0)")
            old.execSQL("INSERT INTO state(singleton,snapshot,session) VALUES(1,'{}',?)", arrayOf(session))
            old.execSQL("INSERT INTO records(id,version,dirty) VALUES('gone',4,'null')")
            old.version = 2
        }
        val ledger = SyncLedger(context, name)
        try {
            assertEquals("gone", ledger.batch(session).getJSONObject(0).getString("id"))
        } finally { ledger.close(); context.deleteDatabase("$name-sync.db") }
    }

    @Test fun onlyARejectedFlightCanYieldToANewerEdit() = fixture { store, _ ->
        val ledger = store.ledger
        val first = ledger.batch(session).getJSONObject(0)
        store.save(data.copy(history = emptyList()))
        assertEquals(first.toString(), ledger.batch(session).getJSONObject(0).toString())
        ledger.rejectedSize(session, first)
        val next = ledger.batch(session).getJSONObject(0)
        assertTrue(next.isNull("workout"))
        ledger.rejectedSize(session, next)
        assertTrue(ledger.oversized())
        assertEquals(1, ledger.pending())
        assertEquals(0, ledger.batch(session).length())
        store.save(data)
        assertEquals(1, ledger.batch(session).length())
    }

    @Test fun inFlightSurvivesProcessRestartAndLaterEdit() = fixture { store, name ->
        val batch = store.ledger.batch(session)
        assertFalse(batch.toString().contains("local-only"))
        assertTrue(batch.toString().contains("Local bench"))
        val edited = data.copy(history = listOf(workout.copy(notes = "edited offline")))
        store.save(edited)
        store.ledger.close()
        val reopened = WorkoutStore(context, name)
        try {
            assertEquals(edited, reopened.load())
            assertEquals(active, reopened.loadActive())
            val db = reopened.ledger
            assertEquals(batch.toString(), db.batch(session).toString())
            db.acknowledge(session, batch, result(batch, 1))
            val next = db.batch(session)
            assertEquals(1, next.getJSONObject(0).getInt("baseVersion"))
            assertTrue(next.toString().contains("edited offline"))
            db.acknowledge(session, next, result(next, 2))
            assertEquals(0, db.pending())
            reopened.save(edited.copy(history = emptyList()))
            val deletion = db.batch(session).getJSONObject(0)
            assertEquals(2, deletion.getInt("baseVersion"))
            assertEquals(JSONObject.NULL, deletion.get("workout"))
            assertThrows(IllegalStateException::class.java) { db.batch("another-account") }
        } finally { reopened.ledger.close() }
    }

    @Test fun conflictResolutionPreservesLiveWorkoutAndPausesOnDisconnect() = fixture { store, _ ->
        val db = store.ledger
        val batch = db.batch(session)
        val remote = workout.copy(notes = "from tablet")
        val results = result(batch, 3, "conflict")
        results.getJSONObject(0).put("workout", DataCodec.workoutDocument(remote))
        db.acknowledge(session, batch, results)
        assertEquals(0, db.batch(session).length())
        val conflict = db.conflicts().single()
        assertEquals(remote, conflict.remote)
        val page = db.resolve(session, conflict, false)
        db.install(page) { store.save(data.copy(history = page.merged(data))) }
        assertEquals(data.copy(history = listOf(remote)), store.load())
        assertTrue(db.conflicts().isEmpty())
        assertEquals(0, db.pending())
        store.pauseSync()
        store.save(data)
        assertFalse(db.connected(session))
        assertEquals(0, db.pending())
        assertEquals(data, store.load())
    }

    @Test fun missingDatabaseRestoresCheckpointWithoutQueuingDeletes() = fixture { store, name ->
        store.ledger.close()
        assertTrue(context.deleteDatabase("$name-sync.db"))
        val reopened = WorkoutStore(context, name)
        try {
            assertEquals(data, reopened.load())
            assertTrue(reopened.recovery()?.restoredPreviousData == true)
            assertFalse(reopened.ledger.connected(session))
            val changed = data.copy(active = active.copy(notes = "new local notes"))
            reopened.save(changed)
            assertEquals(changed, reopened.load())
            assertEquals(0, reopened.ledger.pending())
        } finally { reopened.ledger.close() }
    }

    @Test fun failedPageNeverAdvancesCursorOrOverwritesHistory() = fixture { store, _ ->
        val db = store.ledger
        val batch = db.batch(session)
        db.acknowledge(session, batch, result(batch, 1))
        val row = JSONObject().put("id", workout.id).put("version", 2).put("workout", JSONObject.NULL)
        val json = JSONObject().put("cursor", 21).put("changes", JSONArray().put(row))
        val page = db.page(session, json)
        val updated = data.copy(history = page.merged(data))
        assertThrows(IllegalStateException::class.java) {
            db.install(page.copy(session = "stale")) { store.save(updated) }
        }
        assertEquals(0L, db.cursor(session))
        assertEquals(data, store.load())
        db.install(page) { store.save(updated) }
        assertEquals(21L, db.cursor(session))
        assertEquals(updated, store.load())
        assertEquals(0, db.pending())
    }

    @Test fun aLateReceiptCannotClearANewerFlight() = fixture { store, _ ->
        val ledger = store.ledger
        val original = ledger.batch(session)
        ledger.acknowledge(session, original, result(original, 1))
        store.save(data.copy(history = listOf(workout.copy(notes = "New edit"))))
        val newer = ledger.batch(session)
        assertNotEquals(original.toString(), newer.toString())
        ledger.acknowledge(session, original, result(original, 1))
        assertEquals(newer.toString(), ledger.batch(session).toString())
    }

    @Test fun restorationCommitsTheSnapshotAndDisconnectTogether() = fixture { store, _ ->
        val ledger = store.ledger
        val before = ledger.snapshot()
        val pending = ledger.pending()
        assertTrue(pending > 0)
        val replacement = AppData(active = Workout(name = "Restored"))
        ledger.writableDatabase.execSQL("CREATE TRIGGER reject_restore BEFORE UPDATE OF snapshot ON state BEGIN SELECT RAISE(ABORT, 'disk full'); END")
        try {
            ledger.restore { store.save(replacement) }
            fail("The snapshot update should have failed")
        } catch (_: android.database.sqlite.SQLiteException) {
            assertEquals(before, ledger.snapshot())
            assertTrue(ledger.connected(session))
            assertEquals(pending, ledger.pending())
            assertFalse(ledger.applyingReplacement)
        } finally {
            ledger.writableDatabase.execSQL("DROP TRIGGER reject_restore")
        }
        ledger.restore { store.save(replacement) }
        assertFalse(ledger.connected(session))
        assertEquals(0, ledger.pending())
        assertEquals(replacement.active, store.load().active)
    }

    @Test fun aDelayedPageCannotRollBackTheDownloadedPosition() = fixture { store, _ ->
        val db = store.ledger
        fun response(at: Long) = JSONObject().put("cursor", at).put("changes", JSONArray())
        assertEquals(UploadState.PENDING, db.uploadState(session))
        val batch = db.batch(session)
        db.acknowledge(session, batch, result(batch, 1))
        assertEquals(UploadState.IDLE, db.uploadState(session))
        val obsolete = db.page(session, response(4))
        db.advanceUnchanged(db.page(session, response(6)))
        assertThrows(IllegalStateException::class.java) { db.advanceUnchanged(obsolete) }
        assertThrows(IllegalStateException::class.java) { db.page(session, response(9), requested = 0) }
        assertEquals(6L, db.cursor(session))
        store.pauseSync()
        assertEquals(UploadState.DETACHED, db.uploadState(session))
    }
}
