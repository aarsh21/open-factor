package org.openfactor.app

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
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
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Moving exercises by hand, counting partial reps, and renaming the finished workout and sending it as a picture, through the shipped activity. */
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

    @Test fun anExerciseTakenOutOfTheHandGoesBackToItsPlace() {
        launch()
        val from = tab(0, 1).getBoundsInRootPx()
        val to = tab(2, 3).getBoundsInRootPx()
        tab(0, 1).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(12) { moveBy(Offset((to - from) / 12f, 0f), 24) }
        }
        tab(0, 3).performTouchInput { cancel() }
        tab(0, 1).assertExists()
        assertEquals(listOf("e0", "e1", "e2", "e3"), order())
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
        compose.onNode(hasTestTag("share-picture") and hasContentDescription("Best lift picture: ${saved.name}, ", substring = true)).assertIsDisplayed()
        assertPicture(sent(), 1080, 1920, "image/png")
        compose.onNodeWithText("Post").performClick()
        compose.waitForIdle()
        assertPicture(sent(), 1080, 1350, "image/png")
        // All of them can be reached from the small ones, and each is sent as it is seen. One day is not a month.
        for (each in listOf("Plates", "Glass", "Flowers", "Vinyl", "Layers", "Receipt", "Cuts", "City", "Line-up", "Total", "Exercises")) {
            style(each).performClick()
            style(each).assertIsSelected()
            shown("$each picture: ${saved.name}, ")
            assertPicture(sent(), 1080, 1350, "image/png")
        }
        assertFalse(offered("Month"))
        assertFalse("every one of them was as heavy", offered("Bold"))
        // The colour it stands on is theirs to choose, and the picture that is sent has it.
        compose.onNodeWithContentDescription("Paper").performClick()
        compose.onNodeWithContentDescription("Paper").assertIsSelected()
        assertEquals("paper is light", true, corner(sent()).let { android.graphics.Color.luminance(it) > .8f })
        // Back leaves nothing open.
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("share-picture").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(saved.name).assertExists()
    }

    @Test fun aPhotoIsGivenALookAndComesBackOff() {
        launchFinished()
        compose.onNodeWithText("Share").performClick()
        val photo = File(context.cacheDir, "share-journey.jpg")
        Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(170, 120, 80)) }
            .let { bitmap -> photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        try {
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Add photo").fetchSemanticsNodes().isNotEmpty() }
            choosing(photo) { compose.onNodeWithContentDescription("Add photo").performClick() }
            compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("Mono").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Original").assertIsSelected()
            // The number is a window in a page of its own colour. On the next picture the photo is everywhere, and no colour is offered.
            style("Layers").performClick()
            shown("Layers picture: ")
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Paper").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Paper").performScrollTo().performClick()
            assertTrue("the page around it is paper", android.graphics.Color.luminance(corner(sent())) > .8f)
            style("Flowers").performClick()
            shown("Flowers picture: ")
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Paper").fetchSemanticsNodes().isEmpty() }
            assertPicture(sent(), 1080, 1920, "image/jpeg")
            val warm = middle(sent())
            assertTrue("the photo is in the picture", android.graphics.Color.red(warm) > android.graphics.Color.blue(warm) + 20)
            compose.onNodeWithContentDescription("Mono").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Mono").assertIsSelected()
            val grey = middle(sent())
            assertTrue("mono has no colour left", listOf(android.graphics.Color.red(grey), android.graphics.Color.green(grey), android.graphics.Color.blue(grey)).let { it.max() - it.min() < 12 })
            if (SharePicture.canKeep) keepsAgainAfterMoving()
            // The way back is as short as the way in.
            compose.onNodeWithContentDescription("Remove photo").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Mono").fetchSemanticsNodes().isEmpty() }
            assertPicture(sent(), 1080, 1920, "image/png")
        } finally { photo.delete() }
    }

    @Test fun tappingTheNameOfAFinishedWorkoutRenamesItEverywhere() {
        val saved = launchFinished()
        fun name() = store.load().history.single().name
        compose.onNode(hasText(saved.name) and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Workout name").assertIsFocused().performTextReplacement("Back and biceps")
        assertEquals("nothing is saved while typing", saved.name, name())
        compose.onNodeWithContentDescription("Workout name").performImeAction()
        compose.waitUntil(5_000) { name() == "Back and biceps" }
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { name() == saved.name }
        // Back finishes the name, not the page; an empty one changes nothing.
        compose.onNode(hasText(saved.name) and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Workout name").performTextReplacement("Rows")
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { name() == "Rows" }
        compose.onNode(hasText("Rows") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Workout name").performTextReplacement(" ")
        compose.onNodeWithContentDescription("Workout name").performImeAction()
        compose.onNode(hasText("Rows") and hasClickAction()).assertExists()
        assertEquals("Rows", name())
        assertEquals("only the name changed", listOf(saved.copy(name = "Rows")), store.load().history)
    }

    @Test fun aPanoramaIsReadSharpAndOnlyItsMiddleIsKept() {
        val photo = File(context.cacheDir, "share-panorama.jpg")
        Bitmap.createBitmap(12000, 1920, Bitmap.Config.RGB_565).apply { eraseColor(android.graphics.Color.rgb(20, 120, 80)) }
            .let { bitmap -> photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 60, it) }; bitmap.recycle() }
        try {
            val read = kotlinx.coroutines.runBlocking { context.sharePhoto(Uri.fromFile(photo)) }!!
            assertEquals(2160, read.width)
            assertTrue("${read.height}", read.height in 1300..1920)
        } finally { photo.delete() }
    }

    @Test fun aNameThatIsStillBeingTypedIsOnThePictureToo() {
        launchFinished()
        compose.onNode(hasText("Pull day") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Workout name").performTextReplacement("Rows")
        compose.onNodeWithText("Share").performClick()
        shown("picture: Rows, ")
        assertEquals("Rows", store.load().history.single().name)
    }

    @Test fun aNameThatIsStillBeingTypedDoesNotStopRepeatOrDelete() {
        val saved = launchFinished()
        fun type(from: String, to: String) {
            compose.onNode(hasText(from) and hasClickAction()).performClick()
            compose.onNodeWithContentDescription("Workout name").performTextReplacement(to)
        }
        type(saved.name, "Rows")
        compose.onNodeWithContentDescription("Delete workout").performClick()
        compose.onNodeWithText("Delete workout?").assertIsDisplayed()
        assertEquals("Rows", store.load().history.single().name)
        compose.onNodeWithText("Cancel").performClick()
        // The way back is offered above what the page ends with, never on top of it.
        fun bounds(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        assertTrue(bounds("Undo").bottom <= bounds("Repeat workout").top)
        type("Rows", "Curls")
        compose.onNodeWithText("Repeat workout").performClick()
        compose.waitUntil(5_000) { store.load().active != null }
        assertEquals("Curls", store.load().history.single().name)
    }

    /** A picture that was saved is another picture once the photo in it is moved. */
    private fun keepsAgainAfterMoving() {
        val own = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        fun kept() = context.contentResolver.query(own, arrayOf(MediaStore.Images.Media._ID), null, null, null)!!.use { rows -> generateSequence { if (rows.moveToNext()) rows.getLong(0) else null }.toSet() }
        val before = kept()
        try {
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasTestTag("share-picture") and hasContentDescription("Flowers picture: ", substring = true)).performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(120f, 0f), center + Offset(40f, 0f), center + Offset(120f, 0f)) }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(2, (kept() - before).size)
        } finally { (kept() - before).forEach { context.contentResolver.delete(ContentUris.withAppendedId(own, it), null, null) } }
    }

    private val aStyle = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasAnyAncestor(hasTestTag("share-styles"))
    private fun offered(name: String) = runCatching { style(name) }.isSuccess
    private fun style(name: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("share-styles").performScrollToNode(hasContentDescription(name))
        return compose.onNode(hasContentDescription(name) and aStyle)
    }
    private fun shown(start: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasTestTag("share-picture") and hasContentDescription(start, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Answers the photo picker with [photo], whichever picker this Android has. */
    private fun choosing(photo: File, open: () -> Unit) {
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.type?.startsWith("image/") == true) Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo))) else null
        }
        instrumentation.addMonitor(monitor)
        try { open(); compose.waitForIdle() } finally { instrumentation.removeMonitor(monitor) }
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
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Repeat workout").fetchSemanticsNodes().isNotEmpty() }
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

    private fun picture(intent: Intent) = context.contentResolver
        .openInputStream(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)!!)!!.use(BitmapFactory::decodeStream)
    private fun corner(intent: Intent) = picture(intent).getPixel(6, 6)
    private fun middle(intent: Intent) = picture(intent).let { it.getPixel(it.width - 20, it.height / 3) }

    private fun assertPicture(intent: Intent, width: Int, height: Int, type: String) {
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals(type, intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val picture = picture(intent)
        assertEquals(width to height, picture.width to picture.height)
        // Words and numbers stand on it, so it cannot be one flat colour.
        val seen = (0 until height step 9).flatMapTo(HashSet()) { y -> (0 until width step 27).map { picture.getPixel(it, y) } }
        assertTrue("the picture is drawn", seen.size > 1)
    }
}
