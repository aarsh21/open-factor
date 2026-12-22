package org.openfactor.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The Health Connect question in every state a phone can bring it to, without needing that phone. */
class HealthStepJourneyTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val touched = mutableListOf<String>()
    private lateinit var commands: WorkoutCommands
    private var health by mutableStateOf(waiting())

    @After fun closeScope() { scope.cancel() }

    private fun half(name: String, on: Boolean, detail: String, touch: Boolean = true) = HealthHalf(on, detail, if (touch) { { touched += name } } else null)
    private fun waiting(detail: String = "Connect your other health apps", busy: Boolean = false, workouts: HealthHalf? = half("workouts", false, "Share each one"),
        food: HealthHalf? = half("food", false, "Share each entry")) =
        SetupHealth(true, busy, half("reading", false, detail), null, emptyList(), workouts, food)
    private fun connected(number: String, unit: String, detail: String, week: List<Float?> = listOf(.5f, .8f, .3f, 1f, null, .6f, .4f), partial: Boolean = false) =
        SetupHealth(true, false, half("reading", true, detail, partial), HealthHeadline(number, unit), week,
            half("workouts", false, "Share each one"), half("food", false, "Share each entry"))

    private fun show(draft: ProfileSetupDraft = ProfileSetupDraft(step = SetupStep.HEALTH, eats = true)) {
        val initial = AppData(onboarding = OnboardingState(profileDraft = draft))
        commands = WorkoutCommands(initial, scope, write = {})
        compose.setContent {
            OpenFactorTheme {
                val data by commands.data.collectAsState()
                QuickStartScreen(data, commands, health = health, onReady = {})
            }
        }
    }
    private val step get() = commands.data.value.onboarding.profileDraft!!.step
    private fun SemanticsNodeInteraction.reach() = apply { runCatching { performScrollTo() } }
    private fun saying(text: String) = compose.onNode(hasText(text)).reach().assertIsDisplayed()

    @Test fun eachChoiceIsItsOwnTouchAndNoneTurnsOnAnother() {
        show()
        saying("Weight and steps").assert(hasStateDescription("Not connected")).performClick()
        assertEquals(listOf("reading"), touched)
        compose.onNodeWithText("Workouts").reach().assertIsOff().performClick()
        compose.onNodeWithText("Food").reach().assertIsOff().performClick()
        assertEquals(listOf("reading", "workouts", "food"), touched)
        compose.onNodeWithText("Continue").assertIsEnabled()
    }

    @Test fun whatWasReadStandsInPlaceOfTheOfferAndSharingStaysOff() {
        show()
        compose.runOnIdle { health = waiting("Reading", busy = true) }
        saying("Reading")
        compose.onNodeWithText("Continue").assertIsEnabled()
        compose.runOnIdle { health = connected("72.6", "kg", "4,321 steps today") }
        saying("72.6").assert(hasStateDescription("Connected")).assertHasNoClickAction()
        saying("4,321 steps today")
        compose.onNodeWithText("Weight and steps").assertDoesNotExist()
        compose.onNodeWithText("Workouts").reach().assertIsOff()
        compose.onNodeWithText("Food").reach().assertIsOff()
    }

    @Test fun everyWayItCanGoWrongLeavesContinueAndASecondTouch() {
        show()
        for (said in listOf("Not allowed. Try again.", "Access changed. Allow it again.", "Couldn’t read it. Try again.", "Couldn’t save it. Free up storage and try again.")) {
            compose.runOnIdle { touched.clear(); health = waiting(said) }
            saying(said).assert(hasStateDescription("Not connected")).performClick()
            assertEquals(listOf("reading"), touched)
            compose.onNodeWithText("Continue").assertIsEnabled()
        }
        compose.onNodeWithText("Continue").performClick()
        compose.runOnIdle { assertEquals(SetupStep.WEIGHT, step) }
    }

    @Test fun aPartOfTheAccessCanBeFollowedByTheRestAndNothingFoundSaysSo() {
        show()
        compose.runOnIdle { health = connected("4,321", "steps", "Today. Weight is off.", partial = true) }
        saying("Today. Weight is off.").performClick()
        assertEquals(listOf("reading"), touched)
        compose.runOnIdle { health = connected("Connected", "", "Nothing from the last 30 days", emptyList()) }
        saying("Nothing from the last 30 days")
    }

    @Test fun onlyWhatSomeoneLogsIsOfferedForSharing() {
        show(ProfileSetupDraft(step = SetupStep.HEALTH, trains = false, eats = true))
        compose.onNodeWithText("Workouts").assertDoesNotExist()
        compose.onNodeWithText("Food").reach().assertIsDisplayed()
    }

    @Test fun sharingWaitsUntilHealthConnectIsInstalled() {
        health = waiting("Get Health Connect from Google Play first", workouts = null, food = null)
        show()
        saying("Get Health Connect from Google Play first").performClick()
        assertEquals(listOf("reading"), touched)
        compose.onNodeWithText("Workouts").assertDoesNotExist()
        compose.onNodeWithText("Food").assertDoesNotExist()
    }

    @Test fun aPhoneWithoutHealthConnectGoesStraightToTheWeight() {
        health = SetupHealth(false, false, half("reading", false, ""), null, emptyList(), null, null)
        show()
        compose.onNodeWithText("Your weight").assertIsDisplayed()
        compose.onNodeWithContentDescription("Step 3 of 5").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Pick your days").assertIsDisplayed()
        compose.onNodeWithText("Continue").performClick()
        compose.runOnIdle { assertTrue(step == SetupStep.WEIGHT && touched.isEmpty()) }
    }
}
