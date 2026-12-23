package org.openfactor.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The one question about AI in the first run: easy to pass, and one page to answer. */
class AssistStepJourneyTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val fake = FakeProvider()
    private lateinit var commands: WorkoutCommands
    private val step get() = commands.data.value.onboarding.profileDraft!!.step

    @Before fun empty() { AiVault(context).clear() }
    @After fun close() { scope.cancel(); fake.close(); empty() }

    private fun show(draft: ProfileSetupDraft) {
        commands = WorkoutCommands(AppData(onboarding = OnboardingState(profileDraft = draft)), scope, write = {})
        val assistant = MealAssistant(context, scope, AiClient(fake::route)) { error("no meal is read here") }
        compose.setContent {
            OpenFactorTheme {
                val data by commands.data.collectAsState()
                QuickStartScreen(data, commands, health = SetupHealth(false, false, HealthHalf(false, "", null), null, emptyList(), null, null), assistant = assistant, onReady = {})
            }
        }
    }
    /** The page that asks for the key lies over the step and has the same word on its button. */
    private fun connect() = compose.onNode(hasText("Connect") and hasAnyAncestor(isDialog()))
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    @Test fun itIsPassedWithOneTouchAndNothingIsSent() {
        show(ProfileSetupDraft(step = SetupStep.WEIGHT, eats = true))
        compose.onNodeWithText("Continue").performClick()
        await(hasText("Log with AI"))
        compose.onNode(hasContentDescription("458 kcal", substring = true)).assert(hasStateDescription("Not connected"))
        compose.onNodeWithText("Not now").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(SetupStep.PRACTICE, step); assertTrue(fake.asked.isEmpty()) }
    }

    @Test fun someoneWhoOnlyTrainsIsNotAsked() {
        show(ProfileSetupDraft(step = SetupStep.WEIGHT, trains = true, eats = false))
        compose.onNodeWithText("Continue").performClick()
        compose.runOnIdle { assertEquals(SetupStep.PRACTICE, step) }
    }

    @Test fun aRefusedKeyIsExplainedAndAGoodOneFillsThePlane() {
        show(ProfileSetupDraft(step = SetupStep.ASSIST, eats = true))
        compose.onNodeWithText("Connect").performClick()
        await(hasText("OpenAI"))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Mistral"))
        compose.onNodeWithText("Mistral").performClick()
        await(hasSetTextAction() and hasText("API key"))
        val key = compose.onNode(hasSetTextAction() and hasText("API key"))
        key.performTextReplacement("sk-wrong-0123456789")
        fake.models = { FakeProvider.Reply(401) }
        connect().performClick()
        await(hasText("key", substring = true, ignoreCase = true) and hasText("Mistral", substring = true) and !hasClickAction())
        connect().assertIsEnabled()
        fake.models = { FakeProvider.Reply(body = """{"data":[{"id":"mistral-large-latest","capabilities":{"vision":true,"completion_chat":true}}]}""") }
        connect().performClick()
        await(hasText("Done"))
        compose.onNodeWithText("Done").performClick()
        await(hasContentDescription("Mistral") and hasStateDescription("Connected"))
        compose.onNodeWithText("Continue").assertIsEnabled()
        compose.runOnIdle { assertEquals(SetupStep.ASSIST, step) }
    }
}
