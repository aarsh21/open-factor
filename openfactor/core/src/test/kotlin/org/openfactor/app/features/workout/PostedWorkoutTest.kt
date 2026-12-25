package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class PostedWorkoutTest {
    private val row = Exercise("row", "Machine row", "Back", "Machine", properties = mapOf("Metrics" to "Weight per side, Reps per side"))
    private val press = Exercise("press", "Bench press", "Chest", "Barbell", properties = mapOf("Metrics" to "Weight, Reps"))
    private val dips = Exercise("dips", "Dips", "Chest", "None", properties = mapOf("Metrics" to "Reps"))
    private val plank = Exercise("plank", "Plank", "Abs", "None", properties = mapOf("Metrics" to "Duration"))
    private val catalog = listOf(row, press, dips, plank).associateBy { it.id }
    private fun workout(vararg entries: SessionExercise, start: Long = 100_000_000) =
        Workout(name = "Pull", startedAt = start, finishedAt = start + 52 * 60_000, exercises = entries.toList(), notes = "private")
    private fun sets(exercise: String, vararg sets: LoggedSet) = SessionExercise(exerciseId = exercise, sets = sets.toList(), notes = "private")
    private fun set(weight: Double? = null, reps: Int? = null, partials: Int? = null, done: Boolean = true, warmup: Boolean = false) =
        LoggedSet(weightKg = weight, reps = reps, partialReps = partials, completed = done, warmup = warmup)

    @Test fun aPictureShowsWhatWasLoggedAndNothingElse() {
        val posted = workout(
            sets("row", set(20.0, 5, warmup = true), set(27.5, 8), set(27.5, 8, 3), set(30.0, 8, done = false)),
            sets("plank", LoggedSet(durationSeconds = 60.0, completed = true)), sets("dips", set(reps = 5, done = false)),
        ).posted(catalog, emptyList(), false)
        assertEquals(Headline("440", "kg lifted"), posted.total)
        assertEquals(Headline("27.5", "kg/side × 8"), posted.best!!.headline)
        assertEquals(listOf(listOf(RepColumn(8), RepColumn(8, 3)), listOf(RepColumn(null))), posted.columns)
        assertFalse(posted.toString().contains("private"))
    }

    @Test fun aNewRecordIsWorthMoreThanAHeavierSetThatIsNone() {
        val earlier = (1L..3).map { workout(sets("row", set(20.0 + it, 8)), sets("press", set(100.0, 5)), start = it * 1_000_000) }
        val now = workout(sets("press", set(100.0, 5)), sets("row", set(27.5, 8), set(27.5, 10)))
        val best = now.posted(catalog, earlier + now, false).best!!
        assertEquals("Machine Row", best.exercise)
        assertTrue(best.record)
        assertEquals(Headline("27.5", "kg/side × 10"), best.headline)
        assertEquals("it ends with today", listOf(21.0, 22.0, 23.0, 27.5), best.climb)

        val first = now.posted(catalog, listOf(now), false).best!!
        assertFalse("a first time is not a record", first.record)
        assertEquals("Bench Press", first.exercise)
        assertEquals(Headline("220.5", "lb × 5"), now.posted(catalog, listOf(now), true).best!!.headline)
    }

    @Test fun withoutWeightsItCountsRepsAndThenTime() {
        val reps = workout(sets("dips", set(reps = 12), set(reps = 10))).posted(catalog, emptyList(), false)
        assertNull(reps.best)
        assertEquals(Headline("22", "reps"), reps.total)
        val timed = workout(sets("plank", LoggedSet(durationSeconds = 60.0, completed = true))).posted(catalog, emptyList(), false)
        assertEquals("nothing to count is not a zero", Headline("52", "minutes"), timed.total)
    }
}
