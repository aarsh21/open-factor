package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class RepeatLastTimeTest {
    private val metrics = listOf(SetMetric.WEIGHT, SetMetric.REPS)
    private val last = LoggedSet(weightKg = 57.5, reps = 8, rir = 2, completed = true)
    private val empty = LoggedSet(id = "s1")

    private fun repeat(set: LoggedSet, previous: LoggedSet?) =
        Workout(name = "Pull", exercises = listOf(SessionExercise(id = "e", exerciseId = "row", sets = listOf(set, LoggedSet(id = "s2")))))
            .let { it to it.withSetRepeated("e", set.id, previous, Preferences(restSeconds = 60), 1_000, metrics) }

    @Test fun oneTapLogsLastTimesValuesAndStartsRest() {
        val (_, after) = repeat(empty, last)
        val set = after.exercises.single().sets.first()
        assertTrue(set.completed)
        assertEquals(57.5, set.weightKg!!, 0.0)
        assertEquals(8, set.reps)
        assertNull("Effort is never repeated", set.rir)
        assertEquals(61_000L, after.restUntil)
        assertEquals("Only the tapped row changes", LoggedSet(id = "s2"), after.exercises.single().sets.last())
    }

    @Test fun enteredValuesAlwaysWin() {
        val set = repeat(empty.copy(weightKg = 60.0), last).second.exercises.single().sets.first()
        assertEquals(60.0, set.weightKg!!, 0.0)
        assertEquals(8, set.reps)
        assertTrue(set.completed)
    }

    @Test fun missingOrInvalidHintsChangeNothing() {
        for (previous in listOf(null, last.copy(reps = null), last.copy(reps = 0))) {
            val (before, after) = repeat(empty, previous)
            assertEquals(before, after)
        }
    }

    @Test fun uncheckingKeepsTheAcceptedValuesForEditing() {
        val logged = repeat(empty, last).second
        val undone = logged.withSetRepeated("e", "s1", last, Preferences(), 2_000, metrics).exercises.single().sets.first()
        assertFalse(undone.completed)
        assertEquals(57.5, undone.weightKg!!, 0.0)
        assertEquals(8, undone.reps)
    }

    @Test fun aLoggedRowBeingCorrectedIsNeverRefilled() {
        val correcting = LoggedSet(id = "s1", weightKg = 50.0, completed = true)
        assertEquals(correcting, correcting.withLastTime(last, metrics))
    }
}
