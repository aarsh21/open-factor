package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class PastWorkoutEditTest {
    private val exercise = Exercise("press", "Press", "Chest", "Barbell")
    private val start = LocalDate.of(2026, 1, 10).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val saved = Workout(id = "saved", name = "Upper", startedAt = start, finishedAt = start + 120000,
        programId = "program", programDayId = "day", programCycle = 2,
        exercises = listOf(SessionExercise(id = "entry", exerciseId = "press",
            sets = listOf(LoggedSet(id = "set", weightKg = 40.0, reps = 8, completed = true)))))

    @Test fun editsAreIsolatedDurableAndCommitRecalculatesFromActuals() {
        val active = saved.copy(id = "active", finishedAt = null)
        val initial = AppData(active = active, history = listOf(saved))
        val opened = initial.beginPastWorkoutEdit(saved.id)
        val changed = saved.copy(name = "Corrected", exercises = saved.exercises.map { e ->
            e.copy(sets = e.sets.map { it.copy(weightKg = 42.5, reps = 9, rir = 2) })
        })
        val editing = opened.copy(pastWorkoutEdit = opened.pastWorkoutEdit!!.copy(edited = changed))
        val restored = DataCodec.decode(DataCodec.encode(editing))
        assertEquals(saved, restored.history.single())
        assertEquals(active, restored.active)
        val committed = restored.commitPastWorkoutEdit(listOf(exercise))
        assertNull(committed.pastWorkoutEdit)
        assertEquals(changed, committed.history.single())
        assertEquals(382.5, committed.history.single().volumeKg(), .001)
        assertEquals(saved.id, committed.history.single().id)
        assertEquals(active, committed.active)
    }

    @Test fun conflictsInvalidActualsAndChangedIdentityCannotOverwriteSavedHistory() {
        val opened = AppData(history = listOf(saved)).beginPastWorkoutEdit(saved.id)
        val conflict = opened.copy(history = listOf(saved.copy(notes = "Newer")))
        assertThrows(IllegalArgumentException::class.java) { conflict.commitPastWorkoutEdit(listOf(exercise)) }
        val bad = saved.copy(exercises = saved.exercises.map { e -> e.copy(sets = e.sets.map { it.copy(reps = null) }) })
        assertThrows(IllegalArgumentException::class.java) { opened.copy(pastWorkoutEdit = PastWorkoutEdit(saved, bad)).commitPastWorkoutEdit(listOf(exercise)) }
        assertThrows(IllegalArgumentException::class.java) { opened.copy(pastWorkoutEdit = PastWorkoutEdit(saved, saved.copy(id = "other"))).commitPastWorkoutEdit(listOf(exercise)) }
        assertEquals(saved, opened.history.single())
    }

    @Test fun dateCorrectionPreservesElapsedDurationAndOldBackupsNeedNoDraft() {
        val next = saved.onDate(LocalDate.of(2026, 1, 11), ZoneOffset.UTC)
        assertEquals(saved.elapsedSeconds(saved.finishedAt!!), next.elapsedSeconds(next.finishedAt!!))
        assertEquals(saved.programId, next.programId)
        assertNull(DataCodec.decode(DataCodec.encode(AppData(history = listOf(saved)))).pastWorkoutEdit)
        assertEquals(LocalDate.of(2026, 1, 11), java.time.Instant.ofEpochMilli(next.startedAt).atZone(ZoneOffset.UTC).toLocalDate())
    }

    /** Every field filled in: what the page has no place for has to come out as it went in. */
    @Test fun oneCorrectedWeightLeavesEverythingElseAsItWas() {
        val full = LoggedSet(id = "left", weightKg = 40.5, reps = 8, rir = 1, completed = true, targetRepsMin = 6, targetRepsMax = 10, targetRir = 2,
            kind = SetKind.MYO, side = SetSide.LEFT, partialReps = 3)
        val sets = listOf(full, full.copy(id = "right", side = SetSide.RIGHT, pairId = "left"),
            full.copy(id = "more", segmentOf = "left", rir = null), full.copy(id = "more-right", side = SetSide.RIGHT, pairId = "more", segmentOf = "left"),
            LoggedSet(id = "timed", weightKg = 10.0, reps = 5, durationSeconds = 32.5, distanceMeters = 12.0, assistanceKg = 4.0, completed = true),
            LoggedSet(id = "planned", targetRepsMin = 6))
        val whole = saved.copy(notes = "Kept", routineId = "routine", gymId = "gym", pausedDurationMs = 4_000, exercises = listOf(
            SessionExercise(id = "entry", exerciseId = "press", sets = sets, notes = "Slow", restSeconds = 90, supersetId = "pair",
                reviewedEffortSetIds = setOf("left"), lastNoteDismissed = true, exerciseName = "Press"),
            SessionExercise(id = "gone", exerciseId = "not-in-the-catalog", sets = listOf(LoggedSet(id = "lone", reps = 12, completed = true)), exerciseName = "Sled", supersetId = "pair",
                fallbackMetrics = listOf(SetMetric.REPS)),
        ))
        val edit = PastWorkoutEdit(whole)
        val metrics = edit.metrics(whole.exercises[0], exercise)
        fun Workout.corrected() = copy(exercises = exercises.map { entry -> entry.copy(sets = entry.sets.map {
            if (it.id == "right") it.withCorrected(SetMetric.WEIGHT, "42.5", metrics, pounds = false) else it
        }) })
        val restored = DataCodec.decode(DataCodec.encode(AppData(history = listOf(whole), pastWorkoutEdit = edit.copy(edited = whole.corrected()))))
        val after = restored.commitPastWorkoutEdit(listOf(exercise)).history.single()
        assertEquals(42.5, after.exercises[0].sets[1].weightKg!!, .0)
        assertEquals(DataCodec.decode(DataCodec.encode(AppData(history = listOf(whole)))).history.single(),
            after.copy(exercises = after.exercises.map { entry -> entry.copy(sets = entry.sets.map { if (it.id == "right") it.copy(weightKg = 40.5) else it }) }))
        // An exercise nobody here has heard of keeps the columns it came with.
        assertEquals(listOf(SetMetric.REPS), edit.metrics(whole.exercises[1], null))
    }

    @Test fun theFirstWrongValueIsTheTopmostAndNeverOneThatIsOnlyUnfinished() {
        val catalog = mapOf(exercise.id to exercise)
        fun edit(vararg sets: LoggedSet) = PastWorkoutEdit(saved, saved.copy(exercises = listOf(saved.exercises.single().copy(sets = sets.toList()))))
        val good = LoggedSet(id = "good", weightKg = 40.0, reps = 8, completed = true)
        assertNull(edit(good).firstWrongValue(catalog))
        // A set that was not done owes nobody a number.
        assertNull(edit(good, LoggedSet(id = "planned")).firstWrongValue(catalog))
        assertEquals(EditedValue("entry", "bad", SetMetric.REPS), edit(good, good.copy(id = "bad", reps = null), good.copy(id = "worse", weightKg = null)).firstWrongValue(catalog))
        val typed = EditedValue("entry", "good", SetMetric.WEIGHT)
        assertEquals(typed, edit(good).firstWrongValue(catalog, setOf(typed)))
        // What was typed into a set that is gone keeps nobody from saving.
        assertNull(edit(good).firstWrongValue(catalog, setOf(typed.copy(setId = "removed"))))
    }

    @Test fun aSetFilledInAfterwardsWasDoneButErasingANumberNeverUndoesOne() {
        val metrics = listOf(SetMetric.WEIGHT, SetMetric.REPS)
        val half = LoggedSet().withCorrected(SetMetric.WEIGHT, "40", metrics, pounds = false, unfilled = true)
        assertFalse(half.completed)
        val whole = half.withCorrected(SetMetric.REPS, "8+3", metrics, pounds = false, unfilled = true)
        assertTrue(whole.completed)
        assertEquals(8 to 3, whole.reps to whole.partialReps)
        val erased = whole.withCorrected(SetMetric.REPS, "", metrics, pounds = false)
        assertTrue(erased.completed)
        assertNull(erased.reps)
    }

    @Test fun aForgottenSetWasDoneWhenItsNumbersAreKnown() {
        val metrics = listOf(SetMetric.WEIGHT, SetMetric.REPS)
        val added = saved.exercises.single().withForgottenSet(metrics).sets
        assertEquals(2, added.size)
        assertEquals(Triple(40.0, 8, true), added.last().let { Triple(it.weightKg, it.reps, it.completed) })
        assertFalse(SessionExercise(exerciseId = "press", sets = emptyList()).withForgottenSet(metrics).sets.single().completed)
        // A set nobody did stays that way when another is added.
        assertFalse(saved.exercises.single().copy(sets = listOf(LoggedSet(id = "planned", weightKg = 40.0, reps = 8))).withForgottenSet(metrics).sets.first().completed)
    }

    @Test fun partialsWithoutFullRepsAreShownNotHidden() {
        assertEquals("7+3", SetMetric.REPS.shown(LoggedSet(reps = 7, partialReps = 3), false))
        assertEquals("+3", SetMetric.REPS.shown(LoggedSet(partialReps = 3), false))
        assertEquals("", SetMetric.REPS.shown(LoggedSet(), false))
        assertEquals("", SetMetric.WEIGHT.shown(LoggedSet(partialReps = 3), false))
    }

    @Test fun effortComparesTheSetsOfOneExerciseAndLeavesOutWhatIsUnknown() {
        fun efforts(vararg sets: LoggedSet) = SessionExercise(exerciseId = "press", sets = sets.toList()).efforts()
        assertEquals(listOf(.5f, 1f, null), efforts(LoggedSet(weightKg = 50.0, reps = 5, completed = true), LoggedSet(weightKg = 50.0, reps = 10, completed = true),
            LoggedSet(weightKg = 90.0, reps = 10)))
        assertEquals(listOf(1f, null), efforts(LoggedSet(weightKg = 50.0, reps = 5, completed = true), LoggedSet(reps = 10, completed = true)))
        assertEquals(listOf(.5f, 1f), efforts(LoggedSet(reps = 5, completed = true), LoggedSet(reps = 10, completed = true)))
        assertEquals(listOf(1f, .5f), efforts(LoggedSet(durationSeconds = 60.0, completed = true), LoggedSet(durationSeconds = 30.0, completed = true)))
        assertEquals(listOf<Float?>(null), efforts(LoggedSet(completed = true)))
        assertEquals(emptyList<Float?>(), efforts())
    }

    @Test fun aSetSomebodySaidWasNotDoneStaysThatWayWhenItsNumbersAreCorrected() {
        val metrics = listOf(SetMetric.WEIGHT, SetMetric.REPS)
        val skipped = LoggedSet(weightKg = 60.0, reps = 8)
        val corrected = skipped.withCorrected(SetMetric.WEIGHT, "", metrics, pounds = false).withCorrected(SetMetric.WEIGHT, "62.5", metrics, pounds = false)
        assertEquals(skipped.copy(weightKg = 62.5), corrected)
    }

    @Test fun typingWhatWasSavedIsWhatWasSaved() {
        val metrics = listOf(SetMetric.WEIGHT, SetMetric.REPS)
        val before = LoggedSet(id = "set", weightKg = 100.0, reps = 5, completed = true)
        val read = SetMetric.WEIGHT.shown(before, pounds = true)
        val back = before.withCorrected(SetMetric.WEIGHT, "225", metrics, pounds = true, saved = before).withCorrected(SetMetric.WEIGHT, read, metrics, pounds = true, saved = before)
        assertEquals(before, back)
        assertEquals(before, before.copy(weightKg = null).withCorrected(SetMetric.WEIGHT, read.replace('.', ','), metrics, pounds = true, saved = before))
        val partials = before.copy(reps = null, partialReps = 3)
        assertEquals(partials, partials.withCorrected(SetMetric.REPS, "8", metrics, false, saved = partials).withCorrected(SetMetric.REPS, "+3", metrics, false, saved = partials))
    }

    @Test fun failureChosenByMistakeGivesTheRatingBack() {
        val rated = SessionExercise(exerciseId = "press", sets = listOf(LoggedSet(id = "rated", weightKg = 40.0, reps = 8, rir = 2, completed = true), LoggedSet(id = "not", weightKg = 40.0, reps = 8, completed = true)))
        for (id in listOf("rated", "not")) {
            val failed = rated.withCorrectedKind(id, SetKind.FAILURE, false, rated)
            assertEquals(0, failed.sets.first { it.id == id }.rir)
            assertEquals(rated, failed.withCorrectedKind(id, SetKind.STANDARD, false, rated))
        }
        // A rating given in this edit comes before the saved one.
        val now = rated.withCorrectedKind("rated", SetKind.FAILURE, false, rated)
        assertEquals(3, now.withCorrectedKind("rated", SetKind.STANDARD, false, rated, mapOf("rated" to 3)).sets.first().rir)
        assertNull(now.withCorrectedKind("rated", SetKind.STANDARD, false, rated, mapOf("rated" to null)).sets.first().rir)
        // One that was saved as taken to failure keeps its zero.
        val saved = rated.withSetKind("rated", SetKind.FAILURE)
        assertEquals(0, saved.withCorrectedKind("rated", SetKind.STANDARD, false, saved).sets.first().rir)
    }
}
