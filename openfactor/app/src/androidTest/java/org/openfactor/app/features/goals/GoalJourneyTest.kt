package org.openfactor.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A calorie goal from someone's own answers: in the first run, later from Food, and as their weight moves. */
@RunWith(AndroidJUnit4::class)
class GoalJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val today = LocalDate.now()

    private fun exists(matcher: SemanticsMatcher) = runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    private fun await(text: String) = await(hasText(text))
    private fun tap(text: String) {
        val button = (hasText(text) or hasContentDescription(text)) and hasClickAction()
        await(button)
        compose.onAllNodes(button).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun type(label: String, value: String) = compose.onNodeWithContentDescription(label).performTextReplacement(value)
    private fun state(label: String) = compose.onNodeWithContentDescription(label).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun journey(data: AppData, test: (WorkoutStore, ActivityScenario<MainActivity>) -> Unit) {
        val store = WorkoutStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = store.load()
        try {
            store.save(data)
            ActivityScenario.launch(MainActivity::class.java).use { test(store, it) }
        } finally { store.save(before) }
    }
    private fun done(goals: NutritionGoals = NutritionGoals(), weight: Double? = null, stepGoal: Int? = null) = AppData(
        preferences = Preferences(foodTracking = true, stepGoal = stepGoal), onboarding = OnboardingState(completed = true, heightCm = "175", gender = ProfileGender.MAN),
        nutrition = NutritionLog(listOf(FoodEntry("one", today, Meal.LUNCH, FoodServing.quick("Test lunch", Nutrients(listOf(500.0) + List(Nutrient.entries.size - 1) { null })), 1)), goals = goals),
        scaleWeights = listOfNotNull(weight?.let { ScaleWeightRecord(id = "scale", date = today, weightKg = it) }))
    private fun aboutYou() { type("Profile weight", "72"); type("Height, centimetres", "175"); type("Age, years", "31"); tap("Man") }

    @Test fun theFirstRunWorksOutAGoalFromFourAnswers() = journey(AppData(onboarding = OnboardingState(profileDraft = ProfileSetupDraft(step = SetupStep.AIM, trains = false, eats = true)))) { store, activity ->
        await("What’s your goal?")
        assertTrue("nothing to continue with yet", !exists(hasText("Continue")))
        tap("Gain weight"); tap("Lose weight"); tap("Continue")
        await("About you")
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        aboutYou()
        compose.onNodeWithText("Continue").assertIsEnabled()
        // Units change without retyping, there and back.
        tap("Centimetres. Change to feet and inches."); await(hasContentDescription("Height, inches")); tap("Feet and inches. Change to centimetres.")
        activity.recreate()
        await("About you")
        tap("Continue")

        await("Daily steps")
        assertEquals("8,000", state("Daily steps"))
        compose.onNodeWithContentDescription("Daily steps").performTouchInput { down(center); repeat(8) { moveBy(Offset(width / 40f, 0f)) }; up() }
        compose.waitForIdle()
        val steps = store.load().onboarding.profileDraft!!.steps
        assertTrue("$steps", steps in 10_500..12_500 && steps % 500 == 0)
        compose.onNodeWithContentDescription("Daily steps").performSemanticsAction(SemanticsActions.SetProgress) { it(8000f) }
        tap("Continue")

        val edge = "Weight to aim for"
        await(hasContentDescription(edge))
        assertEquals("67 kg", state(edge))
        await(hasContentDescription("1820 kilocalories and 85 grams of protein a day"))
        compose.onNodeWithContentDescription(edge).performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, 5f)) }; up() }
        compose.waitForIdle()
        val pulled = state(edge)!!.substringBefore(' ').toInt()
        assertTrue("down means lighter: $pulled", pulled in 57..66)
        tap("0.25 kg a week")
        await(hasContentDescription("2100 kilocalories and 85 grams of protein a day"))
        tap("How it adds up"); await("Your body at rest"); await("8,000 steps"); await("To lose 0.25 kg a week")
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) { runCatching { store.load().onboarding.profileDraft!!.paceKg == .25 }.getOrDefault(false) }
        compose.runOnIdle { }
        if (exists(hasText("Your body at rest"))) InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        compose.waitUntil(10_000) { !exists(hasText("Your body at rest")) }
        while (!exists(hasText("Log with AI"))) { tap("Continue"); compose.waitForIdle() }
        tap("Not now"); tap("Start logging")
        await(hasTestTag("Food day"))
        store.load().let { data ->
            assertEquals(2100, data.nutrition.goals.kcal)
            assertEquals(85, data.nutrition.goals.protein)
            assertEquals(8000, data.preferences.stepGoal)
            assertEquals(pulled.toDouble(), data.nutrition.goals.plan!!.targetKg!!, .01)
            assertEquals(72.0, data.scaleWeights.single().weightKg, .001)
        }
        await(hasText("left of 2,100", substring = true) or hasContentDescription("0 kilocalories, goal 2100"))
    }

    @Test fun someonesOwnCaloriesReplaceTheWorkedOutOnesAndAPaceBringsThoseBack() = journey(AppData(onboarding = OnboardingState(profileDraft = ProfileSetupDraft(step = SetupStep.PLAN, trains = false, eats = true,
        aim = BodyAim.LOSE, gender = ProfileGender.MAN, weightText = "72", heightText = "175", ageText = "31")))) { store, activity ->
        fun own(kcal: String) { tap("Type your own calories"); await(hasContentDescription("Calories a day, kcal")); type("Calories a day, kcal", kcal) }
        await(hasContentDescription("1820 kilocalories and 85 grams of protein a day"))
        own("900"); await("Choose from 1,200 to 8,000."); compose.onNodeWithText("Use this number").assertIsNotEnabled()
        type("Calories a day, kcal", "1300"); await("Under 1,500, ask a doctor or dietitian first."); compose.onNodeWithText("Use this number").assertIsEnabled()
        type("Calories a day, kcal", "2150"); await("You use about 2,370 a day."); tap("Use this number")
        await(hasContentDescription("2150 kilocalories and 85 grams of protein a day"))
        await(hasText("at 0.2 kg a week.", substring = true))
        activity.recreate()
        await(hasContentDescription("2150 kilocalories and 85 grams of protein a day"))
        tap("How it adds up"); await("To your own number")
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        compose.waitUntil(10_000) { !exists(hasText("To your own number")) }
        tap("0.5 kg a week"); await(hasContentDescription("1820 kilocalories and 85 grams of protein a day"))
        // More than is used while losing was asked for: kept as typed, with no date made up for it.
        own("2600"); tap("Use this number"); await("Your goal"); await("You use about 2,370 a day.")
        own("2601"); tap("Back to 1,820"); await(hasContentDescription("1820 kilocalories and 85 grams of protein a day"))
        own("2150"); tap("Use this number"); await(hasContentDescription("2150 kilocalories and 85 grams of protein a day"))
        while (!exists(hasText("Log with AI"))) { tap("Continue"); compose.waitForIdle() }
        tap("Not now"); await("2,150"); tap("Start logging")
        await(hasTestTag("Food day"))
        store.load().let { assertEquals(NutritionGoals(2150, 85), it.nutrition.goals); assertEquals(8000, it.preferences.stepGoal) }
    }

    @Test fun aGoalIsSetLaterFromFoodAndUndoTakesItBack() = journey(done()) { store, _ ->
        tap("Food"); tap("Set a goal")
        await("What’s your goal?"); tap("Stay as I am"); tap("Continue"); await("About you"); aboutYou(); tap("Continue"); await("Daily steps"); tap("Continue")
        await("Stay at 72 kg"); tap("Set this goal")
        compose.waitUntil(10_000) { store.load().nutrition.goals.kcal == 2370 }
        await(hasContentDescription("500 kilocalories, goal 2370"))
        assertEquals("the lunch is still there", 1, store.load().nutrition.entries.size)
        tap("Undo")
        compose.waitUntil(10_000) { store.load().let { it.nutrition.goals == NutritionGoals() && it.preferences.stepGoal == null } }
    }

    @Test fun someoneUnderEighteenIsNotGivenAGoal() = journey(done()) { store, _ ->
        tap("Food"); tap("Set a goal"); tap("Lose weight"); tap("Continue"); await("About you")
        aboutYou(); type("Age, years", "16")
        await("Calorie goals are for adults, so none will be set.")
        tap("Done")
        await(hasTestTag("Food day"))
        assertNull(store.load().nutrition.goals.kcal)
    }

    @Test fun anAgePutRightTakesTheWorkedOutGoalAwayWithUndo() {
        val goals = NutritionGoals(1820, 85, BodyPlan(BodyAim.LOSE, 72.0, 175.0, today.year - 31, DayKind.SITTING, 8000, 0, 65.0, .5))
        journey(done(goals, 72.0)) { store, _ ->
            tap("Food")
            await(hasContentDescription("500 kilocalories, goal 1820", substring = true))
            compose.onNode(hasContentDescription("500 kilocalories, goal 1820", substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            tap("Change goals"); tap("Work it out for me"); await("What’s your goal?"); tap("Continue"); await("About you")
            type("Age, years", "16")
            await("Calorie goals are for adults, so none will be set.")
            tap("Done")
            compose.waitUntil(10_000) { store.load().nutrition.goals == NutritionGoals() }
            await("Calorie goal removed"); tap("Undo")
            compose.waitUntil(10_000) { store.load().nutrition.goals == goals }
        }
    }

    @Test fun aScreenReaderMovesTheTargetOneKilogramAtATime() = journey(AppData(onboarding = OnboardingState(profileDraft = ProfileSetupDraft(step = SetupStep.PLAN, trains = false, eats = true,
        aim = BodyAim.LOSE, gender = ProfileGender.MAN, weightText = "60", heightText = "175", ageText = "31")))) { _, _ ->
        val edge = "Weight to aim for"
        await(hasContentDescription(edge))
        val range = compose.onNodeWithContentDescription(edge).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals("57 to 59 has one stop between", listOf(57f, 59f, 1f), listOf(range.range.start, range.range.endInclusive, range.steps.toFloat()))
        compose.onNodeWithContentDescription(edge).performSemanticsAction(SemanticsActions.SetProgress) { it(59f) }
        compose.waitForIdle(); assertEquals("59 kg", state(edge))
        compose.onNodeWithContentDescription(edge).performSemanticsAction(SemanticsActions.SetProgress) { it(58f) }
        compose.waitForIdle(); assertEquals("58 kg", state(edge))
        // What Android asks for when it thinks there is nothing between the two ends.
        compose.onNodeWithContentDescription(edge).performSemanticsAction(SemanticsActions.SetProgress) { it(58.1f) }
        compose.waitForIdle(); assertEquals("59 kg", state(edge))
    }

    @Test fun theGoalFollowsAWeightThatHasMovedAndLeavesATypedOneAlone() {
        val plan = BodyPlan(BodyAim.LOSE, 72.0, 175.0, today.year - 31, DayKind.SITTING, 8000, 0, 65.0, .5)
        journey(done(NutritionGoals(1820, 85, plan), 69.5)) { store, _ ->
            tap("Food"); tap("Update goal for 69.5 kg")
            compose.waitUntil(10_000) { store.load().nutrition.goals.kcal.let { it != null && it < 1820 } }
            assertNotNull(store.load().nutrition.goals.plan)
            compose.waitUntil(10_000) { !exists(hasText("Update goal", substring = true)) }
            tap("Undo")
            compose.waitUntil(10_000) { store.load().nutrition.goals.kcal == 1820 }
        }
        journey(done(NutritionGoals(1820, 85), 60.0)) { _, _ ->
            tap("Food"); await(hasTestTag("Food day")); compose.waitForIdle()
            assertTrue(!exists(hasText("Update goal", substring = true)))
        }
    }

    private val plan = BodyPlan(BodyAim.LOSE, 72.0, 175.0, today.year - 31, DayKind.SITTING, 8000, 0, 65.0, .5)
    private fun goals(store: WorkoutStore, goals: NutritionGoals) { compose.waitUntil(10_000) { store.load().nutrition.goals == goals } }
    private fun openGoals() { await("Food goals"); compose.onNodeWithText("Food goals").performScrollTo(); tap("Food goals"); await("Save goals") }
    private fun save() { compose.onNodeWithText("Save goals").performScrollTo(); tap("Save goals"); compose.waitUntil(10_000) { !exists(hasText("Save goals")) } }
    private fun spoken(end: String) = SemanticsMatcher("speaks $end") { node -> node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.endsWith(end) } == true }

    @Test fun eachGoalIsSetChangedAndClearedOnItsOwnInSettings() = journey(done()) { store, activity ->
        tap("Food"); tap("Settings")
        openGoals()
        type("Carbs a day (g)", "0"); compose.onNodeWithText("Save goals").performScrollTo(); tap("Save goals")
        await(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        assertEquals("no goal is not a goal of nothing", NutritionGoals(), store.load().nutrition.goals)
        type("Carbs a day (g)", "220"); save()
        goals(store, NutritionGoals(carbs = 220))
        await("220\u00a0g\u00a0carbs")
        openGoals(); type("Fat a day (g)", "60"); type("Protein a day (g)", "110"); save()
        goals(store, NutritionGoals(protein = 110, carbs = 220, fat = 60))
        openGoals(); type("Carbs a day (g)", ""); save()
        goals(store, NutritionGoals(protein = 110, fat = 60))
        await("Food goals saved"); tap("Undo")
        goals(store, NutritionGoals(protein = 110, carbs = 220, fat = 60))
        activity.recreate()
        await("110\u00a0g\u00a0protein · 220\u00a0g\u00a0carbs · 60\u00a0g\u00a0fat")
        tap("Back")
        // The lunch did not say what is in it, so there is a goal and no made-up progress.
        await(spoken("goal 110")); await(spoken("goal 220")); await(spoken("goal 60"))
        assertTrue(!exists(hasText("Set a goal")))
    }

    @Test fun macrosLeaveAWorkedOutCalorieGoalAlone() = journey(done(NutritionGoals(1820, 85, plan))) { store, _ ->
        tap("Food"); tap("Settings")
        openGoals(); type("Fat a day (g)", "55"); type("Protein a day (g)", "120"); save()
        goals(store, NutritionGoals(1820, 120, plan, fat = 55))
        openGoals(); type("Calories a day (kcal)", "1900"); save()
        goals(store, NutritionGoals(1900, 120, null, fat = 55))
    }
}
