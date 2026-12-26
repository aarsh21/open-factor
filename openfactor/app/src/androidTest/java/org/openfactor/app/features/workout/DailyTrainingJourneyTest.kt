package org.openfactor.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The everyday loop in the shipped activity: what's next, one-tap sets, rest, finish, what changed. */
@RunWith(AndroidJUnit4::class)
class DailyTrainingJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val bench = "19f5c6f170d8808bb424e98de4472a7e"
    private val bar = "Barbell Bench Press"
    private val day = 86_400_000L

    private fun exists(matcher: SemanticsMatcher) =
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { exists(matcher) }
    private fun awaitGone(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { !exists(matcher) }

    private val push = Routine(id = "push", name = "Push day", exerciseIds = listOf(bench),
        prescriptions = listOf(TemplateExercise(exerciseId = bench, sets = 2, restSeconds = 120)))
    private val pull = push.copy(id = "pull", name = "Pull day")

    private fun past(id: String, daysAgo: Int, routine: Routine, weight: Double = 80.0) = Workout(
        id = id, name = routine.name, routineId = routine.id, startedAt = System.currentTimeMillis() - daysAgo * day,
        finishedAt = System.currentTimeMillis() - daysAgo * day + 3_600_000L,
        exercises = listOf(SessionExercise(exerciseId = bench, sets = List(2) {
            LoggedSet(weightKg = weight, reps = 8, rir = 1, completed = true)
        })),
    )

    private fun journey(data: AppData, test: (WorkoutStore) -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS"
            ).use { pipe -> java.io.FileInputStream(pipe.fileDescriptor).use { it.readBytes() } }
        }
        try {
            store.save(data.copy(onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use { test(store) }
        } finally {
            store.save(before)
        }
    }

    private val prefs = Preferences(rateEffortAfterExercise = false)

    @Test fun upNextToSummaryRepeatsLastTimeWithOneTapPerSet() = journey(AppData(
        preferences = prefs, routines = listOf(push, pull), history = listOf(past("b", 2, pull), past("a", 5, push)),
    )) { store ->
        // Pull was last, so Push leads the page.
        await(hasTestTag("up-next"))
        compose.onNodeWithText("Start Push day").assertIsDisplayed().performClick()

        // Hints are visible, not entered.
        await(hasContentDescription("$bar set 1 weight (kg), last time 80"))
        assertTrue(store.load().active!!.exercises.single().sets.all { it.weightKg == null && it.reps == null })
        compose.onNodeWithText("Finish").assertIsNotEnabled()

        // One tap logs the first set as last time and starts rest where the thumb is.
        compose.onNodeWithContentDescription("Complete set 1 for $bar").assertIsEnabled().performClick()
        await(hasTestTag("rest-dock"))
        compose.onNodeWithContentDescription("$bar set 1 weight (kg)").assertTextContains("80")
        compose.runOnIdle {
            val sets = store.load().active!!.exercises.single().sets
            assertEquals(Triple(80.0, 8, true), sets[0].let { Triple(it.weightKg, it.reps, it.completed) })
            assertNull("Effort is never repeated", sets[0].rir)
            assertEquals(Triple(null, null, false), sets[1].let { Triple(it.weightKg, it.reps, it.completed) })
        }
        val until = store.load().active!!.restUntil
        compose.onNodeWithText("+30s").performClick()
        compose.waitUntil(5_000) { store.load().active!!.restUntil == until + 30_000 }
        compose.onNodeWithText("Skip").performClick()
        awaitGone(hasTestTag("rest-dock"))

        // Progress is one key: +2.5 starts from the hint. Log set accepts the other hint.
        compose.onNodeWithContentDescription("$bar set 2 weight (kg), last time 80").performClick()
        await(hasContentDescription("Increase by 2.5 kg"))
        compose.onNodeWithContentDescription("Increase by 2.5 kg").performClick()
        compose.onNodeWithText("Log set").performClick()
        await(hasText("Finish workout"))
        compose.runOnIdle {
            val set = store.load().active!!.exercises.single().sets[1]
            assertEquals(Triple(82.5, 8, true), Triple(set.weightKg, set.reps, set.completed))
        }

        // With nothing left, finishing is the one loud action, and the summary says what changed.
        compose.onNodeWithText("Finish workout").performScrollTo().performClick()
        await(hasText("Finish workout?"))
        compose.onNodeWithText("2 sets logged.").assertIsDisplayed()
        compose.onAllNodesWithText("Finish").onLast().performClick()
        await(hasTestTag("summary-hero"))
        compose.onNodeWithText(" more than ", substring = true).assertExists()
        compose.onNodeWithText("Done").assertIsDisplayed().performClick()

        // Home has already moved on to the next template.
        await(hasText("Start Pull day"))
    }

    @Test fun anInvalidEntryBlocksLoggingInsteadOfBeingReplaced() = journey(AppData(
        preferences = prefs.copy(workoutKeypad = false), history = listOf(past("a", 2, push)),
        active = Workout(name = "Push", exercises = listOf(SessionExercise(exerciseId = bench, sets = listOf(LoggedSet())))),
    )) { store ->
        await(hasContentDescription("$bar set 1 reps (Reps), last time 8"))
        compose.onNodeWithContentDescription("Complete set 1 for $bar").assertIsEnabled()
        compose.onNodeWithContentDescription("$bar set 1 reps (Reps), last time 8").performTextReplacement("0")
        compose.onNodeWithContentDescription("Complete set 1 for $bar").assertIsNotEnabled()
        compose.onNodeWithContentDescription("$bar set 1 reps (Reps)").performTextReplacement("")
        compose.onNodeWithContentDescription("Complete set 1 for $bar").assertIsEnabled()
        assertFalse(store.load().active!!.exercises.single().sets.single().completed)
    }

    @Test fun undoSitsAboveTheRestTimerInsteadOfOverIt() = journey(AppData(
        preferences = prefs, history = listOf(past("a", 2, push)),
        active = Workout(name = "Push", exercises = listOf(SessionExercise(exerciseId = bench, sets = List(3) { LoggedSet() }))),
    )) { store ->
        await(hasContentDescription("Complete set 1 for $bar"))
        compose.onNodeWithContentDescription("Complete set 1 for $bar").performClick()
        await(hasTestTag("rest-dock"))
        val delete = compose.onNodeWithContentDescription("Complete set 3 for $bar").fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].single { it.label == "Delete set" }
        compose.runOnIdle { delete.action() }
        await(hasText("Set 3 removed"))
        compose.waitForIdle()
        val undo = compose.onNodeWithText("Undo").getUnclippedBoundsInRoot()
        val dock = compose.onNodeWithTag("rest-dock").getUnclippedBoundsInRoot()
        assertTrue("Undo (${undo.bottom}) must clear the timer (${dock.top})", undo.bottom <= dock.top)
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { store.load().active!!.exercises.single().sets.size == 3 }
    }

    @Test fun savingFromTheMenuFinishAndHistoryKeepsCountsWithBlankNumbers() = journey(AppData(
        preferences = prefs.copy(autoRest = false),
        active = Workout(name = "Push", exercises = listOf(SessionExercise(exerciseId = bench, sets = listOf(
            LoggedSet(warmup = true, weightKg = 20.0, reps = 10, completed = true),
            LoggedSet(weightKg = 60.0, reps = 5, completed = true), LoggedSet(),
        )))),
    )) { store ->
        val expected = TemplateExercise(bench, 2, null, null, null, warmupSets = 1)
        val save = "Save as workout template"
        await(hasContentDescription("Workout options"))
        compose.onNodeWithContentDescription("Workout options").performClick()
        compose.onNodeWithText(save).performScrollTo().performClick()
        await(hasText("Template saved"))
        assertEquals(expected, store.load().routines.single().prescriptions.single())
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { store.load().routines.isEmpty() }
        compose.onNodeWithText("Finish").performClick()
        await(hasText("Finish workout?"))
        compose.onNodeWithText(save).performClick()
        compose.onAllNodesWithText("Finish").onLast().performClick()
        await(hasTestTag("summary-hero"))
        assertEquals(expected, store.load().routines.single().prescriptions.single())
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(save))
        compose.onNodeWithText(save).performScrollTo().performClick()
        await(hasText("Template saved"))
        val saved = store.load()
        assertEquals(2, saved.routines.size)
        assertEquals(expected, saved.routines.last().prescriptions.single())
        assertEquals(60.0, saved.history.single().exercises.single().sets[1].weightKg)
        assertTrue(saved.routines.last().toWorkout(1).exercises.single().sets.all { it.weightKg == null && it.reps == null })
    }

    @Test fun discardingNeedsADeliberateHold() = journey(AppData(
        preferences = prefs,
        active = Workout(name = "Push", exercises = listOf(SessionExercise(exerciseId = bench, sets = listOf(
            LoggedSet(weightKg = 60.0, reps = 5, completed = true), LoggedSet(),
        )))),
    )) { store ->
        await(hasContentDescription("Workout options"))
        compose.onNodeWithContentDescription("Workout options").performClick()
        compose.onNodeWithText("Discard workout").performClick()
        await(hasText("Discard workout?"))
        compose.onNodeWithText("1 logged set will be lost.", substring = true).assertIsDisplayed()
        val hold = compose.onNode(hasText("Discard workout") and hasClickAction())
        compose.waitForIdle()
        hold.performTouchInput { down(center); advanceEventTime(120); up() }
        compose.waitForIdle()
        assertNotNull("A tap must not discard", store.load().active)
        hold.performTouchInput { down(center) }
        compose.waitUntil(10_000) { store.load().active == null }
        await(hasText("Start workout"))
    }
}
