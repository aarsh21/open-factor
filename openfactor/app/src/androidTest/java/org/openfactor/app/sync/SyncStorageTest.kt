package org.openfactor.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
        } finally {
            store.ledger.close()
            context.deleteDatabase("$name-sync.db")
            context.deleteSharedPreferences(name)
            context.deleteSharedPreferences("${name}_recovery")
            val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
            File(context.filesDir, "workout-history/$hash").deleteRecursively()
        }
    }

    private fun result(batch: JSONArray, version: Long, status: String = "ok") = JSONArray().put(
        JSONObject().put("opId", batch.getJSONObject(0).getString("opId")).put("status", status).put("version", version),
    )

    @Test fun aSetKindDifferenceIsVisibleBeforeChoosingAVersion() {
        val entry = workout.exercises.single()
        val failure = entry.sets.single().copy(kind = SetKind.FAILURE)
        val changed = workout.copy(exercises = listOf(entry.copy(sets = listOf(failure))))
        assertNotEquals(workout.conflictFacts(true), changed.conflictFacts(true))
        assertTrue(changed.conflictFacts(true).last().second.contains("Failure"))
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
}
