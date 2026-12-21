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
class SettingsSubtitleJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun await(text: String) = compose.waitUntil(15_000) {
        runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }
    /** The subtitle's own text node, not just the merged row, must be laid out on screen. */
    private fun assertSubtitleShown(text: String) {
        compose.onNodeWithText(text).performScrollTo()
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun settingsRowsAndSwitchesShowTheirExplanations() {
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            store.save(AppData(onboarding = OnboardingState(completed = true)))
            activity = ActivityScenario.launch(MainActivity::class.java)
            await("Start workout")
            compose.onNodeWithText("Settings").performClick()
            await("Profile")
            assertSubtitleShown("Includes original photos; keep the file private")
            assertSubtitleShown("Import an Open Factor JSON backup")
            assertSubtitleShown("Version ${BuildConfig.VERSION_NAME}")
            compose.onNodeWithText("Workout logging").performScrollTo().performClick()
            compose.onNodeWithText("Keep the screen on while the workout logger is visible", useUnmergedTree = true)
                .performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Done").performClick()
        } finally { activity?.close(); store.save(before) }
    }

    @Test fun exerciseVideoStreamingChoicePersistsAndDefaultsToUnmetered() {
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            // A stored profile from before the setting existed gets the conservative default.
            store.save(AppData(onboarding = OnboardingState(completed = true)))
            activity = ActivityScenario.launch(MainActivity::class.java)
            await("Start workout")
            compose.onNodeWithText("Settings").performClick()
            await("Profile")
            assertSubtitleShown(VideoStreaming.UNMETERED_ONLY.label)
            compose.onRoot().performTouchInput { swipeUp(startY = height * .65f, endY = height * .4f) }
            compose.onNodeWithText(VideoStreaming.UNMETERED_ONLY.label).performClick()
            await(VideoStreaming.TAP_TO_PLAY.description)
            // The row behind the dialog repeats the current choice; address the dialog's radio options.
            fun option(choice: VideoStreaming) = compose.onNode(hasText(choice.label) and isSelectable())
            option(VideoStreaming.UNMETERED_ONLY).assertIsSelected()
            option(VideoStreaming.FAST_UNMETERED).performScrollTo().assertIsNotSelected().performClick()
            option(VideoStreaming.FAST_UNMETERED).assertIsSelected()
            compose.runOnIdle { assertEquals(VideoStreaming.FAST_UNMETERED, store.load().preferences.videoStreaming) }
            option(VideoStreaming.TAP_TO_PLAY).performScrollTo().assertIsNotSelected().performClick()
            option(VideoStreaming.TAP_TO_PLAY).assertIsSelected()
            option(VideoStreaming.UNMETERED_ONLY).assertIsNotSelected()
            compose.runOnIdle { assertEquals(VideoStreaming.TAP_TO_PLAY, store.load().preferences.videoStreaming) }
            compose.onNodeWithText("Done").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(VideoStreaming.TAP_TO_PLAY.description).fetchSemanticsNodes().isEmpty()
            }
            activity.close()
            activity = ActivityScenario.launch(MainActivity::class.java)
            await("Start workout")
            compose.onNodeWithText("Settings").performClick()
            await("Profile")
            assertSubtitleShown(VideoStreaming.TAP_TO_PLAY.label)
            assertEquals(VideoStreaming.TAP_TO_PLAY, store.load().preferences.videoStreaming)
            // Backups carry the choice.
            assertEquals(VideoStreaming.TAP_TO_PLAY, DataCodec.decode(DataCodec.encode(store.load())).preferences.videoStreaming)
        } finally { activity?.close(); store.save(before) }
    }
}
