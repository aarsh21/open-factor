package org.openfactor.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Template and sharing actions with the bundled sample data, big text, mirrored controls and motion off. */
class SharingLayoutTest {
    @get:Rule val compose = createComposeRule()
    private fun asset(name: String) = InstrumentationRegistry.getInstrumentation().targetContext.assets.open(name)
        .bufferedReader().use { it.readText() }
    private val catalog by lazy { DataCodec.catalog(asset("catalog.json")) }
    private val day = LocalDate.of(2026, 12, 26)
    private val sample by lazy { larpData(day, catalog, FoodCatalog.parse(asset("foods/catalog.tsv")), GymProfile(name = "Gym")) }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            OpenFactorTheme(theme = AppTheme.LIGHT) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                    LocalAppMotionEnabled provides false,
                    content = content,
                )
            }
        }
    }

    @Test fun foodPicturesStayVisibleAboveTheControls() {
        val diary = sample.nutrition.day(day)
        assertNull(sample.nutrition.day(day.plusDays(1)).posted())
        show { ShareFoodPage(diary) {} }
        for (style in FoodStyle.entries) {
            compose.onNodeWithTag("share-styles").performScrollToNode(hasContentDescription(style.label))
            compose.onNodeWithContentDescription(style.label).performClick()
            val picture = compose.onNode(hasTestTag("share-picture") and hasContentDescription("${style.label} picture", substring = true))
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val action = compose.onNodeWithText("Share").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(picture.height > 0 && picture.bottom <= action.top)
        }
    }

    @Test fun historyMenuCanSaveWithLargeTextEvenWhenRepeatIsUnavailable() {
        val workout = sample.history.first()
        var saved: Routine? = null
        show { HistoryScreen(listOf(workout), catalog, {}, {}, onSaveTemplate = { saved = it }) }
        val actions = hasContentDescription("Actions for ${workout.name}")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(actions)
        compose.onNode(actions).performScrollTo().performClick()
        compose.onNodeWithText("Repeat workout").assertDoesNotExist()
        compose.onNodeWithText("Save as workout template").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(workout.asTemplate().prescriptions, saved?.prescriptions) }
    }

    @Test fun aFirstSplitCanStartWithASharedDay() {
        val export = TemplateFile.encode(sample.routines.first(), catalog.associateBy { it.id })
        val file = TemplateFile.read(export.inputStream(), catalog, emptyList())
        var picked: TemplatePlacement? = null
        show { ReceiveTemplate(file, AppData(), catalog, {}) { picked = it; null } }
        compose.onNodeWithText("Add to split").assertIsDisplayed().performClick()
        compose.onNodeWithText("Add to day 1").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(TemplatePlacement(null, 0), picked) }
    }
}
