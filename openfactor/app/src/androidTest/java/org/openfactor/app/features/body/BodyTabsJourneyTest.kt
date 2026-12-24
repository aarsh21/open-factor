package org.openfactor.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Weight, measurements and photos: a name to tap or a page to swipe, and both always agree. */
@RunWith(AndroidJUnit4::class)
class BodyTabsJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun exists(matcher: SemanticsMatcher) = runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    private fun tab(name: String) = hasText(name) and isSelectable()

    @Test fun chartHelpOnlyOpensWhenAsked() {
        val store = WorkoutStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = store.load()
        try {
            store.save(AppData(scaleWeights = listOf(ScaleWeightRecord(weightKg = 74.0)), onboarding = OnboardingState(completed = true)))
            repeat(2) {
                ActivityScenario.launch(MainActivity::class.java).use {
                    await(hasText("Settings"))
                    compose.onNodeWithText("Settings").performClick()
                    await(hasText("Body data"))
                    compose.onNodeWithText("Body data").performClick()
                    await(hasContentDescription("View charts"))
                    compose.onNodeWithContentDescription("View charts").performClick()
                    await(hasText("Body charts"))
                    compose.onNodeWithText("Got it").assertDoesNotExist()
                    compose.onNodeWithContentDescription("About body charts").performClick()
                    await(hasText("Got it"))
                    compose.onNodeWithText("Got it").performClick()
                    compose.onNodeWithText("Got it").assertDoesNotExist()
                    check("bodyCharts" !in store.load().preferences.dismissedTutorials)
                }
            }
        } finally { store.save(before) }
    }

    @Test fun aTapAndASwipeMoveTheSamePage() {
        val store = WorkoutStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = store.load()
        try {
            store.save(AppData(scaleWeights = listOf(ScaleWeightRecord(weightKg = 74.0)), onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use {
                await(hasText("Settings"))
                compose.onNodeWithText("Settings").performClick()
                await(hasText("Body data"))
                compose.onNodeWithText("Body data").performClick()
                await(tab("Weight") and isSelected())
                compose.onNodeWithContentDescription("View charts").assertExists()
                compose.onNodeWithText("Weigh-ins").performTouchInput { swipeLeft() }
                await(tab("Measurements") and isSelected())
                await(hasText("No measurements yet"))
                compose.onNodeWithContentDescription("View charts").assertDoesNotExist()
                compose.onNode(tab("Photos")).performScrollTo().performClick()
                await(tab("Photos") and isSelected())
                await(hasContentDescription("Add photos from your library"))
                it.recreate()
                await(tab("Photos") and isSelected())
                compose.onNode(tab("Weight")).performScrollTo().performClick()
                await(hasText("Weigh-ins"))
            }
        } finally { store.save(before) }
    }
}
