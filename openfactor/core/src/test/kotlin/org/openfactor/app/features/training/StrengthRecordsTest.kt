package org.openfactor.app

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class StrengthRecordsTest {
    private val day = 86_400_000L
    private fun set(weight: Double?, reps: Int?, completed: Boolean = true, warmup: Boolean = false, max: Int? = null, side: SetSide? = null, segmentOf: String? = null) =
        LoggedSet(weightKg = weight, reps = reps, completed = completed, warmup = warmup, targetRepsMax = max, side = side, segmentOf = segmentOf)
    private fun workout(id: String, dayIndex: Int, vararg entries: Pair<String, List<LoggedSet>>) = Workout(
        id = id, name = id, startedAt = 1_700_000_000_000L + dayIndex * day, finishedAt = 1_700_000_000_000L + dayIndex * day + 3_600_000,
        exercises = entries.map { (exercise, sets) -> SessionExercise(exerciseId = exercise, sets = sets) },
    )

    @Test fun epleyEstimateIsBoundedAndSinglesAreExact() {
        assertEquals(100.0, estimatedOneRepMaxKg(100.0, 1)!!, 1e-9)
        assertEquals(100.0 * (1 + 5 / 30.0), estimatedOneRepMaxKg(100.0, 5)!!, 1e-9)
        assertNotNull(estimatedOneRepMaxKg(50.0, ESTIMATE_MAX_REPS))
        assertNull(estimatedOneRepMaxKg(50.0, ESTIMATE_MAX_REPS + 1))
        assertNull(estimatedOneRepMaxKg(0.0, 5))
        assertNull(estimatedOneRepMaxKg(-10.0, 5))
        assertNull(estimatedOneRepMaxKg(Double.NaN, 5))
        assertNull(estimatedOneRepMaxKg(100.0, 0))
        assertNull(estimatedOneRepMaxKg(null, 5))
    }

    @Test fun onlyCompletedLoadedWorkingTopLevelSetsCount() {
        assertTrue(set(60.0, 5).countsForStrength())
        assertFalse(set(60.0, 5, completed = false).countsForStrength())
        assertFalse(set(60.0, 5, warmup = true).countsForStrength())
        assertFalse(set(60.0, 5, segmentOf = "root").countsForStrength())
        assertFalse(set(null, 5).countsForStrength())
        assertFalse(set(0.0, 5).countsForStrength())
        assertFalse(set(60.0, null).countsForStrength())
    }

    @Test fun recordsTrackEachTypeIndependentlyAndKeepEarliestTie() {
        val history = listOf(
            workout("a", 0, "bench" to listOf(set(100.0, 5), set(110.0, 1))),
            workout("b", 2, "bench" to listOf(set(80.0, 12), set(110.0, 1))),
            workout("c", 4, "squat" to listOf(set(200.0, 5))),
        )
        val records = exerciseRecords(history, "bench")
        assertEquals(100.0 * (1 + 5 / 30.0), records.estimatedOneRepMax!!.valueKg, 1e-9)
        assertEquals("a", records.estimatedOneRepMax!!.workoutId)
        assertEquals(110.0, records.heaviestWeight!!.valueKg, 1e-9)
        assertEquals("a", records.heaviestWeight!!.workoutId) // tie keeps the earlier one
        assertEquals(960.0, records.bestSetVolume!!.valueKg, 1e-9)
        assertEquals("b", records.bestSetVolume!!.workoutId)
        assertTrue(exerciseRecords(history, "deadlift").isEmpty)
    }

    @Test fun personalRecordsCompareOnlyWithEarlierHistoryAndSkipFirstSessions() {
        val old = workout("old", 0, "bench" to listOf(set(100.0, 5)))
        val later = workout("later", 10, "bench" to listOf(set(150.0, 5)))
        val current = workout("now", 5,
            "bench" to listOf(set(102.5, 5), set(100.0, 3), set(200.0, 5, warmup = true)),
            "row" to listOf(set(70.0, 8)),
        )
        val prs = personalRecords(current, listOf(old, later, current))
        // A later workout never hides a record; the new exercise and the warmup produce nothing.
        assertEquals(setOf(StrengthRecordType.ESTIMATED_ONE_REP_MAX, StrengthRecordType.HEAVIEST_WEIGHT, StrengthRecordType.BEST_SET_VOLUME), prs.map { it.type }.toSet())
        assertTrue(prs.all { it.exerciseId == "bench" })
        val heaviest = prs.single { it.type == StrengthRecordType.HEAVIEST_WEIGHT }
        assertEquals(102.5, heaviest.value.valueKg, 1e-9)
        assertEquals(100.0, heaviest.previous.valueKg, 1e-9)
        assertTrue(personalRecords(old, listOf(old)).isEmpty())
    }

    @Test fun equallingARecordIsNotANewRecord() {
        val old = workout("old", 0, "bench" to listOf(set(100.0, 5)))
        val same = workout("same", 1, "bench" to listOf(set(100.0, 5)))
        assertTrue(personalRecords(same, listOf(old)).isEmpty())
    }

    @Test fun progressHasOnePointPerWorkoutInDateOrder() {
        val history = listOf(
            workout("b", 3, "bench" to listOf(set(90.0, 3), set(80.0, 15))),
            workout("a", 0, "bench" to listOf(set(60.0, 20))),
            workout("x", 1, "bench" to listOf(set(60.0, 5, completed = false))),
        )
        val points = strengthProgress(history, "bench")
        assertEquals(listOf("a", "b"), points.map { it.workoutId })
        assertNull(points[0].estimatedOneRepMaxKg) // 20 reps is past the estimate range
        assertEquals(60.0, points[0].heaviestWeightKg, 1e-9)
        assertEquals(90.0 * (1 + 3 / 30.0), points[1].estimatedOneRepMaxKg!!, 1e-9)
        assertEquals(LocalDate.ofInstant(java.time.Instant.ofEpochMilli(history[0].startedAt), ZoneId.systemDefault()), points[1].date)
    }

    @Test fun previousPerformanceUsesTheNewestOtherWorkoutWithCompletedSets() {
        val older = workout("older", 0, "bench" to listOf(set(80.0, 8)))
        val newer = workout("newer", 2, "bench" to listOf(set(85.0, 8), set(90.0, 6, completed = false)))
        val skipped = workout("empty", 3, "bench" to listOf(set(95.0, 5, completed = false)))
        val active = workout("active", 4, "bench" to listOf(set(100.0, 5)))
        val previous = previousPerformance(listOf(older, newer, skipped, active), "bench", excludeWorkoutId = "active")
        assertEquals(listOf(85.0), previous.map { it.weightKg })
        assertTrue(previousPerformance(listOf(older), "squat").isEmpty())
    }

    @Test fun previousValuesPairByKindSideAndPosition() {
        val previous = listOf(
            set(40.0, 10, warmup = true),
            set(100.0, 5), set(100.0, 4),
            set(30.0, 10, side = SetSide.LEFT), set(30.0, 9, side = SetSide.RIGHT),
        )
        val warm = set(null, null, completed = false, warmup = true)
        val first = set(null, null, completed = false)
        val myo = set(null, null, completed = false, segmentOf = first.id)
        val second = set(null, null, completed = false)
        val third = set(null, null, completed = false)
        val left = set(null, null, completed = false, side = SetSide.LEFT)
        val right = set(null, null, completed = false, side = SetSide.RIGHT)
        val entry = SessionExercise(exerciseId = "bench", sets = listOf(warm, first, myo, second, third, left, right))
        val paired = entry.previousValues(previous)
        assertEquals(40.0, paired[warm.id]!!.weightKg)
        assertEquals(5, paired[first.id]!!.reps)
        assertEquals(4, paired[second.id]!!.reps)
        assertNull(paired[third.id])
        assertNull(paired[myo.id])
        assertEquals(10, paired[left.id]!!.reps)
        assertEquals(9, paired[right.id]!!.reps)
        assertTrue(entry.previousValues(emptyList()).isEmpty())
    }

    @Test fun readyForMoreLoadNeedsEveryWorkingSetAtItsRangeTop() {
        assertTrue(readyForMoreLoad(listOf(set(40.0, 3, warmup = true), set(100.0, 10, max = 10), set(100.0, 11, max = 10))))
        assertFalse(readyForMoreLoad(listOf(set(100.0, 10, max = 10), set(100.0, 9, max = 10))))
        assertFalse(readyForMoreLoad(listOf(set(100.0, 10)))) // no range, no cue
        assertFalse(readyForMoreLoad(listOf(set(null, 12, max = 10)))) // bodyweight only
        assertFalse(readyForMoreLoad(emptyList()))
    }

    @Test fun recordTiesKeepTheEarliestRegardlessOfInputOrder() {
        val early = workout("early", 0, "bench" to listOf(set(100.0, 5)))
        val late = workout("late", 3, "bench" to listOf(set(100.0, 5)))
        assertEquals("early", exerciseRecords(listOf(late, early), "bench").heaviestWeight!!.workoutId)
        assertEquals("early", exerciseRecords(listOf(early, late, early), "bench").heaviestWeight!!.workoutId)
        val both = exerciseRecords(listOf(early), setOf("bench", "squat"))
        assertEquals(setOf("bench"), both.keys)
    }

    @Test fun previousPerformancePairsRepeatedEntriesByOccurrence() {
        val last = workout("last", 1, "bench" to listOf(set(100.0, 5)), "row" to listOf(set(60.0, 8)), "bench" to listOf(set(80.0, 10)))
        assertEquals(listOf(100.0), previousPerformance(listOf(last), "bench", occurrence = 0).map { it.weightKg })
        assertEquals(listOf(80.0), previousPerformance(listOf(last), "bench", occurrence = 1).map { it.weightKg })
        // More entries today than last time: the extra entry falls back to the first.
        assertEquals(listOf(100.0), previousPerformance(listOf(last), "bench", occurrence = 2).map { it.weightKg })
        assertEquals(2, previousEntries(listOf(last), "bench").size)
    }

    @Test fun previousValuesFallBackAcrossSidedness() {
        val unsided = listOf(set(100.0, 5), set(100.0, 4))
        val left = set(null, null, completed = false, side = SetSide.LEFT)
        val right = set(null, null, completed = false, side = SetSide.RIGHT)
        val split = SessionExercise(exerciseId = "lunge", sets = listOf(left, right))
        val paired = split.previousValues(unsided)
        assertEquals(5, paired[left.id]!!.reps)
        assertEquals(5, paired[right.id]!!.reps)
        val sidedBefore = listOf(set(30.0, 10, side = SetSide.LEFT), set(30.0, 9, side = SetSide.RIGHT))
        val plain = set(null, null, completed = false)
        assertEquals(10, SessionExercise(exerciseId = "lunge", sets = listOf(plain)).previousValues(sidedBefore)[plain.id]!!.reps)
    }

    @Test fun moreLoadCueHidesOnceHeavierOrLogged() {
        val previous = listOf(set(100.0, 10, max = 10))
        val blank = set(null, null, completed = false)
        val entry = SessionExercise(exerciseId = "bench", sets = listOf(blank))
        assertTrue(entry.showsMoreLoadCue(previous, entry.previousValues(previous)))
        val same = entry.copy(sets = listOf(blank.copy(weightKg = 100.0)))
        assertTrue(same.showsMoreLoadCue(previous, same.previousValues(previous)))
        val heavier = entry.copy(sets = listOf(blank.copy(weightKg = 102.5)))
        assertFalse(heavier.showsMoreLoadCue(previous, heavier.previousValues(previous)))
        val logged = entry.copy(sets = listOf(set(100.0, 10)))
        assertFalse(logged.showsMoreLoadCue(previous, logged.previousValues(previous)))
        assertFalse(entry.showsMoreLoadCue(listOf(set(100.0, 9, max = 10)), emptyMap()))
    }
}
