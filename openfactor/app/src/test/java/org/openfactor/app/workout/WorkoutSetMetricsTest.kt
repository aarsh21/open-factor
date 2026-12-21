package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class WorkoutSetMetricsTest {

    @Test
    fun setKindsSurviveBackupAndLegacyRowsRemainStandard() {
        val sets = SetKind.entries.map { LoggedSet(kind = it, weightKg = 23.0, reps = 7) } + LoggedSet(warmup = true)
        val workout = Workout(name = "Kinds", exercises = listOf(SessionExercise(exerciseId = "row", sets = sets)))
        val data = AppData(active = workout, history = listOf(workout.copy(id = "history")))
        assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
        val legacy = DataCodec.encode(data).replace(Regex(",?\\s*\"kind\"\\s*:\\s*\"[A-Z]+\"\\s*,?")) { match ->
            if (match.value.startsWith(",") && match.value.endsWith(",")) "," else ""
        }
        assertTrue(DataCodec.decode(legacy).active!!.exercises.single().sets.all { it.kind == SetKind.STANDARD })
        assertTrue(DataCodec.decode(legacy).active!!.exercises.single().sets.last().warmup)
        assertThrows(IllegalArgumentException::class.java) {
            DataCodec.decode(DataCodec.encode(data).replace("\"MYO\"", "\"UNKNOWN\""))
        }
    }

    @Test
    fun distanceUnitsConvertMilesAndYardsWithoutChangingOtherActuals() {
        assertEquals(2414.016, SetMetric.DISTANCE_LONG.parse("1.5", false, true)!!, 0.000001)
        assertEquals(1500.0, SetMetric.DISTANCE_LONG.parse("1.5", true, false)!!, 0.0)
        assertEquals(22.86, SetMetric.DISTANCE_SHORT.parse("25", true, true)!!, 0.000001)
        assertEquals(22.86, SetMetric.DISTANCE_PER_SIDE.parse("25", false, true)!!, 0.000001)
        val set = LoggedSet(distanceMeters = 2414.016, durationSeconds = 73.0, weightKg = 31.0)
        assertEquals("1.5 mi · 73 Seconds", set.describe(listOf(SetMetric.DISTANCE_LONG, SetMetric.DURATION), false, true))
        assertEquals("2.414", SetMetric.DISTANCE_LONG.display(set, false, false))
        assertEquals("31", SetMetric.WEIGHT.display(set, false, true))
        assertEquals("73", SetMetric.DURATION.display(set, true, true))
        assertEquals("yd / side", SetMetric.DISTANCE_PER_SIDE.label(false, true))
        assertNull(SetMetric.DISTANCE_SHORT.parse("0", false, true))
    }

    @Test
    fun newSessionRowsHaveNoPerformedValuesAndDoNotCopyTargetsIntoActuals() {
        val entry = SessionExercise(exerciseId = "chin-up")
        assertEquals(1, entry.sets.size)
        assertNull(entry.sets.single().reps)
        assertNull(entry.sets.single().weightKg)
        val program = TrainingProgram(name = "Plan", cycleCount = 1, days = listOf(
            ProgramDay(id = "day", exercises = listOf(PlannedExercise(
                exerciseId = "press", cycles = listOf(CycleTarget(sets = listOf(SetTarget(repsMin = 7, repsMax = 11)))),
            ))),
        ))
        val set = program.toWorkout("day", 0, 1000)!!.exercises.single().sets.single()
        assertNull(set.reps)
        assertEquals(7, set.targetRepsMin)
        assertEquals(11, set.targetRepsMax)
    }

    @Test
    fun metricActualsRemainDistinctAndBlankAcrossActiveHistoryAndDraftBackups() {
        val rows = listOf(
            LoggedSet(),
            LoggedSet(reps = 13, completed = true),
            LoggedSet(weightKg = 0.0, reps = 7, completed = true),
            LoggedSet(assistanceKg = 17.25, reps = 9, completed = true),
            LoggedSet(durationSeconds = 83.5, distanceMeters = 2312.0, completed = true),
        )
        val entry = SessionExercise(exerciseId = "mixed", sets = rows)
        val workout = Workout(name = "Metrics", exercises = listOf(entry))
        val source = AppData(active = workout, history = listOf(workout.copy(finishedAt = 9000)), workoutDraft = WorkoutDraft(exercises = listOf(entry)))
        val restored = DataCodec.decode(DataCodec.encode(source))
        assertEquals(source, restored)
        assertNull(restored.active!!.exercises.single().sets.first().weightKg)
        assertNull(requireNotNull(restored.active).exercises.single().sets.first().reps)
        assertEquals(0.0, workout.volumeKg(), 0.0)
        val old = DataCodec.decode("""{"schemaVersion":1,"active":{"id":"old","name":"Old","startedAt":1000,"exercises":[{"id":"e","exerciseId":"press","sets":[{"id":"s","completed":true}]}]}}""")
        assertEquals(8, old.active!!.exercises.single().sets.single().reps)
        assertEquals(0.0, requireNotNull(old.active).exercises.single().sets.single().weightKg!!, 0.0)
    }

    @Test
    fun completionUsesOnlyRequiredMetricsAndRejectsBlankActuals() {
        val exercise = Exercise("run", "Run", "Other", "Other", properties = mapOf("Metrics" to "Duration, Distance long"))
        val metrics = exercise.loggingMetrics()
        val entry = SessionExercise(id = "entry", exerciseId = exercise.id, sets = listOf(LoggedSet(id = "set")))
        val workout = Workout(name = "Training", exercises = listOf(entry))
        assertEquals(workout, workout.toggleSetCompletion(entry.id, "set", Preferences(), 1000, metrics))
        val seconds = SetMetric.DURATION.update(entry.sets.single(), SetMetric.DURATION.parse("83,5", false))
        assertFalse(seconds.canComplete(metrics))
        val run = SetMetric.DISTANCE_LONG.update(seconds, SetMetric.DISTANCE_LONG.parse("2.312", false))
        assertEquals(2312.0, run.distanceMeters!!, 0.00001)
        assertNull(run.reps)
        assertNull(run.weightKg)
        assertTrue(run.canComplete(metrics))
        assertEquals("83.5 Seconds · 2.312 km", run.describe(metrics, false))
        val changed = workout.copy(exercises = listOf(entry.copy(sets = listOf(run))))
        assertTrue(changed.toggleSetCompletion(entry.id, "set", Preferences(), 1000, metrics).exercises.single().sets.single().completed)
        assertTrue(LoggedSet(reps = 9).canComplete(listOf(SetMetric.REPS)))
        assertFalse(LoggedSet(reps = 9).canComplete(listOf(SetMetric.WEIGHT, SetMetric.REPS)))
        assertTrue(LoggedSet(reps = 9, weightKg = 0.0).canComplete(listOf(SetMetric.WEIGHT, SetMetric.REPS)))
        assertFalse(LoggedSet(reps = 9, weightKg = 12.0).canComplete(listOf(SetMetric.ASSISTANCE, SetMetric.REPS)))
        assertEquals(100.0, SetMetric.ASSISTANCE.parse("220.46226218", true)!!, 0.000001)
        assertEquals(5000.0, SetMetric.WEIGHT.parse("11023.113109", true)!!, 0.000001)
        for ((metric, invalid) in listOf(SetMetric.REPS to "1.5", SetMetric.REPS to "0", SetMetric.WEIGHT to "-1", SetMetric.WEIGHT to "5001", SetMetric.DURATION to "0", SetMetric.DISTANCE_LONG to "NaN")) {
            assertNull(metric.parse(invalid, false))
        }
        assertTrue(LoggedSet().canComplete(Exercise("none", "None", "Other", "Other", properties = mapOf("Metrics" to "None")).loggingMetrics()))
    }

    @Test
    fun volumeCountsOnlyCompletedWorkingSets() {
        val workout =
            Workout(
                name = "Training",
                exercises =
                    listOf(
                        SessionExercise(
                            exerciseId = "squat",
                            sets =
                                listOf(
                                    LoggedSet(
                                        weightKg = 20.0,
                                        reps = 10,
                                        completed = true,
                                        warmup = true,
                                    ),
                                    LoggedSet(weightKg = 100.0, reps = 5, completed = true),
                                    LoggedSet(weightKg = 100.0, reps = 8, completed = false),
                                ),
                        )
                    ),
            )
        assertEquals(500.0, workout.volumeKg(), 0.0001)
        assertEquals(2, workout.completedSets())
    }

    @Test
    fun poundsRoundTripWithoutChangingStoredKilograms() {
        assertEquals(100.0, "220.46226218".toWeightKg(true)!!, 0.00001)
        assertEquals("220.5", 100.0.displayWeight(true))
        assertEquals("100", 100.0.displayWeight(false))
        assertNull("NaN".toWeightKg(false))
        assertNull("-20".toWeightKg(false))
        assertEquals(12.5, "12,5".toWeightKg(false)!!, 0.0)
    }

    @Test
    fun levelsCountCompletedWorkingSetsInPrimaryAndSecondaryGroups() {
        val exercise = Exercise("press", "Press", "Chest", "Barbell", secondary = listOf("Triceps"))
        val workout =
            Workout(
                name = "Training",
                exercises =
                    listOf(
                        SessionExercise(
                            exerciseId = "press",
                            sets =
                                listOf(
                                    LoggedSet(completed = true),
                                    LoggedSet(completed = true, warmup = true),
                                    LoggedSet(completed = false),
                                ),
                        )
                    ),
            )
        assertEquals(
            1,
            muscleContributions(listOf(workout), listOf(exercise), 7, "Chest").single().sets,
        )
        assertEquals(
            1,
            muscleContributions(listOf(workout), listOf(exercise), 7, "Triceps").single().sets,
        )
        assertTrue(muscleContributions(listOf(workout), listOf(exercise), 7, "Quads").isEmpty())
    }
}
