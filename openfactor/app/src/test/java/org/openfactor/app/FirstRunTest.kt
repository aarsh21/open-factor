package org.openfactor.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the first run asks, what it saves, and where its two planes stand for every answer. */
class FirstRunTest {
    private val catalog = starterWeek((0..6).toSet())!!.days.plus(starterWeek(setOf(0, 2, 4))!!.days).plus(starterWeek(spreadDays(4))!!.days).filterNotNull()
        .flatMap { it.prescriptions }.map { it.exerciseId }.distinct().map { Exercise(it, it, "Chest", "Barbell") }

    private fun commands(data: AppData, exercises: List<Exercise> = catalog) =
        WorkoutCommands(data, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), write = {}, catalog = { exercises })

    private fun setup(draft: ProfileSetupDraft, data: AppData = AppData()) = data.copy(onboarding = OnboardingState(profileDraft = draft))

    @Test fun theFirstWeekFitsTheDaysSomeoneHas() {
        assertNull(starterWeek(emptySet()))
        val expected = mapOf(1 to "Full body", 2 to "Full body", 3 to "Full body", 4 to "Upper / Lower", 5 to "Upper / Lower / Push / Pull / Legs",
            6 to "Push / Pull / Legs", 7 to "Push / Pull / Legs")
        for ((count, name) in expected) {
            val days = spreadDays(count)
            assertEquals(count, days.size)
            val week = starterWeek(days)!!
            assertEquals(name, week.name)
            assertEquals("workouts stand on the chosen days only", days, week.days.indices.filter { week.days[it] != null }.toSet())
        }
        assertEquals(listOf(null, "Full body A", null, null, null, "Full body B", null), starterWeek(setOf(5, 1))!!.days.map { it?.name })
        assertEquals(listOf("Push", "Pull", "Legs", "Push", "Pull", "Legs", null), starterWeek((0..5).toSet())!!.days.map { it?.name })
        assertEquals("nothing outside the week counts", starterWeek(setOf(0)), starterWeek(setOf(-1, 0, 9)))
    }

    @Test fun aWorkoutThatComesRoundTwiceIsOneTemplate() {
        val made = starterWeek((0..6).toSet())!!.materialize(catalog)
        assertEquals(listOf("Push", "Pull", "Legs"), made.routines.map { it.name })
        assertEquals(made.split.days[0], made.split.days[3])
        assertEquals(made.split.days[0], made.split.days[6])
        assertTrue(made.split.days.all { id -> made.routines.any { it.id == id } })
    }

    @Test fun onlyTheQuestionsThatApplyAreAsked() {
        val both = ProfileSetupDraft(eats = true)
        assertEquals("everything, once there is a goal", SetupStep.entries, both.copy(aim = BodyAim.LOSE).steps(health = true))
        assertEquals("nothing more about a goal nobody has", SetupStep.entries - setOf(SetupStep.MOVE, SetupStep.PLAN), both.steps(health = true))
        assertTrue("a goal belongs to food", ProfileSetupDraft(aim = BodyAim.LOSE).steps(health = true).none { it != SetupStep.WEIGHT && it in GoalSteps })
        val food = ProfileSetupDraft(trains = false, eats = true)
        assertEquals(listOf(SetupStep.CHOOSE, SetupStep.HEALTH, SetupStep.AIM, SetupStep.WEIGHT, SetupStep.ASSIST, SetupStep.READY), food.steps(health = true))
        assertEquals("a phone without Health Connect is never asked", listOf(SetupStep.CHOOSE, SetupStep.AIM, SetupStep.WEIGHT, SetupStep.ASSIST, SetupStep.READY), food.steps(health = false))
        assertFalse("photos of meals are only for someone who logs food", SetupStep.ASSIST in ProfileSetupDraft().steps(health = true))
        assertTrue("connecting is optional", both.copy(step = SetupStep.ASSIST).canContinue())
        assertTrue("connecting is optional", both.copy(step = SetupStep.HEALTH).canContinue())
        assertFalse(ProfileSetupDraft(trains = false, eats = false).canContinue())
        assertFalse(ProfileSetupDraft(step = SetupStep.WEEK, days = emptySet()).canContinue())
        assertFalse(ProfileSetupDraft(step = SetupStep.WEIGHT, weightText = "wrong").canContinue())
        assertTrue("weight is optional", ProfileSetupDraft(step = SetupStep.WEIGHT).canContinue())
        assertEquals(5, ProfileSetupDraft().withDays(spreadDays(5)).weeklyGoal)
        assertEquals("a goal is never zero", 1, ProfileSetupDraft().withDays(emptySet()).weeklyGoal)
    }

    @Test fun answersSurviveAClosedAppAndOlderDraftsStillOpen() {
        val draft = ProfileSetupDraft(step = SetupStep.WEEK, trains = false, eats = true, days = setOf(1, 6), plan = false, weeklyGoal = 2)
        assertEquals(draft, ProfileSetupDraft.fromJson(JSONObject(draft.json().toString())))
        val old = draft.json().apply { listOf("trains", "eats", "days", "plan").forEach(::remove) }.put("weeklyGoal", 4)
        val opened = ProfileSetupDraft.fromJson(old)
        assertEquals(true to false, opened.trains to opened.eats)
        assertEquals(spreadDays(4), opened.days)
        assertTrue(ProfileSetupDraft.fromJson(draft.json().put("days", org.json.JSONArray(listOf(3, 9, -1)))).days == setOf(3))
    }

    @Test fun oneQuestionOnAndBackStepsOverWhatDoesNotApply() {
        val both = ProfileSetupDraft(step = SetupStep.WEEK)
        assertEquals(SetupStep.HEALTH, both.moved(1, health = true)!!.step)
        assertEquals(SetupStep.WEIGHT, both.moved(1, health = false)!!.step)
        val weight = both.copy(step = SetupStep.WEIGHT)
        assertEquals(SetupStep.HEALTH, weight.moved(-1, health = true)!!.step)
        assertEquals(SetupStep.WEEK, weight.moved(-1, health = false)!!.step)
        assertNull(ProfileSetupDraft().moved(-1, health = true))
        assertNull(both.copy(step = SetupStep.READY).moved(1, health = true))
        // Saved on a phone with Health Connect and opened where it is gone.
        val left = both.copy(step = SetupStep.HEALTH)
        assertEquals(SetupStep.WEIGHT, left.on(health = false).step)
        assertEquals(left, left.on(health = true))
        assertEquals(SetupStep.READY, left.moved(2, health = true)!!.step)
        assertEquals(SetupStep.READY, left.moved(1, health = false)!!.step)
    }

    @Test fun aSetupLeftHalfwayInAnOlderVersionOpensOnTheSameQuestion() {
        fun old(stage: Int, trains: Boolean) = ProfileSetupDraft.fromJson(ProfileSetupDraft(trains = trains, weightText = "80").json().apply { remove("step") }.put("stage", stage))
        assertEquals(listOf(SetupStep.CHOOSE, SetupStep.WEEK, SetupStep.WEIGHT, SetupStep.READY), (0..3).map { old(it, true).step })
        assertEquals(listOf(SetupStep.CHOOSE, SetupStep.WEIGHT, SetupStep.READY, SetupStep.READY), (0..3).map { old(it, false).step })
        assertEquals("80", old(2, true).weightText)
        assertEquals(SetupStep.CHOOSE, ProfileSetupDraft.fromJson(ProfileSetupDraft().json().put("step", "FROM_THE_FUTURE")).step)
    }

    @Test fun aSetupLeftHalfwayIn016OpensOnTheSameQuestion() {
        // 0.16.0 wrote the question by name and had no question about photos.
        for (step in listOf("CHOOSE", "WEEK", "HEALTH", "WEIGHT", "PRACTICE"))
            assertEquals(if (step == "PRACTICE") "READY" else step, ProfileSetupDraft.fromJson(ProfileSetupDraft(eats = true).json().put("step", step)).on(health = true).step.name)
        val before = ProfileSetupDraft(step = SetupStep.READY, eats = true)
        assertEquals("one step back finds the new question", SetupStep.ASSIST, before.moved(-1, health = true)!!.step)
        // Food was switched off again after the question was reached.
        assertEquals(SetupStep.READY, ProfileSetupDraft(step = SetupStep.ASSIST).on(health = true).step)
    }

    @Test fun askingAboutAProviderFloodsTheFoodPlaneAndTrainingWaitsOnTheFloor() {
        val at = ProfileSetupDraft(step = SetupStep.ASSIST, eats = true).shape(plane, page, StageMeasures(edge = 20f, floor = 8f, gap = 6f, rtl = false), false)
        assertEquals(plane, at.food)
        assertTrue(at.training.all { it.height == 0f } && at.share.height == 0f)
    }

    @Test fun oneFoodPlaneAnswersEveryQuestionAboutAGoal() {
        val goal = ProfileSetupDraft(eats = true, aim = BodyAim.GAIN)
        assertEquals("a stripe while there is no answer", Rect(0f, 200f, 20f, 1000f), goal.copy(step = SetupStep.AIM, aim = null).at().food)
        goal.copy(step = SetupStep.AIM).at().food.let { assertEquals(1000f, it.bottom); assertEquals(700f, it.width); assertEquals(800f / 3, it.height, .01f) }
        assertEquals(plane, goal.copy(step = SetupStep.WEIGHT).at().food)
        assertEquals(plane, goal.copy(step = SetupStep.PLAN).at().food)
        assertEquals("the least still shows an edge to pull", 20f, goal.copy(step = SetupStep.MOVE, steps = STEP_GOALS.first).at().food.right)
        assertEquals(700f, goal.copy(step = SetupStep.MOVE, steps = STEP_GOALS.last).at().food.right)
        assertTrue(goal.copy(step = SetupStep.MOVE).at().training.all { it.height == 0f })
        for (steps in STEP_GOALS step 500) assertEquals(steps, stepsAt(stepShare(steps)))
        Slope(.2f, .6f, .5f).let { assertEquals(.2f, it.at(0f)); assertEquals(.4f, it.at(.25f), .001f); assertEquals(.6f, it.at(.9f)) }
    }

    @Test fun thePlanIsSaidTheWaySomeoneWouldSayIt() {
        val today = java.time.LocalDate.of(2026, 12, 23)
        val lose = ProfileSetupDraft(eats = true, trains = false, aim = BodyAim.LOSE, weightText = "72", heightText = "175", ageText = "31", gender = ProfileGender.MAN, targetKg = 65.0)
        assertEquals("65 kg in March", lose.planTitle(today))
        assertEquals("About 31 Mar, at 0.5 kg a week.", lose.planLine(today))
        assertEquals("65 kg in Feb 2028".length, lose.copy(paceKg = .25, targetKg = 57.0).planTitle(today).length)
        assertEquals("143 lb", lose.withPounds(true).copy(targetKg = 65.0).planTitle(today).substringBefore(" in"))
        assertEquals("Stay at 72 kg", lose.copy(aim = BodyAim.HOLD).planTitle(today))
        assertEquals("Stay at 55 kg", lose.copy(weightText = "55").planTitle(today))
        val used = lose.planner()!!.need.total
        assertEquals("a typed number keeps the plan it still fits", lose.planTitle(today), lose.copy(ownKcal = lose.calorieGoal()!!.kcal).planTitle(today))
        assertEquals("Your goal", lose.copy(ownKcal = used + 300).planTitle(today))
        assertEquals("You use about ${used.toDouble().wholeNumber()} a day.", lose.copy(ownKcal = used + 300).planLine(today))
        assertTrue("doctor" in lose.copy(weightText = "55").planLine(today))
    }

    @Test fun aNewAppOffersBothHalvesAndLaterItIsAsSomeoneLeftIt() {
        assertTrue(AppData().profileSetupDraft().let { it.trains && it.eats })
        assertFalse(AppData(onboarding = OnboardingState(completed = true)).profileSetupDraft().eats)
    }

    @Test fun theExampleMealHasTheNumbersTheAppWouldLog() {
        val foods = FoodCatalog.parse(java.io.File("src/main/assets/foods/catalog.tsv").readText()).associateBy { it.id }
        ExampleMeal.forEach { served ->
            val food = foods.getValue(served.food)
            val measure = food.measures.first { it.label.startsWith(served.measure) }
            assertEquals(served.name, food.serving(measure, served.count).nutrients.kcal, served.kcal.toDouble(), .5)
        }
    }

    @Test fun finishingSetsUpTheHalvesThatWereChosen() {
        val both = commands(setup(ProfileSetupDraft(eats = true).withDays(spreadDays(4))))
        assertNull(both.completeProfileSetup())
        both.data.value.let {
            assertTrue(it.onboarding.completed)
            assertTrue(it.preferences.foodTracking)
            assertEquals(4, it.preferences.weeklyWorkoutGoal)
            assertEquals(listOf("Upper A", "Lower A", "Upper B", "Lower B"), it.routines.map(Routine::name))
            assertEquals(1, it.templateSplits.size)
            assertTrue("nothing was logged for them", it.history.isEmpty() && it.nutrition.entries.isEmpty())
        }
        val food = commands(setup(ProfileSetupDraft(trains = false, eats = true)), emptyList())
        assertNull(food.completeProfileSetup())
        assertTrue(food.data.value.preferences.foodTracking)
        assertTrue(food.data.value.routines.isEmpty())
        val bare = commands(setup(ProfileSetupDraft(plan = false)), emptyList())
        assertNull(bare.completeProfileSetup())
        assertFalse(bare.data.value.preferences.foodTracking)
        assertTrue(bare.data.value.routines.isEmpty())
    }

    @Test fun finishingNeverAddsToSomeonesOwnTemplatesOrRunsAheadOfTheExercises() {
        val mine = Routine(name = "Mine", exerciseIds = listOf(catalog.first().id))
        val kept = commands(setup(ProfileSetupDraft(), AppData(routines = listOf(mine))))
        assertNull(kept.completeProfileSetup())
        assertEquals(listOf(mine), kept.data.value.routines)

        val early = commands(setup(ProfileSetupDraft()), emptyList())
        assertNotNull("the exercises have not loaded yet", early.completeProfileSetup())
        assertFalse(early.data.value.onboarding.completed)
        assertFalse(AppData(routines = listOf(mine)).profileSetupDraft().plan)
    }

    private val page = Size(700f, 1400f)
    private val plane = Rect(0f, 200f, 700f, 1000f)
    private fun ProfileSetupDraft.at(rtl: Boolean = false, leaving: Boolean = false, toFood: Boolean = !trains) =
        shape(plane, page, StageMeasures(edge = 20f, floor = 8f, gap = 6f, rtl = rtl), leaving, toFood = toFood)

    @Test fun thePlanesFillWithWhatIsChosen() {
        val training = ProfileSetupDraft().at()
        assertEquals(Rect(0f, 200f, 100f, 600f), training.training.first())
        assertEquals("seven strips cover the whole half", 700f, training.training.last().right)
        assertEquals("food waits as a stripe", Rect(0f, 600f, 20f, 1000f), training.food)
        val food = ProfileSetupDraft(trains = false, eats = true).at()
        assertEquals(20f, food.training.last().right)
        assertEquals(Rect(0f, 600f, 700f, 1000f), food.food)
    }

    @Test fun theDaysStandWhereTheyWereChosen() {
        val week = ProfileSetupDraft(step = SetupStep.WEEK, days = setOf(0, 6)).at().training
        assertEquals(listOf(200f, 992f, 992f, 992f, 992f, 992f, 200f), week.map { it.top })
        assertTrue("neighbours stay apart", week.zipWithNext().all { (a, b) -> b.left - a.right == 6f })
        val mirrored = ProfileSetupDraft(step = SetupStep.WEEK, days = setOf(0)).at(rtl = true).training
        assertEquals("Monday starts on the right in a right-to-left language", 700f, mirrored.first().right)
    }

    @Test fun connectingFloodsTheTopAndItsWeekStandsInTheStrips() {
        val draft = ProfileSetupDraft(step = SetupStep.HEALTH, eats = true)
        fun at(health: HealthPlanes, answers: ProfileSetupDraft = draft) = answers.shape(plane, page, StageMeasures(edge = 20f, floor = 8f, gap = 6f, rtl = false), false, health)
        val waiting = at(HealthPlanes())
        assertEquals("three stripes wait", listOf(20f, 20f, 370f), listOf(waiting.training.last().right, waiting.share.right, waiting.food.right))
        assertEquals("sharing starts under reading", 6f, waiting.share.top - waiting.training.last().bottom, .01f)
        assertEquals(6f, waiting.food.left - at(HealthPlanes(workouts = true)).share.right)
        val read = at(HealthPlanes(read = true, week = listOf(1f, null, 0f, .5f, null, null, null))).training
        val sky = (read.first().bottom - 200f) * .3f
        assertEquals("the best day reaches the top", 200f, read[0].top, .01f)
        assertEquals("a day nobody counted adds nothing", 200f + sky, read[1].top, .01f)
        assertEquals("a measured zero is still marked", 200f + sky - 8f, read[2].top, .01f)
        assertEquals(200f + sky / 2, read[3].top, .01f)
        assertEquals("reading never fills a share", 20f, at(HealthPlanes(read = true)).share.right)
        val alone = at(HealthPlanes(shares = false))
        assertEquals("the whole page while it still has to be installed", 1000f, alone.training.first().bottom)
        assertEquals(0f, alone.share.height + alone.food.height)
        assertEquals("only workouts to share", 700f, at(HealthPlanes(workouts = true), draft.copy(eats = false)).share.right)
        assertEquals(0f, at(HealthPlanes(), draft.copy(trains = false)).share.height)
    }

    @Test fun theLastPageStandsTheWeekInTheTrainingPlaneAndLeavesRoomForItsWords() {
        val both = ProfileSetupDraft(step = SetupStep.READY, eats = true, days = setOf(0, 2)).at()
        assertEquals("a chosen day reaches the top", listOf(200f, 280f, 200f, 280f), both.training.take(4).map { it.top })
        assertTrue("the words stand on one solid plane", both.training.all { it.bottom == 600f })
        assertEquals(Rect(0f, 606f, 700f, 1000f), both.food)
        assertEquals("one half takes the page", 1000f, ProfileSetupDraft(step = SetupStep.READY).at().training.first().bottom)
        assertEquals(plane, ProfileSetupDraft(step = SetupStep.READY, trains = false, eats = true).at().food)
    }

    @Test fun theLastPageSaysWhatIsNextInTheirOwnWords() {
        val wednesday = java.time.LocalDate.of(2026, 12, 23)
        val draft = ProfileSetupDraft(eats = true)
        assertEquals(listOf("Today", "Tomorrow", "Friday", "Monday"), listOf(setOf(2, 4), setOf(3), setOf(4), setOf(0)).map { draft.withDays(it).firstDay(wednesday, java.util.Locale.ENGLISH) })
        assertEquals("the app starts a new plan at its beginning, whatever the day", "Full body A", draft.firstWorkout(AppData()))
        assertEquals("First workout", draft.copy(plan = false).firstWorkout(AppData()))
        assertEquals("Mine", draft.firstWorkout(AppData(routines = listOf(Routine(name = "Mine", exerciseIds = listOf("one"))))))
        val made = commands(setup(draft)).apply { assertNull(completeProfileSetup()) }.data.value
        assertEquals("what was promised is what is offered", draft.firstWorkout(AppData()), made.upNext()!!.routine.name)
    }

    @Test fun leavingFloodsThePageWithTheHalfThatComesNext() {
        val training = ProfileSetupDraft(step = SetupStep.READY).at(leaving = true).training
        assertEquals(Rect(0f, 0f, 100f, 1400f), training.first())
        assertEquals(700f, training.last().right)
        assertEquals(Rect(0f, 0f, 700f, 1400f), ProfileSetupDraft(step = SetupStep.WEIGHT, trains = false, eats = true).at(leaving = true).food)
        val toFood = ProfileSetupDraft(step = SetupStep.READY, eats = true).at(leaving = true, toFood = true)
        assertEquals("either half can be the way in", Rect(0f, 0f, 700f, 1400f), toFood.food)
        assertTrue(toFood.training.all { it.height == 0f })
    }
}
