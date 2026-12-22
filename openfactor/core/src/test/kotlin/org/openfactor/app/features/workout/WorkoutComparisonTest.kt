package org.openfactor.app

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutComparisonTest {
    private fun workout(at: Long, kg: Double, routine: String? = null, name: String = "Push", sets: Int = 1, completed: Boolean = true) = Workout(
        name = name, startedAt = at, finishedAt = at + 60_000 * sets, routineId = routine,
        exercises = listOf(SessionExercise(exerciseId = "bench", sets = List(sets) { LoggedSet(weightKg = kg, reps = 10, completed = completed) })),
    )

    @Test fun comparesWithTheLatestEarlierRunOfTheSameTemplate() {
        val now = workout(9_000_000, 62.5, "push", sets = 3)
        val last = workout(5_000_000, 60.0, "push", sets = 2)
        val result = now.comparedWithLast(listOf(now, workout(1_000, 10.0, "push"), workout(8_000_000, 200.0, "legs"), last, workout(10_000_000, 1.0, "push")))!!
        assertEquals(last, result.previous)
        assertEquals(1, result.setsDelta)
        assertEquals(675.0, result.volumeDeltaKg, 0.0)
        assertEquals(60L, result.secondsDelta)
    }

    @Test fun freestyleMatchesByNameAndNeverAgainstATemplateOrAnEmptyWorkout() {
        val now = workout(9_000, 60.0)
        assertNull(now.comparedWithLast(listOf(workout(1, 60.0, "push"), workout(2, 60.0, name = "Legs"), workout(3, 60.0, completed = false))))
        assertEquals(4L, now.comparedWithLast(listOf(workout(4, 60.0, name = "push")))?.previous?.startedAt)
    }

    @Test fun volumeReadsAsAGroupedWholeNumber() {
        assertEquals("4,353 kg", 4352.5.displayVolume(false, Locale.US))
        assertEquals("9,596 lb", 4352.5.displayVolume(true, Locale.US))
        assertEquals("123.457 kg", 123456.7.displayVolume(false, Locale.GERMANY))
        assertEquals("0 kg", 0.0.displayVolume(false, Locale.US))
    }

    @Test fun aSharedDefaultNameIsNotTheSameWorkout() {
        val bench = workout(1_000, 60.0, name = "Workout")
        val squat = bench.copy(id = "squat", startedAt = 9_000_000, exercises = bench.exercises.map { it.copy(exerciseId = "squat") })
        assertNull(squat.comparedWithLast(listOf(bench)))
        val both = squat.copy(id = "both", exercises = squat.exercises + bench.exercises)
        assertEquals(bench, both.comparedWithLast(listOf(bench))!!.previous)
    }
}
