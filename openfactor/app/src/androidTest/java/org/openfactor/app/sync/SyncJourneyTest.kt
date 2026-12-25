package org.openfactor.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Optional live integration: tooling/android_sync_smoke.py supplies a one-run CA and a disposable server. */
@RunWith(AndroidJUnit4::class)
class SyncJourneyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun connectReviewMergeAndResolveAcrossTwoDeviceSessions() {
        val args = InstrumentationRegistry.getArguments()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(args.containsKey("ofSyncCert") && ctx.packageName.endsWith(".verification"))
        check(!SyncVault.exists(ctx)) { "Use an empty, disposable verification installation" }
        val tls = LoopbackTls(args)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val name = "sync-fixture-${newId()}"
        val store = WorkoutStore(ctx, name)
        val server = tls.server
        val password = "disposable-integration-test"
        try {
            val initial = Workout(name = "Monday", startedAt = 100, finishedAt = 200,
                exercises = listOf(SessionExercise(exerciseId = "bench", sets = listOf(LoggedSet(weightKg = 75.5, reps = 8, completed = true)))))
            store.save(AppData(history = listOf(initial), active = Workout(name = "Unfinished")))
            val commands = WorkoutCommands(store.load(), scope, store::save)
            val sync = HistorySync(ctx, scope, store) { commands }
            compose.setContent { OpenFactorTheme { ServerSyncScreen(sync, true) {} } }
            val fields = compose.onAllNodes(hasSetTextAction())
            listOf(server, "synthetic", password).forEachIndexed { i, value -> fields[i].performScrollTo().performTextReplacement(value) }
            compose.onNodeWithText("Sign in").performScrollTo().performClick()
            fun awaitState(condition: (SyncUiState) -> Boolean) {
                compose.waitUntil(20_000) { sync.state.value.let { !it.busy && (it.error != null || condition(it)) } }
                assertNull(sync.state.value.error)
                compose.waitForIdle()
            }
            awaitState { it.preview != null }
            assertEquals(SyncPreview(1, 0), sync.state.value.preview)
            val login = SyncApi(server).login("synthetic", password, "Test tablet")
            val tablet = SyncApi(server, login.token)
            val summary = tablet.summary()
            assertEquals(0, summary.count)
            compose.onNodeWithText("Sync 1 workout from this phone?").assertExists()
            compose.onNodeWithText("Sync my workouts").performScrollTo().performClick()
            awaitState { it.connected && it.lastSync != null }
            val remote = tablet.pull(summary.generation, 0, 16).getJSONArray("changes")
            assertEquals(1, remote.length())
            assertEquals(initial, decodeSyncedWorkout(remote.getJSONObject(0).getJSONObject("workout").toString(), initial.id))
            val edited = initial.copy(notes = "from tablet")
            val operation = JSONObject().put("opId", newId()).put("id", initial.id).put("baseVersion", 1)
                .put("workout", DataCodec.workoutDocument(edited))
            val batch = JSONArray().put(operation)
            tablet.push(summary.generation, batch) // lose the acknowledgement
            assertEquals(2, tablet.push(summary.generation, batch).getJSONObject(0).getInt("version"))
            commands.deleteWorkout(initial.id)
            sync.syncNow()
            awaitState { it.conflicts.isNotEmpty() }
            assertEquals(edited, sync.state.value.conflicts.single().remote)
            sync.resolve(initial.id, keepLocal = false)
            awaitState { it.conflicts.isEmpty() && it.pending == 0 }
            assertEquals(edited, store.load().history.single())
            assertEquals("Unfinished", commands.data.value.active!!.name)
            sync.disconnect()
            awaitState { !it.connected }
            assertFalse(SyncVault.exists(ctx))
            assertEquals(edited, store.load().history.single())
            // Same account on an empty phone: download immediately without an upload question.
            val empty = AppData()
            store.save(empty)
            val secondOwner = WorkoutCommands(empty, scope, store::save)
            val second = HistorySync(ctx, scope, store) { secondOwner }
            second.signIn(server, "synthetic", password)
            compose.waitUntil(20_000) { second.state.value.let { !it.busy && (it.connected || it.preview != null || it.error != null) } }
            assertNull(second.state.value.error)
            assertNull(second.state.value.preview)
            assertEquals(edited, secondOwner.data.value.history.single())
            assertEquals(0, second.state.value.pending)
            // An older server took these without their partial reps, the answer was lost, and then it was updated.
            val counted = edited.copy(exercises = edited.exercises.map { entry -> entry.copy(sets = entry.sets.map { it.copy(partialReps = 3) }) })
            val another = counted.copy(id = "another", startedAt = 50)
            store.save(AppData(history = listOf(counted, another)))
            val phone = SyncVault(ctx).load()!!
            val frozen = store.ledger.batch(phone.sessionId)
            assertEquals(2, frozen.length())
            SyncApi(phone.server, phone.token).push(phone.generation, JSONArray().put(frozen.withoutPartialReps().getJSONObject(1)))
            second.syncNow()
            compose.waitUntil(20_000) { second.state.value.let { !it.busy && (it.error != null || store.ledger.pending() == 0) } }
            assertNull(second.state.value.error)
            assertEquals(listOf(counted, another), store.load().history)
            val stored = tablet.pull(summary.generation, 0, 16).getJSONArray("changes")
                .let { rows -> List(rows.length()) { rows.getJSONObject(it) } }.associate { it.getString("id") to it.getJSONObject("workout").syncedSets().map { set -> set.opt("partialReps") } }
            assertEquals("only what the older server took has none", mapOf(counted.id to listOf<Any?>(3), "another" to listOf<Any?>(null)), stored)
            second.disconnect()
            compose.waitUntil(20_000) { !second.state.value.connected && !second.state.value.busy }
            tablet.revoke(login.sessionId)
        } finally {
            scope.cancel()
            tls.close()
            SyncVault(ctx).clear()
            store.ledger.close()
            ctx.deleteSharedPreferences(name)
            ctx.deleteSharedPreferences("${name}_recovery")
            ctx.deleteDatabase("$name-sync.db")
        }
    }
}
