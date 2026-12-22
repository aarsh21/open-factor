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
        assertEquals(SetupStep.entries, both.steps)
        val food = ProfileSetupDraft(trains = false, eats = true)
        assertEquals(listOf(SetupStep.CHOOSE, SetupStep.WEIGHT, SetupStep.PRACTICE), food.steps)
        assertEquals("a stage past the end is the last question", SetupStep.PRACTICE, food.copy(stage = 3).step)
        assertFalse(ProfileSetupDraft(trains = false, eats = false).canContinue())
        assertFalse(ProfileSetupDraft(stage = 1, days = emptySet()).canContinue())
        assertFalse(ProfileSetupDraft(stage = 2, weightText = "wrong").canContinue())
        assertTrue("weight is optional", ProfileSetupDraft(stage = 2).canContinue())
        assertEquals(5, ProfileSetupDraft().withDays(spreadDays(5)).weeklyGoal)
        assertEquals("a goal is never zero", 1, ProfileSetupDraft().withDays(emptySet()).weeklyGoal)
    }

    @Test fun answersSurviveAClosedAppAndOlderDraftsStillOpen() {
        val draft = ProfileSetupDraft(stage = 1, trains = false, eats = true, days = setOf(1, 6), plan = false, weeklyGoal = 2)
        assertEquals(draft, ProfileSetupDraft.fromJson(JSONObject(draft.json().toString())))
        val old = draft.json().apply { listOf("trains", "eats", "days", "plan").forEach(::remove) }.put("weeklyGoal", 4)
        val opened = ProfileSetupDraft.fromJson(old)
        assertEquals(true to false, opened.trains to opened.eats)
        assertEquals(spreadDays(4), opened.days)
        assertTrue(ProfileSetupDraft.fromJson(draft.json().put("days", org.json.JSONArray(listOf(3, 9, -1)))).days == setOf(3))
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
            assertTrue("practice is never history", it.history.isEmpty() && it.nutrition.entries.isEmpty())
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
    private fun ProfileSetupDraft.at(practice: Practice = Practice(), rtl: Boolean = false, leaving: Boolean = false) =
        shape(plane, page, StageMeasures(edge = 20f, floor = 8f, gap = 6f, rtl = rtl), practice, leaving)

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
        val week = ProfileSetupDraft(stage = 1, days = setOf(0, 6)).at().training
        assertEquals(listOf(200f, 992f, 992f, 992f, 992f, 992f, 200f), week.map { it.top })
        assertTrue("neighbours stay apart", week.zipWithNext().all { (a, b) -> b.left - a.right == 6f })
        val mirrored = ProfileSetupDraft(stage = 1, days = setOf(0)).at(rtl = true).training
        assertEquals("Monday starts on the right in a right-to-left language", 700f, mirrored.first().right)
    }

    @Test fun aSwipeCarriesThePlaneAndALogFillsIt() {
        val draft = ProfileSetupDraft(stage = 3, eats = true)
        assertEquals(20f, draft.at().training.last().right)
        val half = draft.at(Practice().apply { setPull = .5f }).training.last().right
        assertEquals(360f, half)
        val done = Practice().apply { set = true; food = true }
        assertTrue(done.done(draft))
        assertEquals(700f, draft.at(done).training.last().right)
        assertEquals(700f, draft.at(done).food.right)
        assertFalse("food alone is not done when training was chosen", Practice().apply { food = true }.done(draft))
    }

    @Test fun leavingFloodsThePageWithTheHalfThatComesNext() {
        val training = ProfileSetupDraft(stage = 3).at(leaving = true).training
        assertEquals(Rect(0f, 0f, 100f, 1400f), training.first())
        assertEquals(700f, training.last().right)
        assertEquals(Rect(0f, 0f, 700f, 1400f), ProfileSetupDraft(stage = 2, trains = false, eats = true).at(leaving = true).food)
    }
}
