package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Someone's first set has no numbers from last time, so the cells themselves must show where to type. */
@RunWith(AndroidJUnit4::class)
class EmptySetCellTest {
    @get:Rule val compose = createComposeRule()

    private var look by mutableStateOf(AppPalette.CHARCOAL to true)
    private var sets by mutableStateOf(listOf(LoggedSet(id = "empty"), LoggedSet(id = "typed", weightKg = 60.0, reps = 8)))
    private val keypad = WorkoutKeypad()

    private fun show() = compose.setContent {
        val (palette, dark) = look
        key(look) {
            OpenFactorTheme(if (dark) AppTheme.DARK else AppTheme.LIGHT, palette) {
                val metrics = remember { listOf(SetMetric.WEIGHT, SetMetric.REPS) }
                Surface(Modifier.fillMaxSize(), color = OF.background) {
                    Column {
                        sets.forEachIndexed { index, set ->
                            SetRow(index, set, Preferences(pounds = false), metrics, "Bench", { changed -> sets = sets.map { if (it.id == changed.id) changed else it } },
                                { true }, { true }, onKind = { _, _ -> true }, hasExtras = false, showTargets = false, displayNumber = index + 1, keypad = keypad)
                        }
                    }
                }
            }
        }
    }

    private fun cell(set: Int, metric: String) = compose.onNodeWithContentDescription("Bench set $set $metric")

    /** Beside the number and inside the rounded corner. */
    private fun fill(set: Int, metric: String): Color = cell(set, metric).captureToImage().toPixelMap().let { it[it.width / 8, it.height / 2] }

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + .05f) / (dark + .05f)
    }

    @Test fun anEmptyCellShowsWhereToTypeInEveryPaletteAndAFilledOneIsPlain() {
        show()
        for (palette in AppPalette.entries) for (dark in listOf(true, false)) {
            compose.runOnIdle { look = palette to dark }
            compose.waitForIdle()
            val page = palette.colors(dark).background
            for (metric in listOf("weight (kg)", "reps (Reps)")) {
                val shown = contrast(fill(1, metric), page)
                assertTrue("$palette ${if (dark) "dark" else "light"} $metric is $shown to 1 against the page", shown >= 1.13f)
                assertEquals("$palette a number needs no box", page, fill(2, metric))
            }
        }
    }

    @Test fun aTapAnywhereInAnEmptyCellOpensTheKeypadAndANumberClearsTheFill() {
        show()
        cell(1, "weight (kg)").performTouchInput { click(Offset(3f, height - 3f)) }
        cell(1, "weight (kg)").assertIsFocused()
        compose.runOnIdle { assertTrue(keypad.open); keypad.press(KeypadKey.Digit(5)) }
        cell(1, "reps (Reps)").performTouchInput { click(Offset(width - 3f, 3f)) }
        cell(1, "reps (Reps)").assertIsFocused()
        cell(1, "weight (kg)").assertTextEquals("5")
        assertEquals(look.first.colors(look.second).background, fill(1, "weight (kg)"))
    }
}
