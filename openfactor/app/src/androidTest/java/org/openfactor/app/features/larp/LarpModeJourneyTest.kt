package org.openfactor.app

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LarpModeJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) {
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }

    private fun enter() {
        await(hasText("Settings") and isSelectable())
        compose.onNode(hasText("Settings") and isSelectable()).performClick()
        await(hasText("Larp mode"))
        compose.onNodeWithText("Larp mode").assertIsOff().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        await(hasText("Start Push"))
    }

    private fun journey(active: Workout? = null, run: (WorkoutStore) -> Unit) {
        val store = WorkoutStore(context)
        val original = store.load()
        try {
            store.save(AppData(onboarding = OnboardingState(completed = true), active = active,
                preferences = Preferences(displayName = "Original profile", foodNotes = listOf("Private note")),
                history = listOf(Workout(name = "Personal best", startedAt = 1000, finishedAt = 5000)),
                scaleWeights = listOf(ScaleWeightRecord(weightKg = 86.5))))
            run(store)
        } finally { store.save(original) }
    }

    @Test fun examplesOpenBothSharePreviewsAndSwitchBackToThePersonalLog() = journey { store ->
        ActivityScenario.launch(MainActivity::class.java).use {
            await(hasText("Start workout"))
            val personal = store.load()
            enter()
            compose.onNodeWithContentDescription("Workout history").performClick()
            await(hasText("Past workouts"))
            await(hasContentDescription("Open Legs,", substring = true))
            compose.onNodeWithContentDescription("Back").performClick()
            await(hasText("Start Push"))
            val manage = hasContentDescription("Manage Push")
            compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                .performScrollToNode(manage)
            compose.onNode(manage).performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithText("Share template").performClick()
            await(hasText("Share file"))
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNode(hasText("Food") and isSelectable()).performClick()
            await(hasTestTag("Food day"))
            val day = compose.onNodeWithTag("Food day")
            day.performScrollToNode(hasText("Poha"))
            day.performScrollToNode(hasText("Share day"))
            compose.onNodeWithText("Share day").performSemanticsAction(SemanticsActions.OnClick)
            await(hasTestTag("share-picture"))
            compose.onNodeWithContentDescription("Back").performClick()
            day.performScrollToIndex(0)
            compose.onNodeWithContentDescription("Settings").performClick()
            await(hasText("Larp mode"))
            compose.onNodeWithText("Restore backup").assertDoesNotExist()
            compose.onNodeWithText("Back up and export").assertDoesNotExist()
            compose.onNodeWithText("Larp mode").assertIsOn().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            await(hasText("Settings") and isSelectable())
            compose.onNodeWithText("Exit").assertDoesNotExist()
            assertEquals(personal, store.load())
        }
    }

    @Test fun temporaryEditsNeverReplaceAnActiveWorkoutAndRelaunchStartsPersonal() = journey(Workout(name = "Personal session")) { store ->
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val saved = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await(hasContentDescription("Minimize workout"))
            compose.onNodeWithContentDescription("Minimize workout").performClick()
            val personal = store.load()
            enter()
            scenario.onActivity { activity ->
                val vm = checkNotNull(ViewModelProvider(activity)[LarpMode::class.java].example)
                val sample = vm.data.value
                assertTrue(sample.preferences.foodNotes.isEmpty())
                assertTrue(sample.history.none { it.name == "Personal best" })
                assertTrue(runCatching { vm.sync }.isFailure)
                assertTrue(runCatching { vm.photoStore }.isFailure)
                assertTrue(runCatching { vm.meals }.isFailure)
                val commands = vm.commands
                commands.deleteWorkout(sample.history.last().id)
                commands.deleteFoodEntries(setOf(sample.nutrition.entries.last().id))
                commands.saveScaleWeight(sample.scaleWeights.last().copy(weightKg = 88.0))
                commands.settings { it.copy(displayName = "Only in memory") }
                commands.repeatWorkout(sample.history.first().id)
                val first = vm.data.value.active!!.exercises.first()
                assertTrue(first.sets.first().warmup)
                val original = sample.history.first().exercises.first().sets.filter { it.warmup }
                assertEquals(original.map { it.weightKg }, first.repeatHints!!.filter { it.warmup }.map { it.weightKg })
                commands.editSet(first.id, first.sets.first().id) { it.copy(weightKg = 22.5) }
                assertTrue(vm.flushPendingSaves())
                assertEquals(38, vm.data.value.history.size)
                assertEquals(88.0, vm.data.value.scaleWeights.first().weightKg, .001)
                assertEquals(personal.active!!.id, WorkoutWallClock.withCurrentActive(context) { it?.id })
                assertEquals(sample.nutrition.entries.size - 1, vm.data.value.nutrition.entries.size)
                assertEquals(personal, ViewModelProvider(activity)[WorkoutViewModel::class.java].data.value)
            }
            assertEquals(personal, store.load())
            scenario.recreate()
            await(hasText("Exit"))
            scenario.onActivity { activity ->
                val data = checkNotNull(ViewModelProvider(activity)[LarpMode::class.java].example).data.value
                assertEquals("Only in memory", data.preferences.displayName)
                assertEquals(22.5, data.active!!.exercises.first().sets.first().weightKg!!, .001)
            }
            compose.onNodeWithText("Exit").performClick()
            await(hasContentDescription("Minimize workout"))
            assertEquals(personal, store.load())
            compose.onNodeWithContentDescription("Minimize workout").performClick()
            enter()
            personal
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            await(hasContentDescription("Minimize workout"))
            compose.onNodeWithText("Exit").assertDoesNotExist()
            assertEquals(saved, store.load())
        }
    }
}
