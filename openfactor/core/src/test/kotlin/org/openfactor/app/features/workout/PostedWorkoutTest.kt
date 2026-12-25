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

    @Test fun aHeavierMyoComponentIsNotTheRecord() {
        val root = set(50.0, 12)
        val now = workout(sets("press", root, set(55.0, 4).copy(segmentOf = root.id)))
        val posted = now.posted(catalog, listOf(workout(sets("press", set(45.0, 8)), start = 1_000_000), now), false)
        assertEquals(true to Headline("50", "kg × 12"), posted.best!!.record to posted.best!!.headline)
        assertEquals("50 × 12", posted.exercises.single().best)
        assertEquals(listOf(45.0, 50.0), posted.best!!.climb)
    }

    @Test fun theTrophyStandsBesideTheSetThatEarnedIt() {
        val now = workout(sets("press", set(100.0, 3), set(90.0, 10)))
        val list = now.posted(catalog, listOf(workout(sets("press", set(100.0, 5)), start = 1_000_000), now), false).exercises.single()
        assertEquals("90 × 10" to true, list.best to list.record)
    }

    @Test fun aPictureNamesTheSameSetAsTheFinishedWorkout() {
        val now = workout(sets("press", set(100.0, 5), set(100.0, 6), set(100.0, 4)))
        val history = listOf(workout(sets("press", set(90.0, 5)), start = 1_000_000), now)
        val posted = now.posted(catalog, history, false)
        assertEquals("100 × 6", posted.exercises.single().best)
        assertEquals(Headline("100", "kg × 6"), posted.best!!.headline)
        assertEquals(100.0 to 6, personalRecords(now, history).foremost().value.let { it.weightKg to it.reps })
    }

    @Test fun withoutAnyHelpIsBetterThanWithTheLeast() {
        fun best(vararg help: Pair<Double, Int>) = workout(sets("dips", *help.map { (kg, reps) -> LoggedSet(assistanceKg = kg, reps = reps, completed = true) }.toTypedArray()))
            .posted(catalog, emptyList(), false).exercises.single().best
        assertEquals("6 reps", best(20.0 to 8, 0.0 to 6))
        assertEquals("−20 × 8", best(20.0 to 8, 30.0 to 12))
    }

    @Test fun aTotalHasTheDigitsOfTheRestOfThePicture() {
        val lifted = workout(sets("press", set(1250.0, 100)))
        val own = java.util.Locale.getDefault()
        fun figure(tag: String) = lifted.also { java.util.Locale.setDefault(java.util.Locale.forLanguageTag(tag)) }.posted(catalog, emptyList(), false).total.figure
        try {
            assertEquals("125.000", figure("de-DE"))
            assertEquals("125,000", figure("ar-EG-u-nu-arab"))
        } finally { java.util.Locale.setDefault(own) }
    }

    @Test fun withoutWeightsItCountsRepsAndThenTime() {
        val reps = workout(sets("dips", set(reps = 12), set(reps = 10))).posted(catalog, emptyList(), false)
        assertNull(reps.best)
        assertEquals(Headline("22", "reps"), reps.total)
        val timed = workout(sets("plank", LoggedSet(durationSeconds = 60.0, completed = true))).posted(catalog, emptyList(), false)
        assertEquals("nothing to count is not a zero", Headline("52", "minutes"), timed.total)
    }

    @Test fun theSetListNamesEveryExerciseOnceWithItsBest() {
        val run = Exercise("run", "Treadmill run", "Quads", "Machine", properties = mapOf("Metrics" to "Distance long, Duration"))
        val earlier = workout(sets("press", set(90.0, 5)), start = 1_000_000)
        val now = workout(
            sets("press", set(60.0, 5, warmup = true), set(100.0, 5), set(100.0, 6), set(95.0, 9)), sets("dips", set(reps = 12), set(reps = 10)),
            sets("press", set(80.0, 12)), sets("plank", LoggedSet(durationSeconds = 95.0, completed = true)),
            sets("run", LoggedSet(distanceMeters = 5000.0, durationSeconds = 1500.0, completed = true)), sets("row", set(30.0, 8, done = false)),
        )
        val list = now.posted(catalog + ("run" to run), listOf(earlier, now), false).exercises
        assertEquals(listOf("Bench Press" to "100 × 6", "Dips" to "12 reps", "Plank" to "1:35", "Treadmill Run" to "5 km"), list.map { it.name to it.best })
        assertEquals(listOf(true, false, false, false), list.map { it.record })
        val pounds = now.posted(catalog + ("run" to run), listOf(now), true, distanceImperial = true).exercises
        assertEquals("220.5 × 6", pounds.first().best)
        assertEquals("3.107 mi", pounds.last().best)
        assertEquals("−20 × 8", workout(sets("dips", LoggedSet(assistanceKg = 20.0, reps = 8, completed = true), LoggedSet(assistanceKg = 30.0, reps = 9, completed = true)))
            .posted(catalog, emptyList(), false).exercises.single().best)
    }

    @Test fun anExerciseThatWasOnlyWarmedUpWithWasDoneToo() {
        val list = workout(sets("press", set(60.0, 5, warmup = true)), sets("row", set(30.0, 8, done = false)), sets("dips", set(reps = 9))).posted(catalog, emptyList(), false).exercises
        assertEquals(listOf("Bench Press" to "60 × 5", "Dips" to "9 reps"), list.map { it.name to it.best })
    }

    @Test fun theMonthEndsWithThisWorkout() {
        val day = 86_400_000L
        val at = java.time.LocalDate.of(2026, 12, 16).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun on(days: Int, done: Boolean = true) = workout(sets("press", set(90.0, 5, done = done)), start = at + days * day)
        val now = on(0)
        val month = now.posted(catalog, listOf(on(-20), on(-3), on(-3).copy(id = "twice"), on(-1), on(-2, done = false), on(4), now), false).month
        assertEquals(PostedMonth(java.time.YearMonth.of(2026, 12), setOf(13, 15, 16), 16, 4), month)
    }
}
