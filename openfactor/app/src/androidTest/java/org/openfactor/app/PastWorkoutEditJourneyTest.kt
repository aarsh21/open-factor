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

@RunWith(AndroidJUnit4::class)
class PastWorkoutEditJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun await(text: String) = compose.waitUntil(15_000) {
        runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }
    @Test fun confirmedWarmupConversionKeepsWhatIsWrongWithTheSetItself() {
        val store = WorkoutStore(context)
        val before = store.load()
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            val catalog = context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            val bench = catalog.first { it.name.equals("Barbell bench press", true) }
            val main = LoggedSet(id = "warmup-main", kind = SetKind.MYO, weightKg = 40.0, reps = 8, completed = true)
            val entry = SessionExercise(exerciseId = bench.id, sets = listOf(main,
                LoggedSet(id = "warmup-extra", kind = SetKind.MYO, segmentOf = main.id, weightKg = 40.0, reps = 3, completed = true),
            )).withSplitSides()
            val now = System.currentTimeMillis()
            val saved = Workout(name = "Effort validation", startedAt = now - 120000, finishedAt = now, exercises = listOf(entry))
            store.save(AppData(history = listOf(saved), pastWorkoutEdit = PastWorkoutEdit(saved), onboarding = OnboardingState(completed = true)))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("Edit workout")
            val left = "Edit ${bench.title} Set 1 · Left · Myo"
            compose.onNodeWithContentDescription("$left Weight (kg)").performScrollTo().performTextReplacement("bad")
            compose.onNodeWithText("Save").assertDoesNotExist()
            fun markWarmup() {
                compose.onNodeWithContentDescription("Options for ${bench.title} Set 1 · Left · Myo").performScrollTo().performClick()
                compose.onNodeWithText("Mark as warm-up").performClick()
                await("Remove Myo components?")
            }
            markWarmup()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Save").assertDoesNotExist()
            markWarmup()
            compose.onNodeWithText("Change set type").performClick()
            // Weight remains editable, so its invalid raw text must still block Save.
            compose.onNodeWithText("Save").assertDoesNotExist()
            // A warm-up is a standard set, as in the live logger.
            compose.onNodeWithContentDescription("Edit ${bench.title} Warm-up 1 · Left Weight (kg)")
                .performScrollTo().assertTextContains("bad").performTextReplacement("40")
            compose.onNodeWithText("Save").assertIsDisplayed()
            assertEquals(saved, store.load().history.single())
            compose.onNodeWithText("Save").performClick()
            await("Workout complete")
            assertEquals(entry.sets.take(2).map { it.copy(warmup = true, kind = SetKind.STANDARD) }, store.load().history.single().exercises.single().sets)
        } finally { scenario?.close(); store.save(before) }
    }

    @Test fun markingSavedMyoAsWarmupRequiresConfirmationBeforeRemovingActuals() {
        val store = WorkoutStore(context)
        val before = store.load()
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                    "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS",
                ).use { descriptor -> java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() } }
            }
            val catalog = context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            val bench = catalog.first { it.name.equals("Barbell bench press", true) }
            val main = LoggedSet(id = "myo-main", kind = SetKind.MYO, weightKg = 40.0, reps = 8, completed = true)
            val entry = SessionExercise(id = "myo-entry", exerciseId = bench.id, sets = listOf(
                main,
                LoggedSet(id = "myo-extra", kind = SetKind.MYO, segmentOf = main.id, weightKg = 40.0, reps = 3, completed = true),
            )).withSplitSides()
            val now = System.currentTimeMillis()
            val saved = Workout(id = "past-myo", name = "Saved Myo", startedAt = now - 120000, finishedAt = now, exercises = listOf(entry))
            val active = Workout(id = "separate-active", name = "Active stays unchanged")
            store.save(AppData(history = listOf(saved), active = active, pastWorkoutEdit = PastWorkoutEdit(saved),
                onboarding = OnboardingState(completed = true)))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("Edit workout")
            val options = "Options for ${bench.title} Set 1 · Left · Myo"
            fun markWarmup() {
                compose.onNodeWithContentDescription(options).performScrollTo().performClick()
                compose.onNodeWithText("Mark as warm-up").performClick()
                await("Remove Myo components?")
            }
            markWarmup()
            compose.runOnIdle {
                assertEquals(saved, store.load().pastWorkoutEdit!!.edited)
                assertEquals(saved, store.load().history.single())
            }
            compose.onNodeWithText("Cancel").performClick()
            compose.runOnIdle { assertEquals(entry.sets, store.load().pastWorkoutEdit!!.edited.exercises.single().sets) }
            markWarmup()
            compose.onNodeWithText("Change set type").performClick()
            compose.runOnIdle {
                val edited = store.load().pastWorkoutEdit!!.edited.exercises.single()
                assertEquals(entry.sets.take(2).map { it.copy(warmup = true, kind = SetKind.STANDARD) }, edited.sets)
                assertEquals(saved, store.load().history.single())
                assertEquals(active, store.load().active)
            }
            compose.onNodeWithText("Save").performClick()
            await("Workout complete")
            compose.runOnIdle {
                val data = store.load()
                assertEquals(saved.id, data.history.single().id)
                assertEquals(entry.sets.take(2).map { it.copy(warmup = true, kind = SetKind.STANDARD) }, data.history.single().exercises.single().sets)
                assertEquals(active, data.active)
            }
        } finally { scenario?.close(); store.save(before) }
    }

    @Test fun correctSavedValuesPersistDraftAndCancelWithoutTouchingActiveWorkout() {
        val store = WorkoutStore(context)
        val before = store.load()
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                    "pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS",
                ).use { descriptor -> java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() } }
            }
            val catalog = context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            val bench = catalog.first { it.name.equals("Barbell bench press", true) }
            val now = System.currentTimeMillis()
            val saved = Workout(id = "past-edit", name = "Saved upper", startedAt = now - 120000, finishedAt = now,
                exercises = listOf(SessionExercise(exerciseId = bench.id, sets = listOf(LoggedSet(weightKg = 40.0, reps = 8, completed = true)))))
            val active = Workout(id = "separate-active", name = "Active stays unchanged")
            store.save(AppData(history = listOf(saved), active = active, pastWorkoutEdit = PastWorkoutEdit(saved), onboarding = OnboardingState(completed = true)))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("Edit workout")
            val weight = "Edit Barbell Bench Press Set 1 Weight (kg)"
            compose.onNodeWithContentDescription(weight).performScrollTo().performTextReplacement("wrong")
            compose.onNodeWithText("Save").assertDoesNotExist()
            compose.onNodeWithContentDescription(weight).performTextReplacement("60")
            // Half a rep is no number of reps, and is never quietly rounded.
            val reps = "Edit Barbell Bench Press Set 1 Reps"
            compose.onNodeWithContentDescription(reps).performScrollTo().performTextReplacement("8.5")
            compose.onNodeWithText("Save").assertDoesNotExist()
            compose.onNodeWithContentDescription(reps).performTextReplacement("8")
            compose.runOnIdle {
                assertEquals(40.0, store.load().history.single().exercises.single().sets.single().weightKg!!, .001)
                assertEquals(active, store.load().active)
                assertEquals(60.0, store.load().pastWorkoutEdit!!.edited.exercises.single().sets.single().weightKg!!, .001)
            }
            scenario.recreate()
            await("Edit workout")
            compose.onNodeWithContentDescription(weight).performScrollTo().assertTextContains("60")
            compose.onNodeWithText("Save").performClick()
            await("Workout complete")
            compose.runOnIdle {
                val data = store.load()
                assertEquals(60.0, data.history.single().exercises.single().sets.single().weightKg!!, .001)
                assertEquals(480.0, data.history.single().volumeKg(), .001)
                assertEquals(active, data.active)
                assertNull(data.pastWorkoutEdit)
            }
            compose.onNodeWithContentDescription("Edit workout").performClick()
            await("Edit workout")
            compose.onNodeWithContentDescription(weight).performScrollTo().performTextReplacement("70")
            compose.onNodeWithContentDescription("Back").performClick()
            await("Discard changes?")
            compose.onNodeWithText("Discard", useUnmergedTree = true).performClick()
            await("Workout complete")
            compose.runOnIdle {
                assertEquals(60.0, store.load().history.single().exercises.single().sets.single().weightKg!!, .001)
                assertEquals(active, store.load().active)
                assertNull(store.load().pastWorkoutEdit)
            }
        } finally { scenario?.close(); store.save(before) }
    }

    /** What most people come here for: a weight typed wrong, a set forgotten, a set too many. */
    @Test fun aWeightIsFixedASetAddedAndOneRemovedAndTheFinishedWorkoutSaysSo() {
        val store = WorkoutStore(context)
        val before = store.load()
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            val catalog = context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            val bench = catalog.first { it.name.equals("Barbell bench press", true) }
            val now = System.currentTimeMillis()
            fun set(id: String, kg: Double, reps: Int) = LoggedSet(id = id, weightKg = kg, reps = reps, completed = true)
            val saved = Workout(id = "journey", name = "Push day", startedAt = now - 120000, finishedAt = now,
                exercises = listOf(SessionExercise(id = "bench", exerciseId = bench.id, sets = listOf(set("a", 600.0, 8), set("b", 62.5, 7).copy(partialReps = 3, rir = 1), set("c", 20.0, 1)))))
            store.save(AppData(history = listOf(saved), pastWorkoutEdit = PastWorkoutEdit(saved), onboarding = OnboardingState(completed = true)))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("Edit workout")
            fun sets() = store.load().pastWorkoutEdit!!.edited.exercises.single().sets
            // With nothing changed there is nothing to save.
            compose.onNodeWithText("Save").assertDoesNotExist()
            compose.onNodeWithContentDescription("Edit ${bench.title} Set 1 Weight (kg)").performScrollTo().performTextReplacement("60")
            compose.onNodeWithText("Done").performClick()

            compose.onNodeWithContentDescription("Options for ${bench.title} Set 3").performScrollTo().performClick()
            compose.onNodeWithText("Remove set").performClick()
            await("Undo")
            compose.waitUntil(5_000) { sets().map { it.id } == listOf("a", "b") }
            compose.onNodeWithText("Undo").performClick()
            compose.waitUntil(5_000) { sets().map { it.id } == listOf("a", "b", "c") }
            compose.onNodeWithContentDescription("Options for ${bench.title} Set 3").performScrollTo().performClick()
            compose.onNodeWithText("Remove set").performClick()
            compose.waitUntil(5_000) { sets().map { it.id } == listOf("a", "b") }

            compose.onNodeWithText("Add set").performScrollTo().performClick()
            compose.waitUntil(5_000) { sets().size == 3 }
            // An added set was done like the one before it, and its weight is ready to be typed over.
            assertTrue(sets().last().completed)
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithContentDescription("Edit ${bench.title} Set 3 Weight (kg)").assertIsFocused() }.isSuccess }
            compose.onNodeWithContentDescription("Edit ${bench.title} Set 3 Weight (kg)").performTextReplacement("65")
            compose.onNodeWithContentDescription("Edit ${bench.title} Set 3 Reps").performScrollTo().performTextReplacement("5")
            compose.onNodeWithText("Done").performClick()

            // Reps left are rated on a sheet, where nothing but a rating can be given.
            compose.onNodeWithContentDescription("${bench.title} Set 1 reps left: not noted").performScrollTo().performClick()
            compose.onNode(hasText("2") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
            compose.waitUntil(5_000) { sets().first().rir == 2 }

            assertEquals(saved, store.load().history.single())
            compose.onNodeWithText("Save").performClick()
            await("Workout complete")
            val after = store.load().history.single()
            assertEquals(listOf(Triple(60.0, 8, 2), Triple(62.5, 7, 1), Triple(65.0, 5, null)), after.exercises.single().sets.map { Triple(it.weightKg!!, it.reps!!, it.rir) })
            assertEquals(3, after.exercises.single().sets[1].partialReps)
            assertEquals(saved.copy(exercises = after.exercises), after)
            assertNull(store.load().pastWorkoutEdit)
            compose.onAllNodesWithText("65", substring = true).onFirst().assertExists()
        } finally { scenario?.close(); store.save(before) }
    }

    /** Whoever ticks a set says it was done, also when a number has to be typed first. Whoever unticks it says it was not. */
    @Test fun whetherASetWasDoneIsWhatThePersonSaid() {
        val store = WorkoutStore(context)
        val before = store.load()
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            val catalog = context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            val bench = catalog.first { it.name.equals("Barbell bench press", true) }
            val now = System.currentTimeMillis()
            val saved = Workout(id = "ticks", name = "Push day", startedAt = now - 120000, finishedAt = now, exercises = listOf(SessionExercise(id = "bench", exerciseId = bench.id,
                sets = listOf(LoggedSet(id = "a", weightKg = 100.0, reps = 8, completed = true), LoggedSet(id = "b", weightKg = 90.0, reps = 8, rir = 2, completed = true), LoggedSet(id = "blank")))))
            store.save(AppData(history = listOf(saved), pastWorkoutEdit = PastWorkoutEdit(saved), onboarding = OnboardingState(completed = true)))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            await("Edit workout")
            fun set(id: String) = store.load().pastWorkoutEdit!!.edited.exercises.single().sets.first { it.id == id }
            val tick = compose.onNodeWithContentDescription("${bench.title} Set 1 completed")
            val reps = compose.onNodeWithContentDescription("Edit ${bench.title} Set 1 Reps")
            tick.performScrollTo().performClick()
            compose.waitUntil(5_000) { !set("a").completed }
            reps.performTextReplacement("")
            reps.performTextReplacement("6")
            compose.waitUntil(5_000) { set("a").reps == 6 }
            assertFalse("correcting a set nobody did does not do it", set("a").completed)
            reps.performTextReplacement("")
            tick.performScrollTo().performClick()
            compose.waitUntil(5_000) { runCatching { reps.assertIsFocused() }.isSuccess }
            reps.performTextReplacement("5")
            compose.waitUntil(5_000) { set("a").completed && set("a").reps == 5 }
            compose.onNodeWithText("Done").performClick()
            // Failure by mistake: the rating comes back with the kind.
            fun kind(name: String) {
                compose.onNode(hasContentDescription("Options for ${bench.title} Set 2", substring = true)).performScrollTo().performClick()
                compose.onNodeWithText(name).performClick()
            }
            kind("Failure")
            compose.waitUntil(5_000) { set("b").rir == 0 }
            kind("Standard")
            compose.waitUntil(5_000) { set("b") == saved.exercises.single().sets[1] }
            // A blank set that is filled in was done, until somebody says otherwise. Removing it and bringing it back changes nothing about that.
            compose.onNodeWithContentDescription("Edit ${bench.title} Set 3 Weight (kg)").performScrollTo().performTextReplacement("100")
            compose.onNodeWithContentDescription("Edit ${bench.title} Set 3 Reps").performTextReplacement("8")
            compose.waitUntil(5_000) { set("blank").completed }
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithContentDescription("${bench.title} Set 3 completed").performScrollTo().performClick()
            compose.waitUntil(5_000) { !set("blank").completed }
            compose.onNode(hasContentDescription("Options for ${bench.title} Set 3", substring = true)).performScrollTo().performClick()
            compose.onNodeWithText("Remove set").performClick()
            await("Undo")
            compose.waitUntil(5_000) { store.load().pastWorkoutEdit!!.edited.exercises.single().sets.size == 2 }
            compose.onNodeWithText("Undo").performClick()
            compose.waitUntil(5_000) { store.load().pastWorkoutEdit!!.edited.exercises.single().sets.size == 3 }
            compose.onNodeWithContentDescription("Edit ${bench.title} Set 3 Reps").performScrollTo().performTextReplacement("6")
            compose.waitUntil(5_000) { set("blank").reps == 6 }
            assertFalse(set("blank").completed)
        } finally { scenario?.close(); store.save(before) }
    }
}
