package org.openfactor.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Food logged under the wrong meal is picked up and put where it belongs. */
@RunWith(AndroidJUnit4::class)
class MoveFoodJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val today = LocalDate.now()
    private fun food(id: String, meal: Meal, at: Long) = FoodEntry(id, today, meal, FoodServing.quick("Test $id", Nutrients(listOf(100.0) + List(Nutrient.entries.size - 1) { null })), at)
    private val row get() = compose.onNodeWithText("Test wrap")
    private fun WorkoutStore.meal(id: String = "wrap") = load().nutrition.entries.single { it.id == id }.meal
    private fun journey(more: List<FoodEntry> = emptyList(), test: (WorkoutStore) -> Unit) {
        val store = WorkoutStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = store.load()
        try {
            store.save(AppData(preferences = Preferences(foodTracking = true), onboarding = OnboardingState(completed = true),
                nutrition = NutritionLog(listOf(food("wrap", Meal.BREAKFAST, 1), food("bowl", Meal.LUNCH, 2)) + more)))
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(20_000) { runCatching { compose.onAllNodes(hasText("Food") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
                compose.onNode(hasText("Food") and hasClickAction()).performClick()
                compose.waitUntil(20_000) { runCatching { compose.onNodeWithTag("Food day").performScrollToNode(hasText("Test bowl")) }.isSuccess }
                test(store)
            }
        } finally { store.save(before) }
    }
    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
    private fun lift() = row.performTouchInput { down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveBy(Offset(0f, 1f)) }

    @Test fun aFoodIsHeldAndDroppedOnAnotherMealAndUndoPutsItBack() = journey { store ->
        val lunch = top("Meal Lunch") + 40f
        val from = row.fetchSemanticsNode().boundsInRoot.center.y
        lift()
        row.performTouchInput { repeat(6) { moveBy(Offset(0f, (lunch - from) / 6)) } }
        assertEquals("nothing happens before it is let go", Meal.BREAKFAST, store.meal())
        row.performTouchInput { up() }
        compose.waitUntil(10_000) { store.meal() == Meal.LUNCH }
        compose.onNodeWithText("Test wrap moved to lunch").assertExists()
        compose.waitForIdle()
        assertTrue("it is drawn under lunch", row.fetchSemanticsNode().boundsInRoot.top > top("Meal Lunch"))
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(10_000) { store.meal() == Meal.BREAKFAST }
    }

    @Test fun scrollingOnLeavesOnlyUndoAndItStillWorks() = journey((3..9).map { food("filler $it", Meal.LUNCH, it.toLong()) }) { store ->
        compose.onNodeWithTag("Food day").performScrollToNode(hasText("Test wrap"))
        val actions = row.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        compose.runOnUiThread { actions.first { it.label == "Move to dinner" }.action() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Test wrap moved to dinner").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Breakfast").performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, -12f)) }; up() }
        compose.mainClock.advanceTimeBy(400)
        assertTrue(compose.onAllNodesWithText("Test wrap moved to dinner").fetchSemanticsNodes().isEmpty())
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(10_000) { store.meal() == Meal.BREAKFAST }
    }

    @Test fun lettingGoWhereItWasChangesNothingAndATapStillOpensIt() = journey { store ->
        lift(); row.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(Meal.BREAKFAST, store.meal())
        assertTrue("holding is not tapping", compose.onAllNodesWithText("Save", substring = true).fetchSemanticsNodes().isEmpty())
        row.performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Save", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun holdingAnythingElseStillScrolls() = journey((3..9).map { food("filler $it", Meal.LUNCH, it.toLong()) }) { store ->
        compose.onNodeWithTag("Food day").performScrollToNode(hasText("Test wrap"))
        val before = row.fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithText("Breakfast").performTouchInput {
            down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(8) { moveBy(Offset(0f, -12f)) }; up()
        }
        compose.waitForIdle()
        val after = runCatching { row.fetchSemanticsNode().boundsInRoot.top }.getOrDefault(-1000f)
        assertTrue("$before to $after", after < before - 20)
        assertEquals(Meal.BREAKFAST, store.meal())
    }

    @Test fun theListComesToMeetAFoodHeldAtItsEnd() = journey((3..9).map { food("filler $it", Meal.LUNCH, it.toLong()) }) { store ->
        compose.onNodeWithTag("Food day").performScrollToNode(hasText("Test wrap"))
        val page = compose.onNodeWithTag("Food day").fetchSemanticsNode().boundsInRoot
        val from = row.fetchSemanticsNode().boundsInRoot.center.y
        lift()
        // The row leaves the screen on the way; the finger is what goes on.
        row.performTouchInput { repeat(8) { moveBy(Offset(0f, (page.bottom - 30f - from) / 8)) } }
        compose.waitUntil(15_000) { runCatching { top("Meal Dinner") < page.bottom - 40f }.getOrDefault(false) }
        compose.onRoot().performTouchInput { up() }
        compose.waitUntil(10_000) { store.meal() == Meal.DINNER }
    }

    @Test fun aScreenReaderMovesItWithAnAction() = journey { store ->
        val actions = row.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Move to lunch", "Move to snacks", "Move to dinner"), actions.map { it.label })
        compose.runOnUiThread { actions.first { it.label == "Move to dinner" }.action() }
        compose.waitUntil(10_000) { store.meal() == Meal.DINNER }
    }
}
