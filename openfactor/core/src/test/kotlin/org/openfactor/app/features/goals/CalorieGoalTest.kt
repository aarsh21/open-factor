package org.openfactor.app

import java.time.LocalDate
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalorieGoalTest {
    private val today = LocalDate.of(2026, 12, 23)
    private fun man(kg: Double = 72.0, steps: Int = 8000, workouts: Int = 0, day: DayKind = DayKind.SITTING) = GoalPlanner(kg, 175.0, 31, ProfileGender.MAN, day, steps, workouts)
    private fun woman(kg: Double = 55.0, cm: Double = 160.0) = GoalPlanner(kg, cm, 30, ProfileGender.WOMAN, DayKind.SITTING, 8000, 0)
    private val draft = ProfileSetupDraft(eats = true, trains = false, gender = ProfileGender.MAN, weightText = "72", heightText = "175", ageText = "31", aim = BodyAim.LOSE)

    @Test fun aDayIsRestPlusWorkPlusWalkingPlusTraining() {
        // 10 × 72 + 6.25 × 175 − 5 × 31 + 5
        assertEquals(EnergyNeed(1660, 500, 210, 0), man().need)
        assertEquals(2370, man().need.total)
        assertEquals("four workouts a week", 100, man(workouts = 4).need.training)
        assertEquals("no steps, no walking", 0, man(steps = 0).need.walking)
        assertTrue(man(day = DayKind.STANDING).need.day in man().need.day + 1 until man(day = DayKind.LABOUR).need.day)
        val unsaid = man().copy(gender = ProfileGender.UNSPECIFIED).need.rest
        assertTrue("in between when nobody said", unsaid in man().copy(gender = ProfileGender.WOMAN).need.rest..man().need.rest)
    }

    @Test fun sittingAndWalkingStaysWithinWhatSedentaryPeopleUse() {
        // FAO/WHO/UNU: a light day is 1.40 to 1.69 times resting energy.
        for (kg in listOf(50.0, 72.0, 100.0)) for (steps in listOf(6000, 8000, 12_000)) man(kg, steps).need.let { assertTrue("$kg $steps", it.total.toDouble() / it.rest in 1.36..1.69) }
        // The heaviest combination still stays under what can be kept up for long.
        man(steps = 20_000, workouts = 7, day = DayKind.LABOUR).need.let { assertTrue(it.total.toDouble() / it.rest <= 2.4) }
    }

    @Test fun aPaceIsTakenOffEveryDay() {
        val goal = man().goal(BodyAim.LOSE, .5)
        assertEquals(-550, goal.change)
        assertEquals(1820, goal.kcal)
        assertEquals("the parts add up to what is shown", goal.kcal, goal.need.run { rest + day + walking + training } + goal.change)
        assertEquals(2370, man().goal(BodyAim.HOLD, null).kcal)
        assertEquals(2650, man().goal(BodyAim.GAIN, .25).kcal)
    }

    @Test fun onlySafePacesAreOffered() {
        assertEquals(listOf(.25, .5), man().paces(BodyAim.LOSE, false))
        assertEquals(listOf(.25, .5, .75, 1.0), man(120.0).paces(BodyAim.LOSE, false))
        assertEquals("a small body has less to take from", listOf(.25), woman(50.0).paces(BodyAim.LOSE, false))
        assertEquals("already at the least for this height", emptyList<Double>(), woman(47.0).paces(BodyAim.LOSE, false))
        for (kg in 40..200) for (cm in listOf(145.0, 160.0, 185.0)) for (gender in ProfileGender.entries) for (pounds in listOf(true, false)) for (age in listOf(18, 45, 85)) {
            val planner = GoalPlanner(kg.toDouble(), cm, age, gender, DayKind.SITTING, 2000, 0)
            for (aim in BodyAim.entries) for (pace in planner.paces(aim, pounds)) {
                val goal = planner.goal(aim, pace)
                assertTrue("the pace is the pace: $planner", abs(abs(goal.change) - pace * 1100) <= 5.001)
                if (aim == BodyAim.LOSE) assertTrue("$planner $pace", goal.kcal >= planner.least && pace <= kg * .0101)
                assertTrue("$planner", planner.targets(aim, pounds)?.let { it.start * 10_000 / cm / cm >= 18.499 } != false)
            }
            assertTrue(planner.goal(BodyAim.HOLD, null).kcal in NutritionGoals.MIN_GOAL_KCAL..8000)
        }
    }

    @Test fun whatALimitWouldTurnIntoSomethingElseIsNotOffered() {
        val small = GoalPlanner(30.0, 120.0, 80, ProfileGender.WOMAN, DayKind.SITTING, 2000, 0)
        assertEquals("the lowest goal is twice this pace for her", emptyList<Double>(), small.paces(BodyAim.GAIN, false))
        assertEquals("she is offered no date", null, draft.copy(aim = BodyAim.GAIN, gender = ProfileGender.WOMAN, weightText = "30", heightText = "120", ageText = "80", steps = 2000).let { it.plannedPace(it.planner()!!) })
        val large = GoalPlanner(290.0, 200.0, 30, ProfileGender.MAN, DayKind.SITTING, 2000, 0)
        assertEquals("no target the next weigh-in could not be planned from", 300.0, large.targets(BodyAim.GAIN, false)!!.endInclusive, 0.0)
        assertNull(large.copy(weightKg = 300.0).targets(BodyAim.GAIN, false))
    }

    @Test fun aScreenReaderAlwaysMovesTheTarget() {
        // 57 or 58 kg, and nothing between: Android then asks for a twentieth of the way.
        val near = draft.copy(weightText = "59", targetKg = 57.0)
        val planner = near.planner()!!
        assertEquals(57.0..58.0, planner.targets(BodyAim.LOSE, false))
        assertEquals(58.0, near.movedTarget(planner, 57.05)!!, 0.0)
        assertEquals(57.0, near.copy(targetKg = 58.0).movedTarget(planner, 57.95)!!, 0.0)
        assertEquals("not past the end", 57.0, near.movedTarget(planner, 56.9)!!, 0.0)
        assertEquals("nor when nothing was asked", 57.0, near.movedTarget(planner, 57.0)!!, 0.0)
        val pounds = near.copy(pounds = true, weightText = "150", targetKg = 130 * GoalPlanner.KG_PER_LB)
        assertEquals(131.0, pounds.movedTarget(pounds.planner()!!, 131 * GoalPlanner.KG_PER_LB)!! / GoalPlanner.KG_PER_LB, 1e-6)
    }

    @Test fun aSetupLeftHalfWayTakesOverTheBodyAGoalWasSetFrom() {
        val commands = FoodTestData.commands()
        commands.editProfileSetup { draft.copy(step = SetupStep.READY, weightText = "80", weightEdited = true, heightText = "170") }
        commands.skipProfileSetup()
        assertNotNull(commands.saveGoalPlan(draft.copy(weightEdited = true).withPounds(true).copy(weightText = "165.3", heightText = "176", gender = ProfileGender.WOMAN)))
        val goals = commands.data.value.nutrition.goals
        assertNull(commands.completeProfileSetup())
        val after = commands.data.value
        assertEquals("the newer weigh-in stays", 165.3, after.scaleWeights.single().weightKg / GoalPlanner.KG_PER_LB, .001)
        assertEquals(listOf("176", "true", "WOMAN"), listOf(after.onboarding.heightCm, "${after.preferences.pounds}", after.onboarding.gender.name))
        assertEquals(goals, after.nutrition.goals)
    }

    @Test fun aWishIsKeptAsNearAsItCanBe() {
        assertEquals(.5, man().pace(BodyAim.LOSE, false, null)!!, 0.0)
        assertEquals("the nearest pace on offer", .5, man().pace(BodyAim.LOSE, false, 1.0)!!, 0.0)
        assertEquals(.25, man().pace(BodyAim.GAIN, false, null)!!, 0.0)
        assertEquals("never under a healthy weight, as it is shown", 57.0, man().target(BodyAim.LOSE, false, 40.0)!!, .001)
        assertEquals("125 lb is just over it", 125.0, man().target(BodyAim.LOSE, true, 40.0)!! * 2.2046226218, .001)
        assertEquals("gaining is towards a healthy weight too", 57.0, man(45.0).target(BodyAim.GAIN, false, null)!!, .001)
        assertNull(man().target(BodyAim.HOLD, false, 60.0))
        assertEquals("one pound a week", .4536, man().pace(BodyAim.LOSE, true, null)!!, .001)
    }

    @Test fun proteinFollowsTrainingAndNotEveryKilo() {
        assertEquals(115, man(workouts = 3).goal(BodyAim.LOSE, .5).protein)
        assertEquals(85, man().goal(BodyAim.LOSE, .5).protein)
        assertEquals(70, man().goal(BodyAim.HOLD, null).protein)
        assertEquals(man(100.0, workouts = 3).goal(BodyAim.HOLD, null).protein, man(150.0, workouts = 3).goal(BodyAim.HOLD, null).protein)
    }

    @Test fun anythingSomeoneCanTypeGivesAGoalThatCanBeSavedOrNone() {
        for (kg in listOf("1", "5", "29", "30", "47", "72", "260", "300", "301", "1000")) for (cm in listOf("30", "119", "120", "175", "230", "300")) for (age in listOf("13", "18", "110"))
            for (gender in listOf(ProfileGender.MAN, ProfileGender.WOMAN)) for (day in DayKind.entries) for (steps in listOf(2000, 20_000)) for (aim in BodyAim.entries) for (goalDays in listOf(1, 7)) {
                val typed = ProfileSetupDraft(eats = true, trains = true, weeklyGoal = goalDays, gender = gender, weightText = kg, heightText = cm, ageText = age, aim = aim, day = day, steps = steps)
                val goal = typed.calorieGoal()
                val saved = AppData().withGoalPlan(typed, today).nutrition.goals
                assertEquals(goal?.kcal, saved.kcal)
                if (goal != null) when (saved.plan!!.aim) {
                    BodyAim.LOSE -> assertTrue("$typed", goal.change < 0)
                    BodyAim.GAIN -> assertTrue("$typed", goal.change > 0)
                    // A very small body may use less than the lowest goal there is.
                    BodyAim.HOLD -> assertTrue("$typed", goal.change == 0 || goal.kcal == NutritionGoals.MIN_GOAL_KCAL)
                }
            }
        val big = draft.copy(aim = BodyAim.GAIN, weightText = "260", heightText = "190", day = DayKind.LABOUR, steps = 20_000, trains = true, weeklyGoal = 7)
        assertTrue(big.tooMuch)
        assertFalse("there is no plan to show", SetupStep.PLAN in big.steps(true))
        assertNotNull(draft.copy(step = SetupStep.WEIGHT, heightText = "30").goalError())
        assertFalse(draft.copy(step = SetupStep.WEIGHT, heightText = "30").canContinue())
    }

    @Test fun aSlipOnTheScaleIsNotPlannedFrom() {
        val set = AppData().withProfileSetup(draft, today).withGoalPlan(draft, today)
        for (kg in listOf(1.0, 5.0, 720.0)) assertNull(set.copy(scaleWeights = listOf(ScaleWeightRecord(id = "w", date = today, weightKg = kg))).goalForNow(today))
    }

    @Test fun aTypedNumberIsTheirsAndTheRestFollowsFromIt() {
        val worked = draft.calorieGoal()!!
        val used = worked.need.total
        val own = draft.copy(ownKcal = used - 330)
        assertEquals(used - 330, own.calorieGoal()!!.kcal)
        assertEquals("protein does not hang on calories", worked.protein, own.calorieGoal()!!.protein)
        assertEquals("330 a day is .3 kg a week", .3, own.plannedPace(own.planner()!!)!!, .001)
        assertNotNull(own.plannedTarget(own.planner()!!))
        for (kcal in listOf(used, used + 200, NutritionGoals.MIN_GOAL_KCAL.coerceAtMost(used - 1500)))
            draft.copy(ownKcal = kcal).let { assertNull("$kcal leads nowhere the app would name", it.plannedPace(it.planner()!!)); assertNull(it.plannedTarget(it.planner()!!)) }
        val saved = AppData().withGoalPlan(own, today)
        assertEquals("it does not follow their weight", NutritionGoals(used - 330, worked.protein), saved.nutrition.goals)
        assertEquals(draft.steps, saved.preferences.stepGoal)
        assertNull(own.withoutGoal().ownKcal)
        assertEquals(own, ProfileSetupDraft.fromJson(org.json.JSONObject(own.json().toString())))
        assertNull("a number no goal can be is not one", ProfileSetupDraft.fromJson(own.json().put("ownKcal", 400)).ownKcal)
    }

    @Test fun whoSomeoneIsHasToBeSaidEvenIfItIsOther() {
        val asked = draft.copy(step = SetupStep.WEIGHT, gender = ProfileGender.UNSPECIFIED)
        assertFalse(asked.canContinue())
        assertNull(asked.calorieGoal())
        assertTrue(asked.copy(genderSaid = true).canContinue())
        assertNotNull(asked.copy(genderSaid = true).calorieGoal())
        assertTrue("nobody under 18 needs to say", asked.copy(ageText = "16").canContinue())
    }

    @Test fun aGoalThatWasGivenUpLeavesNothingBehindThatHoldsAnybodyUp() {
        val slip = draft.copy(step = SetupStep.WEIGHT, heightText = "17")
        assertFalse(slip.canContinue())
        val without = slip.withoutGoal()
        assertTrue(without.canContinue())
        assertTrue(without.copy(step = SetupStep.READY).canContinue())
    }

    @Test fun puttingAnAgeRightTakesAWorkedOutGoalAwayButNotATypedOne() {
        val set = AppData().withProfileSetup(draft, today).withGoalPlan(draft, today)
        val young = draft.copy(ageText = "16")
        assertEquals(NutritionGoals(), set.withGoalPlan(young, today).nutrition.goals)
        assertEquals(NutritionGoals(), set.withGoalPlan(young.withoutGoal(), today).nutrition.goals)
        val typed = NutritionGoals(2000, 90)
        assertEquals(typed, AppData(nutrition = NutritionLog(goals = typed)).withGoalPlan(young, today).nutrition.goals)
        val grown = set.nutrition.goals.let { it.copy(plan = it.plan!!.copy(bornIn = today.year - 16)) }
        assertNull(set.copy(nutrition = NutritionLog(goals = grown), scaleWeights = listOf(ScaleWeightRecord(id = "w", date = today, weightKg = 69.0))).goalForNow(today))
    }

    @Test fun carbsAndFatStayWhateverHappensToTheCalories() {
        val typed = AppData(nutrition = NutritionLog(goals = NutritionGoals(carbs = 210, fat = 55)))
        val set = typed.withProfileSetup(draft, today).withGoalPlan(draft, today)
        assertEquals(210 to 55, set.nutrition.goals.let { it.carbs to it.fat })
        assertNotNull(set.nutrition.goals.plan)
        assertEquals("only what was worked out goes", typed.nutrition.goals, set.withGoalPlan(draft.copy(ageText = "16"), today).nutrition.goals)
        fun lighter(goals: NutritionGoals) = set.copy(nutrition = NutritionLog(goals = goals), scaleWeights = listOf(ScaleWeightRecord(id = "w", date = today, weightKg = goals.plan!!.fromKg - 6))).goalForNow(today)!!
        val next = lighter(set.nutrition.goals)
        assertEquals(210 to 55, next.carbs to next.fat)
        assertTrue("worked out, so it follows", next.protein!! < set.nutrition.goals.protein!!)
        assertEquals("typed, so it does not", 150, lighter(set.nutrition.goals.copy(protein = 150)).protein)
        assertNull("taken away, so it stays away", lighter(set.nutrition.goals.copy(protein = null)).protein)
        assertEquals("a typed protein outlives the plan", NutritionGoals(protein = 150, carbs = 210, fat = 55), set.nutrition.goals.copy(protein = 150).withoutPlan())
    }

    @Test fun aGoalSetAnotherWayIsNotReplacedByQuestionsLeftHalfWay() {
        val commands = FoodTestData.commands()
        commands.editProfileSetup { draft.copy(step = SetupStep.READY) }
        commands.skipProfileSetup()
        commands.saveNutritionGoals(NutritionGoals(2100, 100))
        commands.restartOnboarding()
        commands.completeProfileSetup()
        assertEquals(NutritionGoals(2100, 100), commands.data.value.nutrition.goals)
    }

    @Test fun undoPutsBackEverythingTheGoalTouchedAndNothingElse() {
        val commands = FoodTestData.commands()
        val now = LocalDate.now()
        commands.saveScaleWeight(ScaleWeightRecord(id = "mine", date = now, weightKg = 75.0, bodyFatPercent = 20.0))
        val before = commands.data.value
        val change = commands.saveGoalPlan(before.profileSetupDraft(now).copy(eats = true, trains = false, gender = ProfileGender.MAN, heightText = "175", ageText = "31", aim = BodyAim.LOSE, weeklyGoal = 6).withPounds(true).copy(weightText = "158", weightEdited = true))!!
        commands.data.value.let { after ->
            assertEquals(158 / 2.2046226218, after.scaleWeights.single().weightKg, .001)
            assertTrue(after.preferences.pounds && after.preferences.stepGoal == 8000 && after.onboarding.gender == ProfileGender.MAN)
            assertEquals("a goal says nothing about workouts or the setup", before.preferences.weeklyWorkoutGoal to before.onboarding.completed, after.preferences.weeklyWorkoutGoal to after.onboarding.completed)
        }
        commands.logFood(FoodTestData.food("roti").serving(), now, Meal.LUNCH)
        commands.undoGoalPlan(change)
        val undone = commands.data.value
        assertEquals("what happened since stays", 1, undone.nutrition.entries.size)
        assertEquals(before.scaleWeights, undone.scaleWeights)
        assertEquals(before.nutrition.goals, undone.nutrition.goals)
        assertEquals(before.preferences.let { listOf(it.stepGoal, it.pounds, it.heightInFeet) }, undone.preferences.let { listOf(it.stepGoal, it.pounds, it.heightInFeet) })
        assertEquals(before.onboarding, undone.onboarding)
    }

    @Test fun theDayItIsReached() {
        assertEquals(today.plusDays(98), arrival(72.0, 65.0, .5, today))
        assertEquals(today, arrival(72.0, 72.0, .5, today))
    }

    @Test fun nothingIsPlannedFromAMissingAnswerOrForAChild() {
        assertNotNull(draft.calorieGoal())
        for (missing in listOf(draft.copy(weightText = ""), draft.copy(heightText = ""), draft.copy(ageText = ""), draft.copy(aim = null), draft.copy(eats = false), draft.copy(ageText = "16")))
            assertNull(missing.calorieGoal())
        assertFalse(SetupStep.PLAN in draft.copy(ageText = "16").steps(true))
        assertFalse(draft.copy(step = SetupStep.WEIGHT, heightText = "").canContinue())
        assertTrue("without an aim nothing is needed", draft.copy(step = SetupStep.WEIGHT, aim = null, weightText = "", heightText = "", ageText = "").canContinue())
        assertEquals("losing from the least healthy weight holds it", BodyAim.HOLD, draft.copy(weightText = "55").let { it.plannedAim(it.planner()!!) })
    }

    @Test fun answersAndPlansSurviveSaving() {
        val full = draft.copy(step = SetupStep.PLAN, day = DayKind.STANDING, steps = 9500, paceKg = .25, targetKg = 66.0)
        assertEquals(full, ProfileSetupDraft.fromJson(JSONObject(full.json().toString())))
        val saved = AppData().withProfileSetup(full, today).withGoalPlan(full, today)
        assertEquals(9500, saved.preferences.stepGoal)
        assertEquals(66.0, saved.nutrition.goals.plan!!.targetKg!!, 0.0)
        assertEquals(1995, saved.nutrition.goals.plan!!.bornIn)
        assertEquals(saved.nutrition, NutritionCodec.decode(JSONObject(NutritionCodec.encode(saved.nutrition).toString())))
        val again = saved.profileSetupDraft(today)
        assertEquals("setup opens on the same goal", full.calorieGoal(), again.copy(trains = false, eats = true).calorieGoal())
        val newer = NutritionCodec.encode(saved.nutrition).apply { getJSONObject("goals").getJSONObject("plan").put("aim", "SOMETHING_NEW") }
        assertEquals("the goal stays when its plan cannot be read", saved.nutrition.goals.copy(plan = null), NutritionCodec.decode(newer).goals)
        assertNull("nothing is changed without an aim", AppData().withGoalPlan(full.copy(aim = null), today).nutrition.goals.kcal)
    }

    @Test fun aGoalFollowsTheWeightOnlyWhenItHasReallyMoved() {
        fun weighing(kg: Double, by: AppData) = by.copy(scaleWeights = listOf(ScaleWeightRecord(id = "w", date = today, weightKg = kg)))
        val set = AppData().withProfileSetup(draft.copy(targetKg = 66.0), today).withGoalPlan(draft.copy(targetKg = 66.0), today)
        assertNull(weighing(71.0, set).goalForNow(today))
        val lighter = weighing(69.5, set).goalForNow(today)!!
        assertTrue(lighter.kcal!! < set.nutrition.goals.kcal!!)
        assertEquals(BodyAim.LOSE, lighter.plan!!.aim)
        val there = weighing(65.8, set).goalForNow(today)!!
        assertEquals(BodyAim.HOLD, there.plan!!.aim)
        assertTrue(there.kcal!! > lighter.kcal!!)
        assertNull("and then it leaves them alone", weighing(63.0, set.copy(nutrition = set.nutrition.copy(goals = there))).goalForNow(today))
        assertNull("a typed goal is never touched", weighing(60.0, set.copy(nutrition = set.nutrition.copy(goals = NutritionGoals(1800, 90)))).goalForNow(today))
    }

    @Test fun aPreviousWeightOfferCannotReplaceANewerGoal() {
        val plan = draft.copy(targetKg = 66.0)
        val data = AppData().withProfileSetup(plan, today).withGoalPlan(plan, today).copy(
            scaleWeights = listOf(ScaleWeightRecord(date = today, weightKg = 65.5)))
        val offer = data.goalRevision(today)!!
        assertTrue(offer.maintenance)
        val commands = WorkoutCommands(data, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default), {})
        assertFalse(commands.acceptGoalRevision(offer, today.plusDays(1)))
        assertTrue(commands.acceptGoalRevision(offer, today))
        assertFalse(commands.acceptGoalRevision(offer, today))
        commands.saveNutritionGoals(NutritionGoals(2000, 95))
        assertFalse(commands.acceptGoalRevision(offer, today))
        assertEquals(2000, commands.data.value.nutrition.goals.kcal)
    }
}
