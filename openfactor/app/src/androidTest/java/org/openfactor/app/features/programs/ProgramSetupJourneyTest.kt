package org.openfactor.app

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgramSetupJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun nameIsTypedOnThePosterAndDaysAreAddedMovedAndSaved() {
        val store = WorkoutStore(ApplicationProvider.getApplicationContext())
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            store.save(AppData(onboarding = OnboardingState(completed = true)))
            activity = ActivityScenario.launch(MainActivity::class.java)
            await("Programs")
            compose.onNodeWithText("Programs").performClick()
            await("Plan your weeks")
            compose.onNodeWithText("Create program").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Program name")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Program name").performTextReplacement("Winter strength")
            // Done on the keyboard gives the page its room back, on every keyboard in its own time.
            compose.onNodeWithContentDescription("Program name").performImeAction()
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNodeWithContentDescription("Green program color").performScrollTo().performClick().assertIsSelected()
                }.isSuccess
            }
            compose.onNodeWithText("Add days").performClick()

            await("Rest day")
            compose.onNodeWithText("Winter strength").assertExists()
            // One day cannot be moved or removed, so there is no menu to say so.
            compose.onNodeWithContentDescription("Change Rest").assertDoesNotExist()
            compose.onNodeWithText("Add day", substring = true).performClick()
            compose.waitUntil(10_000) { store.load().programDraft?.days?.size == 2 }
            val second = store.load().programDraft!!.days[1].id
            compose.onNodeWithContentDescription("Change Rest").performClick()
            compose.onNodeWithText("Move later").assertDoesNotExist()
            compose.onNodeWithText("Move earlier").performClick()
            compose.waitUntil(10_000) { store.load().programDraft?.days?.first()?.id == second }

            compose.onNodeWithText("Save and use").performClick()
            compose.waitUntil(10_000) { store.load().programs.size == 1 }
            val saved = store.load()
            assertEquals("Winter strength", saved.programs.single().name)
            assertEquals(2, saved.programs.single().days.size)
            assertEquals(saved.programs.single().id, saved.activeProgramId)
            assertTrue(saved.programDraft == null)
        } finally {
            activity?.close()
            store.save(before)
        }
    }

    private fun await(text: String) = compose.waitUntil(15_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
}
