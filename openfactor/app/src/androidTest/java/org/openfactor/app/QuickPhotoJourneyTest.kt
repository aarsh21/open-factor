package org.openfactor.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickPhotoJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun plusPhotosShowsPoseChoicesBeforeLaunchingAnyCamera() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            store.save(AppData(onboarding = OnboardingState(completed = true)))
            activity = ActivityScenario.launch(MainActivity::class.java)
            compose.onNodeWithContentDescription("Quick actions").performClick()
            compose.onNodeWithText("Log photos").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Add Side photo").fetchSemanticsNodes().isNotEmpty() }
            listOf("Front", "Side", "Back").forEach { pose ->
                compose.onNodeWithContentDescription("Add $pose photo").assertIsDisplayed()
                compose.onNodeWithContentDescription("Choose $pose photo").assertIsDisplayed()
            }
            compose.onNode(hasSetTextAction()).assertIsNotFocused()
            assertEquals(Lifecycle.State.RESUMED, activity.state)
            assertTrue(store.load().progressPhotos.isEmpty())
            compose.onNodeWithContentDescription("Close photos").performClick()
            assertTrue(store.load().progressPhotos.isEmpty())
        } finally {
            activity?.close()
            store.save(before)
        }
    }

    @Test fun theDashboardSaysWhenEachPoseWasLastTakenAndOpensThatDay() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = WorkoutStore(context)
        val before = store.load()
        val today = java.time.LocalDate.now()
        fun await(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        try {
            store.save(AppData(onboarding = OnboardingState(completed = true), progressPhotos = listOf(
                ProgressPhotoRecord("back", today, mapOf(PhotoPosition.BACK to "c".repeat(64)), "Back only"),
                ProgressPhotoRecord("now", today, mapOf(PhotoPosition.FRONT to "a".repeat(64)), "After legs"), ProgressPhotoRecord("then", today.minusDays(1), mapOf(PhotoPosition.SIDE to "b".repeat(64))))))
            ActivityScenario.launch(MainActivity::class.java).use {
                await(hasText("Dashboard"))
                compose.onNodeWithText("Dashboard").performClick()
                await(hasScrollToNodeAction())
                compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Take Side photo"))
                compose.onNodeWithContentDescription("Take Side photo").assert(hasStateDescription("Yesterday"))
                compose.onNodeWithContentDescription("Back photo").assert(hasStateDescription("Today")).performSemanticsAction(SemanticsActions.OnClick)
                await(hasContentDescription("View Back photo"))
                compose.onNodeWithText("Back only").assertExists()
                compose.onNodeWithContentDescription("Close photos").performClick()
                await(hasContentDescription("Front photo"))
                compose.onNodeWithContentDescription("Front photo").assert(hasStateDescription("Today")).performSemanticsAction(SemanticsActions.OnClick)
                await(hasContentDescription("View Front photo"))
                compose.onNodeWithText("After legs").assertExists()
                compose.onNodeWithContentDescription("Close photos").performClick()
                await(hasContentDescription("All progress photos"))
                compose.onNodeWithContentDescription("All progress photos").performSemanticsAction(SemanticsActions.OnClick)
                await(hasContentDescription("Edit photos $today"))
            }
        } finally { store.save(before) }
    }
}
