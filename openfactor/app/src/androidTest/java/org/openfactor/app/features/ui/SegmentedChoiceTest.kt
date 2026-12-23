package org.openfactor.app

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SegmentedChoiceTest {
    @get:Rule val compose = createComposeRule()

    /** A label over two lines used to push the short ones off the middle, and choosing them made them jump. */
    @Test fun everyLabelStandsInTheMiddleHoweverLongItsNeighbourIs() {
        val names = listOf("Mostly sitting all day long", "Feet", "Heavy work")
        var chosen by mutableStateOf<Int?>(null)
        compose.setContent { OpenFactorTheme { SegmentedChoice(names.indices.map { it to names[it] }, chosen, { chosen = it }, Modifier.width(300.dp)) } }
        fun middles() = names.map { name ->
            val word = compose.onNode(hasText(name) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val slot = compose.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
            assertEquals("$name is in the middle of its place", slot.center.y, word.center.y, 1.5f)
            slot
        }
        val before = middles()
        assertTrue("every place is as tall as the next: $before", before.all { it.height == before[0].height && it.top == before[0].top })
        for (name in names) { compose.onNodeWithText(name).performClick(); assertEquals(before, middles()) }
    }
}
