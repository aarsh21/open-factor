package org.openfactor.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.content.IntentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Moving exercises by hand, counting partial reps and sending the finished workout as a picture, through the shipped activity. */
@RunWith(AndroidJUnit4::class)
class ReorderPartialsShareJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var store: WorkoutStore
    private lateinit var before: AppData
    private var activity: ActivityScenario<MainActivity>? = null
    private val catalog by lazy { context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }.associateBy { it.id } }
    private val ids = listOf(
        "19f5c6f170d8808bb424e98de4472a7e", // Barbell bench press
        "1a15c6f170d8802d969ae139f42062fa", // Chest-supported dumbbell row (elbows-in)
        "1a15c6f170d880479d38c49a76cb6b10", // Cable rope triceps pushdown
        "1a15c6f170d88014a710f8ada9a1e94a", // Cable face pull
    )
    private fun title(index: Int) = catalog.getValue(ids[index]).title

    @Before fun seed() {
        store = WorkoutStore(context)
        before = store.load()
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation
            .executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS").close()
    }

    @After fun restore() {
        activity?.close()
        store.save(before)
    }

    private fun launch(done: Boolean = false) {
        val entries = ids.mapIndexed { index, id ->
            SessionExercise(id = "e$index", exerciseId = id, sets = List(2) { LoggedSet(id = "s$index-$it", weightKg = 40.0, reps = 8, completed = done) })
        }
        store.save(AppData(onboarding = OnboardingState(completed = true),
            preferences = Preferences(autoRest = false, rateEffortAfterExercise = false, exerciseAutoNext = false, workoutKeypad = true),
            active = Workout(name = "Pull day", startedAt = System.currentTimeMillis() - 52 * 60_000, exercises = entries, selectedExerciseId = "e0")))
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(15_000) { runCatching { compose.onAllNodesWithText("Warmup").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
        compose.waitForIdle()
    }

    private fun tab(exercise: Int, place: Int) = compose.onNode(hasContentDescription("Select ${title(exercise)}, $place of 4,", substring = true))
    private fun order() = store.load().active!!.exercises.map { it.id }
    private fun awaitOrder(vararg wanted: Int) = compose.waitUntil(5_000) { order() == wanted.map { "e$it" } }
    private fun key(name: String) = compose.onNode(hasContentDescription(name) and hasAnyAncestor(hasTestTag("Workout keypad")))
    private fun reps(set: Int) = compose.onNodeWithContentDescription("${title(0)} set $set reps (Reps)")

    @Test fun holdingAnExerciseAndDraggingItMovesItAndNothingElse() {
        launch()
        val from = tab(0, 1).getBoundsInRootPx()
        val to = tab(2, 3).getBoundsInRootPx()
        tab(0, 1).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(12) { moveBy(Offset((to - from) / 12f, 0f), 24) }
        }
        // Held: it is named, and nothing is saved until it is let go.
        assertEquals(listOf("e0", "e1", "e2", "e3"), order())
        tab(0, 3).performTouchInput { up() }
        awaitOrder(1, 2, 0, 3)
        tab(0, 3).assertIsSelected()
        assertEquals("the exercise in front stays in front", "e0", store.load().active!!.currentExerciseId())
        assertEquals("sets travel with their exercise", listOf("s0-0", "s0-1"), store.load().active!!.exercises[2].sets.map { it.id })

        // A short hold without moving changes nothing, and a tap still opens an exercise.
        tab(1, 1).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf("e1", "e2", "e0", "e3"), order())
        tab(3, 4).performClick()
        compose.waitUntil(5_000) { store.load().active?.selectedExerciseId == "e3" }

        // The same move without dragging, for a screen reader; the ends offer only what can be done.
        val actions = tab(1, 1).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(1, actions.size)
        compose.runOnUiThread { actions.single().action() }
        awaitOrder(2, 1, 0, 3)
    }

    private fun SemanticsNodeInteraction.getBoundsInRootPx() = fetchSemanticsNode().boundsInRoot.center.x

    @Test fun partialRepsAreCountedOnTheKeypadAndReachTheRecordAndThePicture() {
        launch()
        reps(1).performScrollTo().performClick()
        key("Add partial reps").performClick()
        key("3").performClick()
        reps(1).assertTextEquals("8+3")
        key("Log set").performClick()
        compose.waitUntil(5_000) { store.load().active!!.exercises[0].sets[0].completed }
        val logged = store.load().active!!.exercises[0].sets
        assertEquals(8, logged[0].reps)
        assertEquals(3, logged[0].partialReps)
        assertNull("partials are for the set they were done in", logged[1].partialReps)

        // Deleting back past the plus leaves whole reps.
        reps(2).performScrollTo().performClick()
        key("Add partial reps").performClick()
        key("2").performClick()
        reps(2).assertTextEquals("8+2")
        repeat(2) { key("Delete").performClick() }
        reps(2).assertTextEquals("8")
        assertNull(store.load().active!!.exercises[0].sets[1].partialReps)
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    @Test fun aFinishedWorkoutIsSharedAsAPictureAtFullSize() {
        val saved = launchFinished()
        compose.onNodeWithText("Share").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("share-picture").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasTestTag("share-picture") and hasContentDescription("Total picture: ${saved.name}, ", substring = true)).assertIsDisplayed()
        assertPicture(sent(), 1080, 1920, "image/png")
        compose.onNodeWithText("Post").performClick()
        compose.waitForIdle()
        assertPicture(sent(), 1080, 1350, "image/png")
        // The photo page asks for a photo instead of offering an empty picture.
        compose.onNode(hasText("Photo") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Choose photo").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Share").assertCountEquals(1)
        // Back leaves nothing open.
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("share-picture").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(saved.name).assertExists()
    }

    private fun launchFinished(): Workout {
        val start = System.currentTimeMillis() - 26 * 60 * 60_000L
        val workout = Workout(name = "Pull day", startedAt = start, finishedAt = start + 52 * 60_000L, exercises = ids.mapIndexed { index, id ->
            SessionExercise(exerciseId = id, sets = List(3) { LoggedSet(weightKg = 40.0, reps = 10 - it, partialReps = if (it == 2) index + 1 else null, completed = true) })
        })
        store.save(AppData(onboarding = OnboardingState(completed = true), history = listOf(workout)))
        activity = ActivityScenario.launch(MainActivity::class.java)
        openFinished(workout)
        return workout
    }

    private fun openFinished(workout: Workout) {
        compose.waitUntil(15_000) { runCatching { compose.onAllNodesWithContentDescription("Workout history").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
        compose.onNodeWithContentDescription("Workout history").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(workout.name, substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(workout.name, substring = true).onFirst().performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Share").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Presses Share and catches Android's sheet before it covers the app. */
    private fun sent(): Intent {
        var caught: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == Intent.ACTION_CHOOSER) { caught = intent; Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null) } else null
        }
        instrumentation.addMonitor(monitor)
        try {
            compose.onAllNodesWithText("Share").onLast().performClick() // The summary's own is behind this page.
            compose.waitUntil(15_000) { caught != null }
        } finally { instrumentation.removeMonitor(monitor) }
        return IntentCompat.getParcelableExtra(caught!!, Intent.EXTRA_INTENT, Intent::class.java)!!
    }

    private fun assertPicture(intent: Intent, width: Int, height: Int, type: String) {
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals(type, intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)!!
        val picture = context.contentResolver.openInputStream(uri)!!.use(BitmapFactory::decodeStream)
        assertEquals(width to height, picture.width to picture.height)
        // The foot of the picture is the person's reps, so it cannot be one flat colour.
        val foot = (0 until width step 3).mapTo(HashSet()) { picture.getPixel(it, height - 12) }
        assertTrue("the picture is drawn", foot.size > 1)
    }
}
