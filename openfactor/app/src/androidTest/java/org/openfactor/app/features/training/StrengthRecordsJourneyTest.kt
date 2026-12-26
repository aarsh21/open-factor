package org.openfactor.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Last-time hints, the add-weight cue, the plate calculator and summary records in the shipped activity. */
@RunWith(AndroidJUnit4::class)
class StrengthRecordsJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val bench = "19f5c6f170d8808bb424e98de4472a7e"
    private val day = 86_400_000L

    private fun exists(matcher: SemanticsMatcher) =
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { exists(matcher) }
    private fun awaitText(text: String, substring: Boolean = false) = await(hasText(text, substring))

    private fun past(id: String, daysAgo: Int, weight: Double) = Workout(
        id = id, name = "Push", startedAt = System.currentTimeMillis() - daysAgo * day,
        finishedAt = System.currentTimeMillis() - daysAgo * day + 3_600_000L,
        exercises = listOf(SessionExercise(exerciseId = bench, sets = listOf(
            LoggedSet(weightKg = 40.0, reps = 10, completed = true, warmup = true),
            LoggedSet(weightKg = weight, reps = 8, completed = true, targetRepsMin = 6, targetRepsMax = 8),
            LoggedSet(weightKg = weight, reps = 8, completed = true, targetRepsMin = 6, targetRepsMax = 8),
        ))),
    )

    private fun grantNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS"
            ).use { descriptor -> java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() } }
        }
    }

    @Test fun historyMenuSavesTheSelectedWorkoutAndOffersUndoWithoutLeavingHistory() {
        val store = WorkoutStore(context)
        val before = store.load()
        val older = past("older", 3, 75.0).copy(name = "Light day")
        val history = listOf(past("newer", 1, 95.0), older)
        try {
            store.save(AppData(onboarding = OnboardingState(completed = true), history = history))
            ActivityScenario.launch(MainActivity::class.java).use {
                await(hasContentDescription("Workout history"))
                compose.onNodeWithContentDescription("Workout history").performClick()
                await(hasContentDescription("Actions for Light day"))
                compose.onNodeWithContentDescription("Actions for Light day").performScrollTo().performClick()
                compose.onNodeWithText("Open workout").assertIsDisplayed()
                compose.onNodeWithText("Repeat workout").assertIsDisplayed()
                compose.onNodeWithText("Save as workout template").assertIsDisplayed().performClick()
                awaitText("Template saved")
                compose.onNodeWithText("Workout history").assertIsDisplayed()
                compose.onNodeWithText("Open workout").assertDoesNotExist()
                val saved = store.load()
                assertNull(saved.active)
                assertEquals(history, saved.history)
                val template = saved.routines.single()
                assertEquals(older.name, template.name)
                assertEquals(TemplateExercise(bench, 2, null, null, null, warmupSets = 1), template.prescriptions.single())
                compose.onNodeWithText("Undo").performClick()
                compose.waitUntil(5_000) { store.load().routines.isEmpty() }
                assertEquals(history, store.load().history)
            }
        } finally {
            store.save(before)
        }
    }

    @Test fun repeatFromHistoryUsesThatDaysWarmupAndWorkingWeights() {
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            grantNotifications()
            store.save(AppData(onboarding = OnboardingState(completed = true),
                preferences = Preferences(autoRest = false, rateEffortAfterExercise = false),
                history = listOf(past("newer", 1, 95.0), past("older", 3, 75.0).copy(name = "Light day"))))
            activity = ActivityScenario.launch(MainActivity::class.java)
            await(hasContentDescription("Workout history"))
            compose.onNodeWithContentDescription("Workout history").performClick()
            awaitText("Light day", true)
            compose.onAllNodesWithText("Light day", substring = true).onFirst().performScrollTo().performClick()
            awaitText("Repeat workout")
            compose.onNodeWithText("Repeat workout").performClick()
            awaitText("Warmup")
            val bar = "Barbell Bench Press"
            compose.onNodeWithContentDescription("$bar warmup set 1 weight (kg), last time 40").assertExists()
            for (row in 1..2) compose.onNodeWithContentDescription("$bar set $row weight (kg), last time 75").assertExists()
            assertTrue(store.load().active!!.exercises.single().sets.all { !it.completed && it.weightKg == null })
            compose.onNodeWithContentDescription("Complete set 1 for $bar").performScrollTo().performClick()
            val rows = store.load().active!!.exercises.single().sets
            assertEquals(75.0, rows[1].weightKg)
            assertEquals(8, rows[1].reps)
            assertFalse(rows[0].completed)
        } finally {
            activity?.close()
            store.save(before)
        }
    }

    @Test fun lastTimeHintsPlateCalculatorAndSummaryRecords() {
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            grantNotifications()
            store.save(AppData(
                onboarding = OnboardingState(completed = true),
                preferences = Preferences(autoRest = false, workoutKeypad = false, rateEffortAfterExercise = false),
                history = listOf(past("older", 5, 80.0), past("newer", 2, 85.0)),
                active = Workout(name = "Push", exercises = listOf(SessionExercise(exerciseId = bench, sets = listOf(
                    LoggedSet(warmup = true), LoggedSet(), LoggedSet(),
                )))),
            ))
            activity = ActivityScenario.launch(MainActivity::class.java)
            awaitText("Warmup")

            // Last time's values pair by kind and position, and only hint: nothing is entered.
            compose.onNodeWithContentDescription("Barbell Bench Press set 1 weight (kg), last time 85").assertExists()
            compose.onNodeWithContentDescription("Barbell Bench Press set 2 reps (Reps), last time 8").assertExists()
            compose.onNodeWithContentDescription("Barbell Bench Press warmup set 1 weight (kg), last time 40").assertExists()
            compose.onNodeWithText("Consider adding weight", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Guide").performClick()
            awaitText("History")
            compose.onAllNodesWithText("History").onLast().performClick()
            await(hasTestTag("exercise-strength-$bench"))
            compose.onNodeWithContentDescription("Heaviest weight: 85 kg × 8").assertExists()
            compose.onNodeWithContentDescription("Close info").performClick()
            compose.waitUntil(15_000) { !exists(hasTestTag("exercise-strength-$bench")) }
            compose.runOnIdle { assertTrue(store.load().active!!.exercises.single().sets.all { it.weightKg == null && it.reps == null }) }

            // The plate calculator starts from last time's matching working weight.
            compose.onNodeWithContentDescription("Exercise options for Barbell Bench Press").performClick()
            compose.onNodeWithText("Plate calculator").performClick()
            awaitText("25 + 5 + 2.5 kg per side")
            compose.onNode(hasSetTextAction() and hasText("Total weight (kg)", substring = true)).performTextReplacement("101")
            awaitText("Closest without going over: 100 kg", substring = true)
            compose.onNodeWithContentDescription("Close plate calculator").performClick()
            compose.waitUntil(10_000) { !exists(hasText("Each side")) }

            compose.onNodeWithContentDescription("Barbell Bench Press set 1 weight (kg), last time 85").performScrollTo().performTextReplacement("87.5")
            // Once a field has a value, the hint and its spoken "last time" both go away.
            compose.onNodeWithContentDescription("Barbell Bench Press set 1 weight (kg)").assertExists()
            compose.onNodeWithContentDescription("Barbell Bench Press set 1 reps (Reps), last time 8").performTextReplacement("8")
            compose.onNodeWithContentDescription("Complete set 1 for Barbell Bench Press").performClick()
            compose.waitUntil(10_000) { !exists(hasText("Consider adding weight", substring = true)) }

            compose.onNodeWithText("Finish").performClick()
            awaitText("Finish workout?")
            compose.onAllNodesWithText("Finish").onLast().performClick()
            awaitText("Workout complete")
            await(hasTestTag("personal-records"))
            compose.onNodeWithText("1 personal record").assertExists()
            compose.onNodeWithContentDescription("New heaviest weight: 87.5 kg × 8. Previous best 85 kg × 8.", substring = true, useUnmergedTree = true).assertExists()
        } finally {
            activity?.close()
            store.save(before)
        }
    }
}
