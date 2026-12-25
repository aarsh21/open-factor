package org.openfactor.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class OnboardingJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun await(text: String) {
        try {
            compose.waitUntil(15_000) {
                runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
        } catch (failure: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Waiting for $text; saved setup=${WorkoutStore(context).load().onboarding}\n${compose.onRoot().printToString()}", failure)
        }
    }

    private fun journey(data: AppData, test: (WorkoutStore, ActivityScenario<MainActivity>) -> Unit) {
        val store = WorkoutStore(context)
        val before = store.load()
        try {
            store.save(data)
            ActivityScenario.launch(MainActivity::class.java).use { test(store, it) }
        } finally { store.save(before) }
    }
    /** The page only scrolls where it does not fit. */
    private fun SemanticsNodeInteraction.reach() = apply { runCatching { performScrollTo() } }
    private fun next(title: String) { compose.onNodeWithText("Continue").assertIsEnabled().performClick(); await(title) }
    private fun withoutAi() { compose.onNodeWithText("Not now").performClick(); await("You’re set") }
    /** Asked only where the phone can have Health Connect, and never in the way. */
    private fun toWeight(food: Boolean = true) {
        if (healthConnectAvailability(context) != HealthConnectAvailability.UNAVAILABLE) {
            next("Health Connect")
            compose.onNodeWithText("Weight and steps").reach().assertIsDisplayed()
        }
        if (food) { next("What’s your goal?"); compose.onNodeWithText("Not now").performClick(); await("Your weight") } else next("Your weight")
    }
    private fun half(name: String) = compose.onNode(hasText(name) and isToggleable())
    private fun day(name: String) = compose.onNodeWithContentDescription(name)
    private val weight get() = compose.onNodeWithContentDescription("Profile weight")

    @Test fun trainingAndFoodAreSetUpByTouchingThemAndSurviveRecreation() = journey(AppData()) { store, activity ->
        await("Every set. Every roti.")
        compose.onNodeWithText("Get started").performClick()
        await("What will you log?")
        half("Training").assertIsOn()
        // Both halves are offered; either is one touch away from leaving.
        half("Food").assertIsOn().performClick()
        half("Food").assertIsOff().performClick()
        half("Food").assertIsOn()

        next("Pick your days")
        compose.onNodeWithText("3 workouts a week").assertIsDisplayed()
        day("Monday").assertIsOn().assert(hasStateDescription("Full body A"))
        day("Tuesday").assertIsOff().assert(hasStateDescription("Rest")).performClick()
        compose.onNodeWithText("4 workouts a week").assertIsDisplayed()
        day("Monday").assert(hasStateDescription("Upper A"))
        day("Friday").performClick()
        // One stroke across the weekend stands both days up.
        day("Saturday").performTouchInput { down(centerLeft); repeat(8) { moveBy(Offset(width * 1.6f / 8, 0f)) }; up() }
        day("Saturday").assertIsOn()
        day("Sunday").assertIsOn()
        compose.onNodeWithText("5 workouts a week").assertIsDisplayed()
        activity.recreate()
        await("Pick your days")
        day("Friday").assertIsOff()
        day("Sunday").assertIsOn()

        toWeight()
        weight.reach().performTextReplacement("wrong")
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        weight.performTextReplacement("75.5")
        activity.recreate()
        await("Your weight")
        weight.reach().assertTextContains("75.5")
        compose.onNodeWithText("Pounds").reach().performClick()
        weight.assertTextContains("166.449")

        // Food was chosen, so it is offered here. Going on without it is one touch.
        next("Log with AI")
        withoutAi()
        // The last page is made of the answers themselves.
        compose.onNodeWithText("Upper").reach().assertIsDisplayed()
        compose.onNodeWithText("5 workouts a week").assertIsDisplayed()
        compose.onNodeWithText("Start training").performClick()
        await("Start workout")
        store.load().let { data ->
            assertTrue(data.onboarding.completed)
            assertNull(data.onboarding.profileDraft)
            assertTrue(data.preferences.foodTracking)
            assertTrue(data.preferences.pounds)
            assertEquals(5, data.preferences.weeklyWorkoutGoal)
            assertEquals(75.5, data.scaleWeights.single().weightKg, .001)
            assertEquals(LocalDate.now(), data.scaleWeights.single().date)
            val names = data.routines.associate { it.id to it.name }
            assertEquals(listOf("Upper", "Lower", "Push", null, null, "Pull", "Legs"), data.templateSplits.single().days.map { it?.let(names::getValue) })
            assertTrue("nothing was logged for them", data.history.isEmpty() && data.nutrition.entries.isEmpty())
        }
        activity.recreate()
        await("Start workout")
        compose.onNodeWithText("What will you log?").assertDoesNotExist()
        assertEquals(1, store.load().scaleWeights.size)
    }

    @Test fun theLastPageShowsTheGoalAndEitherHalfOpensTheApp() = journey(AppData(onboarding = OnboardingState(profileDraft = ProfileSetupDraft(step = SetupStep.READY, trains = true, eats = true,
        aim = BodyAim.LOSE, gender = ProfileGender.MAN, weightText = "72", heightText = "175", ageText = "31")))) { store, activity ->
        await("You’re set")
        val kcal = store.load().onboarding.profileDraft!!.calorieGoal()!!
        compose.onNodeWithText(kcal.kcal.toDouble().wholeNumber()).reach().assertIsDisplayed()
        compose.onNodeWithText("kcal a day, ${kcal.protein} g protein").assertIsDisplayed()
        compose.onNodeWithText("Full body A").reach().assertIsDisplayed()
        activity.recreate()
        await("You’re set")
        compose.onNodeWithText("kcal a day, ${kcal.protein} g protein").reach().performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("Food day").fetchSemanticsNodes().isNotEmpty() }
        store.load().let { data ->
            assertTrue(data.onboarding.completed && data.history.isEmpty() && data.nutrition.entries.isEmpty())
            assertEquals(kcal.kcal, data.nutrition.goals.kcal)
            assertEquals("Full body A", data.upNext()!!.routine.name)
        }
    }

    @Test fun aSplitIsNotNeededToStartTraining() = journey(AppData()) { store, activity ->
        await("Get started")
        compose.onNodeWithText("Get started").performClick()
        await("What will you log?")
        half("Food").performClick()
        next("Pick your days")
        compose.onNodeWithText("Not now").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Pick your days").fetchSemanticsNodes().isEmpty() }
        // One question back: the days are open again, and Continue waits for one.
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        await("Pick your days")
        day("Monday").assertIsOff()
        compose.onNodeWithText("Continue").assertDoesNotExist()
        compose.onNodeWithText("Not now").performClick()
        if (healthConnectAvailability(context) != HealthConnectAvailability.UNAVAILABLE) { await("Health Connect"); next("Your weight") } else await("Your weight")
        next("You’re set")
        compose.onNodeWithText("workouts a week", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Start training").performClick()
        await("Start workout")
        store.load().let { data ->
            assertTrue(data.onboarding.completed)
            assertNull(data.preferences.weeklyWorkoutGoal)
            assertTrue(data.routines.isEmpty() && data.templateSplits.isEmpty())
        }
    }

    @Test fun someoneWhoOnlyWantsFoodStartsOnFood() = journey(AppData()) { store, _ ->
        await("Get started")
        compose.onNodeWithText("Get started").performClick()
        await("What will you log?")
        half("Food").performClick()
        half("Training").performClick()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        half("Food").performClick()
        toWeight()
        next("Log with AI")
        withoutAi()
        compose.onNodeWithText("workouts a week", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Start logging").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("Food day").fetchSemanticsNodes().isNotEmpty() }
        store.load().let { data ->
            assertTrue(data.preferences.foodTracking)
            assertTrue(data.routines.isEmpty() && data.scaleWeights.isEmpty())
        }
    }

    @Test fun reviewingSetupKeepsWhatSomeoneAlreadyHas() {
        val history = Workout(name = "Keep my training", startedAt = System.currentTimeMillis() - 90_000, finishedAt = System.currentTimeMillis() - 30_000,
            exercises = listOf(SessionExercise(exerciseId = "keep", sets = listOf(LoggedSet(weightKg = 20.0, reps = 8, completed = true)))))
        val mine = Routine(name = "My own day", exerciseIds = emptyList())
        journey(AppData(preferences = Preferences(displayName = "Taylor", foodTracking = true), history = listOf(history), routines = listOf(mine))) { store, _ ->
            await("What will you log?")
            half("Food").assertIsOn()
            next("Pick your days")
            compose.onNodeWithText("Full body").assertDoesNotExist()
            day("Monday").assert(hasStateDescription("Training"))
            toWeight()
            next("Log with AI")
            withoutAi()
            compose.onNodeWithText("Start training").performClick()
            compose.waitUntil(15_000) { store.load().onboarding.completed }
            store.load().let { data ->
                assertEquals("Taylor", data.preferences.displayName)
                assertEquals(listOf(history), data.history)
                assertEquals(listOf(mine), data.routines)
                assertTrue(data.templateSplits.isEmpty())
            }
        }
    }

    @Test fun skipKeepsUnfinishedAnswersAndReviewSetupResumesThem() = journey(AppData()) { store, activity ->
        await("Get started")
        compose.onNodeWithText("Get started").performClick()
        await("What will you log?")
        half("Food").performClick()
        next("Pick your days")
        toWeight(food = false)
        // The phone's own Back is one question back, never the way out.
        if (healthConnectAvailability(context) != HealthConnectAvailability.UNAVAILABLE) {
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("Health Connect")
        }
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        await("Pick your days")
        toWeight(food = false)
        weight.reach().performTextReplacement("80")
        compose.onNodeWithText("Skip").performClick()
        await("Start workout")
        store.load().let { data ->
            assertTrue(data.onboarding.deferred)
            assertFalse(data.onboarding.completed)
            assertEquals("80", data.onboarding.profileDraft!!.weightText)
            assertTrue(data.scaleWeights.isEmpty() && data.routines.isEmpty())
        }
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Profile").performScrollTo().performClick()
        await("Review setup")
        compose.onNodeWithText("Review setup").performScrollTo().performClick()
        await("Your weight")
        weight.reach().assertTextContains("80")
        compose.onNodeWithContentDescription("Back").performClick()
        await(if (healthConnectAvailability(context) != HealthConnectAvailability.UNAVAILABLE) "Health Connect" else "Pick your days")
        assertFalse(store.load().onboarding.deferred)
    }
}
