package org.openfactor.app

import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Driven by tooling/sync_proof/record.py on two fresh verification installs. No workout fixtures. */
@RunWith(AndroidJUnit4::class)
class TwoPhoneSyncTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val args = InstrumentationRegistry.getArguments()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var model: WorkoutViewModel
    private val weight get() = args.getString("ofWeight")!!
    private val reps get() = args.getString("ofReps")!!
    private val role get() = args.getString("ofRole")!!

    @Test fun proveSync() {
        assumeTrue(args.containsKey("ofRole") && context.packageName.endsWith(".verification"))
        LoopbackTls(args).use { tls ->
            if (role != "restart") {
                check(!SyncVault.exists(context))
                val store = WorkoutStore(context)
                check(store.load() == AppData()) { "Use a new disposable install" }
                // Keep the real welcome and setup flow. Only turn off rest and effort prompts.
                store.save(AppData(
                    preferences = Preferences(autoRest = false, rateEffortAfterExercise = false, showRir = false)))
            }
            activity = ActivityScenario.launch(MainActivity::class.java)
            activity.use { scenario ->
                scenario.onActivity { model = ViewModelProvider(it)[WorkoutViewModel::class.java] }
                if (role != "restart") signIn(tls.server)
                waitText("Start workout")
                when (role) {
                    "A" -> recordOffline()
                    "restart" -> verifyRestart()
                    "B" -> receive()
                    else -> error("Unknown role")
                }
            }
        }
    }

    private fun signal(name: String, payload: String = "") {
        ui.waitForIdle()
        val file = File(context.filesDir, "proof-$name")
        val temp = File(context.filesDir, "proof-tmp")
        temp.writeText(payload.ifEmpty { "ok" })
        check(temp.renameTo(file))
        Log.i("SyncProof", "$role $name")
    }

    private fun gate(name: String) {
        val file = File(context.filesDir, "gate-$name")
        ui.waitUntil(120_000) { file.exists() }
        check(file.delete())
    }

    private fun waitText(label: String) {
        ui.waitUntil(20_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
    }

    private fun tap(label: String) {
        waitText(label)
        ui.onAllNodesWithText(label).onLast().performClick()
        ui.waitForIdle()
    }

    private fun pause(ms: Long = 650) = Thread.sleep(ms)
    private fun back() {
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun serverPage() {
        tap("Settings")
        waitText("Server & sync")
        ui.onNodeWithText("Server & sync").performScrollTo().performClick()
        ui.waitForIdle()
    }

    private fun signIn(server: String) {
        waitText("Sign in to sync")
        tap("Sign in to sync")
        waitText("Continue offline")
        if (BuildConfig.SYNC_SERVER.isNotEmpty()) {
            ui.onNodeWithText(syncServerName(BuildConfig.SYNC_SERVER)).assertExists()
            tap("Change")
        }
        val fields = ui.onAllNodes(hasSetTextAction())
        listOf(server, "synthetic", "disposable-integration-test").forEachIndexed { i, value ->
            fields[i].performScrollTo().performTextReplacement(value)
        }
        ui.onNodeWithText("Sign in").performScrollTo().performClick()
        // No saved workouts on this phone: sign-in proceeds without a redundant confirmation.
        waitText("Make it yours")
        assertNull(model.sync.state.value.preview)
        assertTrue(model.sync.state.value.connected)
        assertTrue(model.data.value.history.isEmpty())
        tap("Skip for now")
        waitText("Start workout")
        signal("connected")
        gate("begin")
    }

    private fun history() {
        ui.onNodeWithContentDescription("Workout history").performClick()
        waitText("Workout history")
    }

    private fun detail() {
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription("Open Workout,", substring = true).fetchSemanticsNodes().isNotEmpty() }
        pause(1000)
        ui.onNodeWithContentDescription("Open Workout,", substring = true).performClick()
        waitText("Set 1")
    }

    /** Read back through a new store, not the view model or the network response. */
    private fun evidence(): String {
        val saved = WorkoutStore(context).load().history.single()
        val set = saved.exercises.single().sets.single()
        check(set.completed && set.reps == reps.toInt() && set.weightKg == weight.toDouble())
        return JSONObject().put("id", saved.id).put("setId", set.id).put("startedAt", saved.startedAt)
            .put("weightKg", set.weightKg).put("reps", set.reps).put("finishedAt", checkNotNull(saved.finishedAt)).toString()
    }

    private fun recordOffline() {
        pause()
        tap("Start workout")
        waitText("Search exercises")
        ui.onNode(hasSetTextAction()).performTextInput("Barbell bench press")
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription("Add Barbell bench press").fetchSemanticsNodes().isNotEmpty() }
        pause(900)
        ui.onNodeWithContentDescription("Add Barbell bench press").performScrollTo().performClick()
        waitText("Warmup")
        pause()
        ui.onNodeWithContentDescription("Barbell Bench Press set 1 weight (kg)").performScrollTo().performClick()
        fun key(description: String) {
            pause(280)
            ui.onNode(hasContentDescription(description) and hasClickAction()).performClick()
        }
        weight.forEach { key(if (it == '.') "Decimal point" else it.toString()) }
        key("Next field")
        reps.forEach { key(it.toString()) }
        key("Log set")
        pause(900)
        if (ui.onAllNodesWithTag("Workout keypad").fetchSemanticsNodes().isNotEmpty()) back()
        tap("Finish")
        waitText("Finish workout?")
        pause(800)
        tap("Finish")
        waitText("Workout complete")
        signal("saved", evidence())
        gate("stop") // The recorder force-stops this process instead of closing the activity.
        error("Expected force-stop")
    }

    private fun verifyRestart() {
        history()
        detail()
        signal("reopened", evidence())
        gate("pending")
        back()
        back()
        serverPage()
        waitText("Sync now")
        check(model.sync.state.value.pending == 1)
        signal("queued")
        gate("retry")
        tap("Sync now")
        runBlocking { withTimeout(20_000) { model.sync.state.first { !it.busy && it.pending == 0 && it.error == null } } }
        waitText("Up to date")
        signal("uploaded", evidence())
        gate("show")
        back()
        tap("Workout")
        history()
        detail()
        signal("shown", evidence())
        gate("done")
    }

    private fun receive() {
        history()
        waitText("No workouts yet")
        signal("empty")
        gate("fetch")
        assertTrue(WorkoutStore(context).load().history.isEmpty())
        back()
        serverPage()
        waitText("Sync now")
        pause()
        tap("Sync now")
        ui.waitUntil(20_000) { model.data.value.history.size == 1 && !model.sync.state.value.busy }
        pause()
        back()
        tap("Workout")
        history()
        detail()
        signal("shown", evidence())
        gate("done")
    }
}
