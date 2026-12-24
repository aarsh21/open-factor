package org.openfactor.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Correcting a logged set keeps it logged, and open session dialogs survive activity recreation. */
@RunWith(AndroidJUnit4::class)
class LoggedSetCorrectionJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    // Asked on the first workout, its dialog would keep the app from ever coming to the front.
    @Before fun allowNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun exists(matcher: SemanticsMatcher) =
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { exists(matcher) }
    private fun awaitText(text: String, substring: Boolean = false) = await(hasText(text, substring))
    private fun key(description: String) = compose.onNode(hasContentDescription(description) and hasClickAction())
    private fun editable(text: String) = SemanticsMatcher("editable text \"$text\"") {
        it.config.getOrNull(SemanticsProperties.EditableText)?.text == text
    }
    private fun reps(set: Int) = compose.onNodeWithContentDescription("Barbell Bench Press set $set reps (Reps)")
    private fun ActivityScenario<MainActivity>.active(): Workout? {
        var active: Workout? = null
        onActivity { active = ViewModelProvider(it)[WorkoutViewModel::class.java].data.value.active }
        return active
    }

    private fun bench() = context.assets.open("catalog.json").bufferedReader()
        .use { DataCodec.catalog(it.readText()) }.first { it.name.equals("Barbell bench press", ignoreCase = true) }

    @Test fun correctingALoggedSetThroughEmptyKeepsItLoggedAndBlocksFinishWhileBlank() {
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            val entry = SessionExercise(id = "fix-entry", exerciseId = bench().id, sets = listOf(
                LoggedSet(id = "fix-first", weightKg = 60.0, reps = 8, completed = true),
                LoggedSet(id = "fix-second", weightKg = 60.0, reps = 8),
            ))
            store.save(AppData(
                onboarding = OnboardingState(completed = true),
                // Rest is on: an edit that re-logged the set would start it again.
                preferences = Preferences(autoRest = true, showRir = false, rateEffortAfterExercise = false),
                active = Workout(id = "fix-workout", name = "Correction", exercises = listOf(entry), selectedExerciseId = entry.id),
            ))
            val scenario = ActivityScenario.launch(MainActivity::class.java).also { activity = it }
            awaitText("Warmup")

            // Backspace on the focused, prefilled 8 empties the field.
            reps(1).performScrollTo().performClick()
            compose.onNodeWithTag("Workout keypad").assertIsDisplayed()
            key("Delete").performClick()
            reps(1).assert(editable("")).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            compose.onNodeWithContentDescription("Mark set incomplete 1 for Barbell Bench Press").assertExists()
            compose.onNodeWithTag("set-correction-fix-first").assertExists()
            compose.waitForIdle()
            scenario.active()!!.let { active ->
                val set = active.exercises.single().sets.first()
                assertTrue(set.completed)
                assertNull(set.reps)
                assertEquals(0L, active.restUntil)
            }

            // Finish names the problem instead of saving a blank logged set.
            key("Hide keypad").performClick()
            compose.onNodeWithText("Finish").performClick()
            awaitText("Fix logged sets first")
            // The same message is shown inline under the rows; this one is the dialog's.
            compose.onNode(hasText("Barbell Bench Press · Set 1 is logged without a valid reps", substring = true) and !hasTestTag("set-correction-fix-first")).assertExists()
            compose.onNodeWithText("Close").performClick()
            compose.runOnIdle {
                assertNotNull(store.load().active)
                assertTrue(store.load().history.none { it.id == "fix-workout" })
            }

            // The corrected value lands on the still-logged set; rest and selection are untouched.
            reps(1).performScrollTo().performClick()
            key("1").performClick()
            key("0").performClick()
            reps(1).assert(editable("10")).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
            compose.onNodeWithTag("set-correction-fix-first").assertDoesNotExist()
            compose.waitForIdle()
            scenario.active()!!.let { active ->
                assertEquals(LoggedSet(id = "fix-first", weightKg = 60.0, reps = 10, completed = true), active.exercises.single().sets.first())
                assertEquals(0L, active.restUntil)
                assertEquals("fix-entry", active.selectedExerciseId)
            }
            key("Hide keypad").performClick()
            compose.onNodeWithText("Finish").performClick()
            awaitText("Finish workout?")
            compose.onAllNodesWithText("Finish").onLast().performClick()
            awaitText("Workout complete")
            compose.runOnIdle {
                val saved = store.load().history.first { it.id == "fix-workout" }
                assertEquals(10, saved.exercises.single().sets.first().reps)
                assertTrue(saved.exercises.single().sets.first().completed)
            }
        } finally {
            activity?.close()
            store.save(before)
        }
    }

    @Test fun workoutNotesAndTargetsDialogsKeepTypedTextAcrossRecreation() {
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            val entry = SessionExercise(id = "rotate-entry", exerciseId = bench().id, sets = listOf(
                LoggedSet(id = "rotate-first"), LoggedSet(id = "rotate-second"),
            ))
            store.save(AppData(
                onboarding = OnboardingState(completed = true),
                preferences = Preferences(autoRest = false, workoutKeypad = false, rateEffortAfterExercise = false),
                active = Workout(id = "rotate-workout", name = "Rotation", exercises = listOf(entry), selectedExerciseId = entry.id),
            ))
            val scenario = ActivityScenario.launch(MainActivity::class.java).also { activity = it }
            awaitText("Warmup")

            compose.onNodeWithContentDescription("Workout options").performClick()
            compose.onNodeWithText("Workout notes").performClick()
            await(hasSetTextAction() and hasText("Workout notes"))
            compose.onNode(hasSetTextAction() and hasText("Workout notes")).performTextInput("Felt strong today")
            scenario.recreate()
            await(hasSetTextAction() and hasText("Felt strong today", substring = true))
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(10_000) { store.load().active?.notes == "Felt strong today" }

            compose.onNodeWithContentDescription("Exercise options for Barbell Bench Press").performClick()
            compose.onNodeWithText("Targets & rest").performClick()
            awaitText("Workout targets")
            compose.onNodeWithContentDescription("Set 1 Reps min target").performTextInput("6")
            compose.onNodeWithContentDescription("Set 1 Reps max target").performTextInput("8")
            compose.onNode(hasSetTextAction() and hasText("Set rest timers (seconds)")).performTextInput("90")
            scenario.recreate()
            awaitText("Workout targets")
            compose.onNodeWithContentDescription("Set 1 Reps min target").assertTextContains("6")
            compose.onNodeWithContentDescription("Set 1 Reps max target").assertTextContains("8")
            compose.onNode(hasSetTextAction() and hasText("90")).assertExists()
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(10_000) { store.load().active?.exercises?.single()?.restSeconds == 90 }
            val first = store.load().active!!.exercises.single().sets.first()
            assertEquals(6, first.targetRepsMin)
            assertEquals(8, first.targetRepsMax)
        } finally {
            activity?.close()
            store.save(before)
        }
    }
}
