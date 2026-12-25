package org.openfactor.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A person's own split, from the first tap to deleting it, and the program somebody had before, through the shipped activity. */
@RunWith(AndroidJUnit4::class)
class SplitJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var store: WorkoutStore
    private lateinit var before: AppData
    private var activity: ActivityScenario<MainActivity>? = null
    private val bench = "19f5c6f170d8808bb424e98de4472a7e"
    private val push = Routine(id = "push", name = "Push", exerciseIds = listOf(bench))
    private val pull = Routine(id = "pull", name = "Pull", exerciseIds = listOf(bench))

    @Before fun open() { store = WorkoutStore(InstrumentationRegistry.getInstrumentation().targetContext); before = store.load() }
    @After fun close() { activity?.close(); store.save(before) }

    private fun launch(data: AppData) {
        store.save(data.copy(onboarding = OnboardingState(completed = true)))
        activity = ActivityScenario.launch(MainActivity::class.java)
        await("Start workout")
    }
    private fun await(text: String) = compose.waitUntil(15_000) { runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
    private fun row(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.waitUntil(15_000) {
            runCatching { compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(matcher) }.isSuccess
        }
        return compose.onNode(matcher)
    }
    private fun templates() {
        row(hasText("Browse") or hasText("Browse splits"))
        compose.onRoot().performTouchInput { swipeUp(startY = height * .65f, endY = height * .45f) }
        compose.onNode(hasText("Browse") or hasText("Browse splits")).performClick()
        await("Your templates")
    }
    private fun choose(name: String) = row(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).performClick()
    private fun back() = activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test fun aSplitIsMadeEditedAndDeletedWithUndo() {
        launch(AppData(routines = listOf(push, pull)))
        templates()
        row(hasText("New split")).performClick()
        await("Day 1")
        // An empty week is not a split, so there is nothing to save yet.
        compose.onNodeWithText("Save split").assertDoesNotExist()
        choose("Push"); await("Day 2")
        choose("Rest"); await("Day 3")
        choose("Pull"); await("Day 4")
        activity!!.recreate()
        await("Day 4")
        compose.onNodeWithContentDescription("Day 1, Push").assertExists()
        back()
        await("Discard split changes?")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Save split").performClick()
        compose.waitUntil(5_000) { store.load().templateSplits.isNotEmpty() }
        store.load().templateSplits.single().let {
            assertEquals("Push / Pull", it.name)
            assertEquals(listOf("push", null, "pull", null, null, null, null), it.days)
        }

        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Edit split").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Edit split").performClick()
        await("Save split")
        compose.onNodeWithContentDescription("Day 2, Rest").performClick()
        await("Day 2")
        choose("Pull")
        // Somebody correcting one day stays on it.
        compose.onNodeWithContentDescription("Day 2, Pull").assertIsSelected()
        row(hasSetTextAction()).performTextReplacement("My week")
        compose.onNodeWithText("Save split").performClick()
        compose.waitUntil(5_000) { store.load().templateSplits.single().name == "My week" }
        assertEquals(listOf("push", "pull", "pull"), store.load().templateSplits.single().days.take(3))

        val saved = store.load()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Edit split").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Edit split").performClick()
        await("Save split")
        row(hasText("Delete split")).performClick()
        compose.waitUntil(5_000) { store.load().templateSplits.isEmpty() }
        assertEquals("its workouts stay", listOf(push, pull), store.load().routines)
        await("Undo")
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { store.load() == saved }
        // It is not only back, it can be seen.
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("My week").assertIsDisplayed() }.isSuccess }
    }

    @Test fun deletingATemplateTakesItOffItsDaysAndUndoPutsItBack() {
        val data = AppData(routines = listOf(push, pull), templateSplits = listOf(TemplateSplit("one", "Just push", listOf("push") + List(6) { null })))
        launch(data)
        val saved = store.load()
        templates()
        row(hasContentDescription("Manage Push")).performClick()
        compose.onNodeWithText("Delete template").performClick()
        await("Delete Push?")
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(5_000) { store.load().routines == listOf(pull) && store.load().templateSplits.isEmpty() }
        await("Undo")
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { store.load() == saved }
    }

    @Test fun aProgramFromAnOlderVersionIsASplitTheFirstTimeTheAppOpens() {
        val day = ProgramDay(id = "heavy", name = "Heavy day", exercises = listOf(PlannedExercise(exerciseId = bench,
            cycles = List(2) { CycleTarget(List(3) { SetTarget(repsMin = 5, repsMax = 8) }) })))
        val plan = TrainingProgram(id = "plan", name = "Winter block", days = listOf(day, ProgramDay()), cycleCount = 2)
        launch(AppData(programs = listOf(plan), activeProgramId = plan.id))
        await("Heavy day")
        templates()
        compose.onNodeWithText("Winter block").assertIsDisplayed()
        store.load().let {
            assertEquals("Winter block", it.templateSplits.single().name)
            assertEquals("Heavy day", it.upNext()!!.routine.name)
            assertEquals(3, it.routines.single().prescriptions.single().sets)
            assertEquals("the program itself is kept", listOf(plan.copy(asSplit = true)), it.programs)
        }
    }
}
