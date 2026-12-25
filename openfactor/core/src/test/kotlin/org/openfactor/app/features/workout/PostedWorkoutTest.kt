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
        assertEquals("what was not finished is on no picture", listOf("Machine Row", "Plank"), posted.exercises.map { it.name })
        assertEquals(listOf(PostedSet(8, 0, 27.5, "27.5×8"), PostedSet(8, 3, 27.5, "27.5×8+3")), posted.exercises[0].sets)
        assertEquals(listOf(PostedSet(null, 0, null, "1:00")), posted.exercises[1].sets)
        assertEquals("a plank weighs nothing anybody knows", listOf(440.0, null), posted.exercises.map { it.volumeKg })
        assertEquals(listOf("440", "1:00"), posted.exercises.map { it.sum })
        assertEquals(16, posted.reps)
        assertFalse(posted.toString().contains("private"))
    }

    @Test fun aNewRecordIsWorthMoreThanAHeavierSetThatIsNone() {
        val earlier = (1L..3).map { workout(sets("row", set(20.0 + it, 8)), sets("press", set(100.0, 5)), start = it * 1_000_000) }
        val now = workout(sets("press", set(100.0, 5)), sets("row", set(27.5, 8), set(27.5, 10)))
        val best = now.posted(catalog, earlier + now, false).best!!
        assertEquals("Machine Row", best.exercise)
        assertTrue(best.record)
        assertEquals(Headline("27.5", "kg/side × 10"), best.headline)
        assertEquals("it starts with today", listOf("27.5", "23", "22", "21"), best.steps)
        assertEquals("the slope ends with today", listOf(21.0, 22.0, 23.0, 27.5), best.climb)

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
        assertEquals("one set made the record", 1, posted.exercises.single().sets.count { it.record })
        assertEquals("50" to 12, posted.exercises.single().run { heaviest to sets.single { it.record }.reps })
        assertEquals(listOf("50", "45"), posted.best!!.steps)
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

    @Test fun aPictureCountsSetsAsTheFinishedWorkoutDoes() {
        val left = set(20.0, 8).copy(id = "l", side = SetSide.LEFT)
        val both = workout(sets("row", set(10.0, 5, warmup = true), left, left.copy(id = "r", side = SetSide.RIGHT, pairId = "l")))
        assertEquals(2, both.completedSets())
        assertEquals(2, both.posted(catalog, emptyList(), false).sets)
    }

    @Test fun theTotalStandsOnWhatWasLoggedInItsOrder() {
        val posted = workout(sets("press", set(60.0, 5)), sets("dips", set(reps = 9, partials = 2)), sets("press", set(60.0, 4)), sets("row", set(10.0, 12, warmup = true))).posted(catalog, emptyList(), false)
        assertEquals("one that was done twice is there twice, and a warm-up is not", listOf(listOf(PostedSet(5)), listOf(PostedSet(9, 2)), listOf(PostedSet(4))), posted.columns)
        assertEquals(listOf(2, 1, 1), posted.exercises.map { it.sets.size })
    }

    @Test fun nothingIsDrawnForASetOfNoReps() {
        val one = workout(sets("press", set(100.0, 0), set(60.0, 5), set(60.0, 0, 2))).posted(catalog, emptyList(), false).exercises.single()
        assertEquals(listOf(5, 2), one.sets.map { it.all })
        assertEquals(60.0, one.heaviestKg!!, 0.0)
    }

    @Test fun aWayUpIsStepsAndEndsAtTheTop() {
        assertEquals("the same weight again is no step", listOf(120.0, 110.0, 100.0), listOf(100.0, 100.0, 110.0, 110.0, 120.0).steps())
        assertEquals("a bad day between is part of it", listOf(120.0, 105.0, 110.0), listOf(110.0, 105.0, 120.0).steps())
        assertEquals("it was heavier before", emptyList<Double>(), listOf(100.0, 130.0, 120.0).steps())
        assertEquals("back at the best is not above it", emptyList<Double>(), listOf(130.0, 100.0, 130.0).steps())
        assertEquals("one weight leads nowhere", emptyList<Double>(), listOf(100.0, 100.0).steps())
        assertEquals(List(9) { 50.0 - it }, List(20) { 31.0 + it }.steps())
        assertEquals("heavier long ago, before the steps that fit", emptyList<Double>(), (listOf(200.0) + List(12) { 100.0 + it }).steps())
    }

    @Test fun setsAreSaidAsShortAsTheyFitOnAReceipt() {
        val run = Exercise("run", "Treadmill run", "Quads", "Machine", properties = mapOf("Metrics" to "Distance long, Duration"))
        val list = workout(sets("press", set(100.0, 5), set(102.5, 1)), sets("dips", set(reps = 12), set(reps = 8, partials = 3), LoggedSet(assistanceKg = 20.0, reps = 6, completed = true)),
            sets("run", LoggedSet(distanceMeters = 5000.0, durationSeconds = 1500.0, completed = true))).posted(catalog + ("run" to run), emptyList(), false).exercises
        assertEquals(listOf(listOf("100×5", "102.5×1"), listOf("12", "8+3", "−20×6"), listOf("5 km")), list.map { one -> one.sets.map { it.said } })
        assertEquals("weight, or reps, or the best of it", listOf("603", "26 reps", "5 km"), list.map { it.sum })
    }

    @Test fun aDayWithoutAWeightIsNotALightOne() {
        val now = workout(sets("dips", set(reps = 12)))
        val day = java.time.Instant.ofEpochMilli(now.startedAt).atZone(java.time.ZoneId.systemDefault()).dayOfMonth
        assertEquals(mapOf(day to null), now.posted(catalog, listOf(now), false).month.days)
    }

    @Test fun theMonthEndsWithThisWorkout() {
        val day = 86_400_000L
        val at = java.time.LocalDate.of(2026, 12, 16).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun on(days: Int, done: Boolean = true) = workout(sets("press", set(90.0, 5, done = done)), start = at + days * day)
        val now = on(0)
        val month = now.posted(catalog, listOf(on(-20), on(-3), on(-3).copy(id = "twice"), on(-1), on(-2, done = false), on(4), now), false).month
        assertEquals(PostedMonth(java.time.YearMonth.of(2026, 12), mapOf(13 to 1.0, 15 to .5, 16 to .5), 16, 4), month)
    }
}
