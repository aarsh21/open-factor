package org.openfactor.app

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WorkoutShortcutJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun launch(data: AppData, test: () -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        try {
            store.save(data.copy(onboarding = OnboardingState(completed = true)))
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(15_000) { compose.onAllNodesWithText("Start workout").fetchSemanticsNodes().isNotEmpty() }
                test()
            }
        } finally {
            store.save(before)
        }
    }

    @Test fun expandedTemplateOpensGuideAndBackKeepsExpansion() {
        val catalog = runBlocking { ExerciseLibraryRepository().apply { load(context) }.await().catalog }
        val exercises = catalog.distinctBy { it.title }.take(7)
        val routine = Routine(name = "Upper A", exerciseIds = exercises.map { it.id })
        launch(AppData(routines = listOf(routine))) {
            // The whole row is the disclosure: name and size first, exercises on tap.
            val row = hasText("Upper A") and hasText("7 exercises", substring = true) and hasClickAction()
            fun shown(state: String) = hasStateDescription(state)
            // Bring the following item into view first. Scrolling only to the tapped row
            // can leave it under the floating navigation bar on short screens.
            fun showTemplateEnd() {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("All templates (1)"))
            }
            val last = exercises.last().title
            showTemplateEnd()
            compose.onNodeWithText(last).assertDoesNotExist()
            compose.onNode(row).performScrollTo().assertIsDisplayed().assert(shown("Exercises hidden")).performClick()
            showTemplateEnd()
            compose.onNodeWithText(last).performScrollTo().performClick()
            compose.onNodeWithText("Guide").assertIsSelected()
            compose.onNodeWithText(last).assertIsDisplayed()
            compose.onNodeWithContentDescription("Back").performClick()
            showTemplateEnd()
            compose.onNodeWithText(last).assertExists()
            compose.onNode(row).performScrollTo().assert(shown("Exercises shown")).performClick()
            compose.onNodeWithText(last).assertDoesNotExist()
        }
    }

    @Test fun shortcutColorIsSavedAndRenderedInQuickActions() = launch(AppData()) {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Exercise videos").performScrollTo()
        compose.onNodeWithText("Shortcuts").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Color").performClick()
        compose.onNodeWithText("Log Weight").performClick()
        compose.onNodeWithText("Teal").performScrollTo().performClick()
        assertTealIcon()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithContentDescription("Quick actions").performClick()
        compose.onNodeWithText("Log Weight").assertIsDisplayed()
        // Compose cannot capture a dialog window before API 28. All devices still
        // check the shared icon above and reopen the sheet's editor to verify the selection.
        if (android.os.Build.VERSION.SDK_INT >= 28) assertTealIcon()
        compose.onNodeWithContentDescription("Configure shortcuts").performClick()
        compose.onNodeWithText("Color").performClick()
        compose.onNode(hasText("Log Weight") and hasText("Teal")).assertIsDisplayed()
        assertEquals(ShortcutColor.TEAL, WorkoutStore(context).load().preferences.shortcuts.colors[WorkoutShortcut.WEIGHT])
    }

    /** The sheet's window fades in outside Compose's clock, so wait for the settled colour. */
    private fun assertTealIcon() = compose.waitUntil("the Log Weight icon is teal", 5_000) {
        val pixels = compose.onNodeWithText("Log Weight").captureToImage().toPixelMap()
        val expected = ShortcutColor.TEAL.argb.toInt()
        (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y].toArgb() == expected } }
    }
}
