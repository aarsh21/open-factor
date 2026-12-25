package org.openfactor.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What the one message does over time, on a clock the test moves. */
@RunWith(AndroidJUnit4::class)
class UndoSnackbarTest {
    @get:Rule val compose = createComposeRule()
    private val host = SnackbarHostState()
    private var movedOn by mutableStateOf(false)
    private var result: SnackbarResult? = null
    private lateinit var scope: CoroutineScope

    private fun show(message: String, action: String?, stays: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            scope = rememberCoroutineScope()
            Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { MessageHost(host) { movedOn } }
        }
        compose.runOnUiThread {
            scope.launch { result = host.showSnackbar(message, action, stays, if (stays) SnackbarDuration.Indefinite else SnackbarDuration.Long) }
        }
        compose.mainClock.advanceTimeBy(600)
    }
    private fun pass(ms: Long) = compose.mainClock.advanceTimeBy(ms)
    private fun undo() = compose.onNodeWithText("Undo").getUnclippedBoundsInRoot()
    private fun width() = compose.onNodeWithTag("Message").getUnclippedBoundsInRoot().let { it.right - it.left }

    @Test fun itSaysWhatHappenedAndThenOnlyUndoStaysWhereItWas() {
        show("Chai removed", "Undo")
        compose.onNodeWithText("Chai removed").assertIsDisplayed()
        val before = undo()
        val wide = width()
        pass(2_600)
        compose.onNodeWithText("Chai removed").assertDoesNotExist()
        assertEquals("Undo never moves from under a thumb", before, undo())
        assertTrue("${width()} of $wide", width() < wide)
        compose.onNodeWithContentDescription("Undo, Chai removed").performClick()
        pass(500)
        assertEquals(SnackbarResult.ActionPerformed, result)
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test fun movingOnLeavesOnlyUndoAtOnce() {
        show("Chai removed", "Undo")
        compose.runOnUiThread { movedOn = true }
        pass(400)
        compose.onNodeWithText("Chai removed").assertDoesNotExist()
        compose.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test fun aFailedUndoStaysWholeUntilItIsAnswered() {
        val failed = "Chai removed. Undo wasn't saved. Free up storage and retry."
        show(failed, "Retry undo", stays = true)
        compose.runOnUiThread { movedOn = true }
        pass(60_000)
        compose.onNodeWithText(failed).assertIsDisplayed()
        compose.onNodeWithText("Retry undo").assertIsDisplayed()
        compose.onNodeWithContentDescription("Dismiss").performClick()
        pass(500)
        assertEquals(SnackbarResult.Dismissed, result)
    }

    @Test fun plainNewsIsReadInFull() {
        show("Couldn’t open the file picker.", null)
        compose.runOnUiThread { movedOn = true }
        pass(5_000)
        compose.onNodeWithText("Couldn’t open the file picker.").assertIsDisplayed()
    }

    @Test fun pushingItDownSendsItAway() {
        show("Chai removed", "Undo")
        compose.onNodeWithTag("Message").performTouchInput { swipeDown(center.y, center.y + 80.dp.toPx(), 100) }
        pass(500)
        assertEquals(SnackbarResult.Dismissed, result)
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }
}
