package org.openfactor.app.features.profile

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.openfactor.app.*

class SkippedWeekTest {
    private val today = LocalDate.of(2026, 12, 25)

    @Test fun skippingTheWeekSetsNoGoalAndGoesOn() {
        val asked = ProfileSetupDraft(step = SetupStep.WEEK)
        val skipped = asked.withoutWeek().moved(1, health = false)!!
        assertEquals(SetupStep.WEIGHT, skipped.step)
        assertEquals(skipped, ProfileSetupDraft.fromJson(skipped.json()))
        assertNull(skipped.validationError())
        assertTrue(skipped.copy(step = SetupStep.READY).canContinue())
        assertNull(starterWeek(skipped.days))
        val saved = AppData().withProfileSetup(skipped, today)
        assertNull(saved.preferences.weeklyWorkoutGoal)
        assertEquals(DataCodec.decode(DataCodec.encode(saved)), saved)
        assertEquals(3, AppData().withProfileSetup(asked, today).preferences.weeklyWorkoutGoal)
    }

    @Test fun theProfileDoesNotSetAGoalByItself() {
        val none = AppData().withProfileSetup(ProfileSetupDraft().withoutWeek(), today)
        val opened = none.profileSetupDraft(today)
        assertTrue(opened.days.isEmpty())
        assertNull(none.withProfileSetup(opened.copy(name = "Meera"), today).preferences.weeklyWorkoutGoal)
        assertEquals(1, none.withProfileSetup(opened.withWeeklyGoal(1), today).preferences.weeklyWorkoutGoal)
        assertEquals(5, none.withProfileSetup(opened.withWeeklyGoal(5), today).preferences.weeklyWorkoutGoal)
        assertNull(none.withProfileSetup(opened.withWeeklyGoal(5).withWeeklyGoal(0), today).preferences.weeklyWorkoutGoal)
    }

    @Test fun noTrainingIsCountedIntoACalorieGoalNobodyAnswered() {
        val body = ProfileSetupDraft(eats = true, aim = BodyAim.HOLD, ageText = "30", weightText = "70", heightText = "175", gender = ProfileGender.MAN)
        assertEquals(3, body.planner()!!.workouts)
        assertEquals(0, body.withoutWeek().planner()!!.workouts)
    }

    @Test fun someoneWhoOnlyLogsFoodHasNoWorkoutGoal() =
        assertNull(AppData().withProfileSetup(ProfileSetupDraft(trains = false, eats = true), today).preferences.weeklyWorkoutGoal)
}
