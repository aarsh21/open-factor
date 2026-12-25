package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PartialRepsTest {
    private val metrics = listOf(SetMetric.WEIGHT_PER_SIDE, SetMetric.REPS_PER_SIDE)
    private val reps = SetMetric.REPS_PER_SIDE

    private fun type(start: String, replace: Boolean, vararg keys: KeypadKey, hint: String? = null) =
        keys.fold(KeypadEdit(start, replace)) { state, key -> keypadEdit(state, key, reps, pounds = false, hint = hint) }.text

    private val plus = KeypadKey.Partial
    private fun d(value: Int) = KeypadKey.Digit(value)

    @Test fun plusThenDigitsAreThePartials() {
        assertEquals("8+3", type("8", true, plus, d(3)))
        assertEquals("8+12", type("8", false, plus, d(1), d(2)))
        assertEquals("last time's reps count as shown", "8+2", type("", true, plus, d(2), hint = "8+4"))
        assertEquals("pressed again, it starts the partials over", "8+5", type("8+3", true, plus, d(5)))
        assertEquals("no reps, nothing to add to", "", type("", true, plus))
        assertEquals("8+", type("8", true, plus, d(0)))
        assertEquals("8+999", type("8", true, plus, d(9), d(9), d(9), d(9)))
        assertEquals("weight has no partials", "20", keypadEdit(KeypadEdit("20", true), plus, SetMetric.WEIGHT, false).text)
    }

    @Test fun backspaceAndStepsWorkOnThePartials() {
        assertEquals("8", type("8", true, plus, d(3), KeypadKey.Backspace, KeypadKey.Backspace))
        assertEquals("8+4", type("8+3", true, KeypadKey.Increase))
        assertEquals("8", type("8+1", true, KeypadKey.Decrease))
        assertEquals("8+1", type("8", true, plus, KeypadKey.Increase))
        assertEquals("8", type("8", true, plus, KeypadKey.Decrease))
        assertEquals("9", type("8", true, KeypadKey.Increase))
    }

    @Test fun typedPartialsStayBesideTheFullReps() {
        val set = LoggedSet(weightKg = 27.5, reps = 8)
        val typed = set.withTypedActual(reps, "8+3", false)
        assertEquals(8 to 3, typed.reps to typed.partialReps)
        assertEquals("8+3", reps.entry(typed, false))
        assertTrue(typed.canComplete(metrics))
        assertNull(typed.withTypedActual(reps, "8+", false).partialReps)
        assertNull(typed.withTypedActual(reps, "8", false).partialReps)
        assertEquals("weight leaves them alone", 3, typed.withTypedActual(SetMetric.WEIGHT_PER_SIDE, "30", false).partialReps)
        for (wrong in listOf("", "+3", "8+0", "8+x", "8+3+1", "8+1000")) {
            val invalid = typed.withTypedActual(reps, wrong, false)
            assertEquals(wrong, null to null, invalid.reps to invalid.partialReps)
        }
        assertEquals("27.5 kg / side · 8 Reps / side + 3 partial", typed.describe(metrics, false))
    }

    @Test fun partialsNeverCountAsFullReps() {
        val set = LoggedSet(weightKg = 100.0, reps = 5, partialReps = 4, completed = true)
        val workout = Workout(name = "Pull", exercises = listOf(SessionExercise(exerciseId = "row", sets = listOf(set))))
        assertEquals(500.0, workout.volumeKg(), 0.0)
        assertEquals(500.0, exerciseRecords(listOf(workout), "row").bestSetVolume!!.valueKg, 0.0)
    }

    @Test fun repeatingLastTimeTakesWhatTheRowShows() {
        val last = LoggedSet(weightKg = 27.5, reps = 8, partialReps = 3, completed = true)
        assertEquals(3, LoggedSet().withLastTime(last, metrics).partialReps)
        assertNull("typed reps are the whole answer", LoggedSet(reps = 9).withLastTime(last, metrics).partialReps)
        val next = SessionExercise(exerciseId = "row", sets = listOf(last)).withNewSet().sets.last()
        assertEquals("a new set starts without them", 8 to null, next.reps to next.partialReps)
    }

    @Test fun backupsKeepThemAndOldOnesHaveNone() {
        val workout = Workout(name = "Pull", finishedAt = 9, startedAt = 1, exercises = listOf(SessionExercise(exerciseId = "row",
            sets = listOf(LoggedSet(reps = 8, partialReps = 3), LoggedSet(reps = 8)))))
        val text = DataCodec.encodeHistory(listOf(workout))
        assertEquals(listOf(workout), DataCodec.decodeHistory(text))
        val sets = JSONArray(text).getJSONObject(0).getJSONArray("exercises").getJSONObject(0).getJSONArray("sets")
        assertFalse("written only where there are some", (sets[1] as JSONObject).has("partialReps"))
    }

    @Test fun aDropMovesOneExerciseAndKeepsTheOneOnScreen() {
        val workout = Workout(name = "Pull", exercises = listOf("a", "b", "c", "d").map { SessionExercise(id = it, exerciseId = it) })
        fun Workout.order() = exercises.joinToString("") { it.id }
        val moved = workout.withExerciseMoved("a", 2)
        assertEquals("bcad", moved.order())
        assertEquals("a was on screen only for being first", "a", moved.currentExerciseId())
        assertEquals("dabc", workout.withExerciseMoved("d", 0).order())
        assertSame(workout, workout.withExerciseMoved("a", 0))
        assertSame(workout, workout.withExerciseMoved("a", 4))
        assertSame(workout, workout.withExerciseMoved("gone", 1))
    }
}
