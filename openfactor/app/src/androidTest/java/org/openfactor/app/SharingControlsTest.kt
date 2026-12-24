package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The person can always see what is shared, what happened to it, and how to take it back. */
@RunWith(AndroidJUnit4::class)
class SharingControlsTest {
    @get:Rule val compose = createComposeRule()

    private var words by mutableStateOf(FoodWords)
    private var status by mutableStateOf(ShareStatus(ShareLedger()))
    private var earlier by mutableIntStateOf(0)
    private var refused by mutableStateOf(false)
    private var canOpenAccess by mutableStateOf(true)
    private val taps = mutableListOf<String>()

    private fun show() = compose.setContent {
        OpenFactorTheme(AppTheme.LIGHT) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SharingControls(words, status, earlier, refused, { taps += "share $it" }, { taps += "earlier" }, { taps += "remove" }, if (canOpenAccess) ({ taps += "allow" }) else null)
                }
            }
        }
    }

    private fun text(part: String) = compose.onNodeWithText(part, substring = true)
    private fun tap(part: String) = text(part).performScrollTo().performClick()

    @Test fun itIsOffUntilAsked() {
        show()
        compose.onNode(isToggleable()).assertIsOff().performClick()
        text("sharing starts with today’s food").assertExists()
        text("Remove them").assertDoesNotExist()
        assertEquals(listOf("share true"), taps)
    }

    @Test fun earlierFoodIsAnOffer() {
        status = ShareStatus(ShareLedger(enabled = true, since = LocalDate.of(2026, 12, 22), shared = mapOf("a" to "1")))
        earlier = 3
        show()
        compose.onNode(isToggleable()).assertIsOn()
        text("1 food shared, from").assertExists()
        tap("Share 3 earlier foods too")
        assertEquals(listOf("earlier"), taps)
    }

    @Test fun turnedOffStillOffersToTakeItBack() {
        status = ShareStatus(ShareLedger(shared = mapOf("a" to "1", "b" to "2")))
        show()
        text("2 foods shared earlier and still in Health Connect").assertExists()
        tap("Remove them from Health Connect")
        assertEquals(listOf("remove"), taps)
    }

    @Test fun lostAccessPausesAndSaysTheLogIsSafe() {
        status = ShareStatus(ShareLedger(enabled = true, shared = mapOf("a" to "1")), ShareProblem.ACCESS_OFF)
        show()
        text("Your food log here is complete").assertExists()
        tap("Allow again")
        compose.runOnIdle { refused = true }
        tap("Open Health Connect access")
        assertEquals(listOf("allow", "allow"), taps)
    }

    @Test fun anUnavailableSettingsActionIsHiddenUntilTheCheckFinishes() {
        refused = true
        canOpenAccess = false
        show()
        text("Open Health Connect access").assertDoesNotExist()
        compose.runOnIdle { canOpenAccess = true }
        tap("Open Health Connect access")
        assertEquals(listOf("allow"), taps)
    }

    @Test fun workoutsSayTheirOwnWords() {
        words = WorkoutWords
        show()
        compose.onNode(isToggleable()).assertIsOff()
        text("Share workouts").assertExists()
        text("sharing starts with today’s workouts").assertExists()
        compose.runOnIdle { status = ShareStatus(ShareLedger(enabled = true, since = LocalDate.of(2026, 12, 22))); earlier = 1 }
        text("Your next finished workout will be shared").assertExists()
        tap("Share 1 earlier workout too")
        compose.runOnIdle { status = ShareStatus(ShareLedger(enabled = true), ShareProblem.ACCESS_OFF) }
        text("write exercise. Your workouts here are complete").assertExists()
        assertEquals(listOf("earlier"), taps)
    }
}
