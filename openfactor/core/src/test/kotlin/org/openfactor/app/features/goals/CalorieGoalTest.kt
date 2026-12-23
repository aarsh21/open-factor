package org.openfactor.app

import java.time.LocalDate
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
                if (aim == BodyAim.LOSE) assertTrue("$planner $pace", goal.kcal >= planner.least && pace <= kg * .0101 && planner.targets(aim)!!.start * 10_000 / cm / cm >= 18.499)
            }
            assertTrue(planner.goal(BodyAim.HOLD, null).kcal in NutritionGoals.MIN_GOAL_KCAL..8000)
        }
    }

    @Test fun aWishIsKeptAsNearAsItCanBe() {
        assertEquals(.5, man().pace(BodyAim.LOSE, false, null)!!, 0.0)
        assertEquals("the nearest pace on offer", .5, man().pace(BodyAim.LOSE, false, 1.0)!!, 0.0)
        assertEquals(.25, man().pace(BodyAim.GAIN, false, null)!!, 0.0)
        assertEquals("never under a healthy weight", 18.5 * 1.75 * 1.75, man().target(BodyAim.LOSE, 40.0)!!, .001)
        assertNull(man().target(BodyAim.HOLD, 60.0))
        assertEquals("one pound a week", .4536, man().pace(BodyAim.LOSE, true, null)!!, .001)
    }

    @Test fun proteinFollowsTrainingAndNotEveryKilo() {
        assertEquals(115, man(workouts = 3).goal(BodyAim.LOSE, .5).protein)
        assertEquals(85, man().goal(BodyAim.LOSE, .5).protein)
        assertEquals(70, man().goal(BodyAim.HOLD, null).protein)
        assertEquals(man(100.0, workouts = 3).goal(BodyAim.HOLD, null).protein, man(150.0, workouts = 3).goal(BodyAim.HOLD, null).protein)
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
}
