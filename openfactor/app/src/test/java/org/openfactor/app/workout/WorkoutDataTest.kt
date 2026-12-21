package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class WorkoutDataTest {

    @Test
    fun compositionSurvivesBackupWithoutStartingAndBeginsAtExplicitStartTime() {
        val first = SessionExercise(exerciseId = "dip", sets = listOf(
            LoggedSet(reps = 0, targetRepsMin = 6, targetRepsMax = 9, targetRir = 2),
        ), restSeconds = 73, notes = "Use neutral grip")
        val second = SessionExercise(exerciseId = "press", sets = listOf(LoggedSet(reps = 0)))
        val draft = WorkoutDraft("Upper", listOf(second, first), "gym", "Keep this composition")
        val prior = Workout(name = "Previous", startedAt = 2000, finishedAt = 62000)
        val source = AppData(
            workoutDraft = draft,
            history = listOf(prior),
            scaleWeights = listOf(ScaleWeightRecord(weightKg = 79.3)),
        )
        val restored = DataCodec.decode(DataCodec.encode(source))
        assertEquals(source, restored)
        assertNull(restored.active)
        val started = restored.startWorkoutDraft(800000)
        assertNull(started.workoutDraft)
        assertEquals(source.history, started.history)
        assertEquals(source.scaleWeights, started.scaleWeights)
        val workout = started.active!!
        assertEquals(draft.exercises, workout.exercises)
        assertEquals(draft.name, workout.name)
        assertEquals(draft.gymId, workout.gymId)
        assertEquals(draft.notes, workout.notes)
        assertEquals(second.id, workout.selectedExerciseId)
        assertEquals(800000L, workout.startedAt)
        assertEquals(7L, workout.elapsedSeconds(807000))
        assertEquals(started, started.startWorkoutDraft(900000))
        assertEquals(started, DataCodec.decode(DataCodec.encode(started)))
        assertNull(DataCodec.decode("{\"schemaVersion\":1}").workoutDraft)
    }

    @Test
    fun startingACompositionCannotReplaceAnActiveWorkoutOrConsumeItsDraft() {
        val active = Workout(name = "In progress", startedAt = 5000, notes = "Do not replace")
        val source = AppData(active = active, workoutDraft = WorkoutDraft("Later"))
        assertEquals(source, source.startWorkoutDraft(800000))
        assertEquals(source, DataCodec.decode(DataCodec.encode(source)))
    }

    @Test
    fun sessionTargetsPreserveActualsOtherExerciseHistoryAndProgramAcrossBackup() {
        val first = LoggedSet(id = "a", weightKg = 72.5, reps = 11, rir = 4, completed = true)
        val second = LoggedSet(id = "b", weightKg = 61.0, reps = 7, rir = 1)
        val warmup = LoggedSet(id = "warm", reps = 3, warmup = true)
        val exercise = SessionExercise(id = "exercise", exerciseId = "dip", sets = listOf(warmup, first, second))
        val other = SessionExercise(exerciseId = "press", restSeconds = 83)
        val workout = Workout(name = "Training", exercises = listOf(exercise, other), restUntil = 12345)
        val program = TrainingProgram(name = "Plan", days = listOf(ProgramDay(exercises = listOf(
            PlannedExercise(exerciseId = "dip", cycles = listOf(CycleTarget(sets = listOf(SetTarget(repsMin = 5, repsMax = 9, rir = 3))))),
        ))), cycleCount = 1)
        val source = AppData(active = workout, history = listOf(workout.copy(id = "past", finishedAt = 99)), programs = listOf(program), programDraft = program)
        val targets = mapOf("a" to WorkingSetTarget(6, 10, 2), "b" to WorkingSetTarget(12, 17, 0), "warm" to WorkingSetTarget(8, 8, 1))
        val changed = source.copy(active = source.active!!.withExerciseTargets(exercise.id, targets, 137))
        val restored = DataCodec.decode(DataCodec.encode(changed))
        assertEquals(changed, restored)
        assertEquals(source.history, restored.history)
        assertEquals(source.programs, restored.programs)
        assertEquals(source.programDraft, restored.programDraft)
        val active = restored.active!!
        assertEquals(other, active.exercises[1])
        assertEquals(workout.restUntil, active.restUntil)
        assertEquals(137, active.exercises[0].restSeconds)
        assertEquals(listOf(warmup, first.copy(targetRepsMin = 6, targetRepsMax = 10, targetRir = 2), second.copy(targetRepsMin = 12, targetRepsMax = 17, targetRir = 0)), active.exercises[0].sets)
        val cleared = active.withExerciseTargets(exercise.id, mapOf("a" to WorkingSetTarget()), null)
        assertEquals(first, cleared.exercises[0].sets[1])
        assertNull(cleared.exercises[0].restSeconds)
    }

    @Test
    fun changingActiveDeloadRestPreservesRecoveredRirTargetsAndRecordedActuals() {
        val catalog = listOf(Exercise("press", "Press", "Chest", "Barbell", properties = mapOf("Metrics" to "Weight, Reps")))
        val plan = TrainingProgram(id = "plan", name = "Deload", cycleCount = 1,
            days = listOf(ProgramDay(id = "day", exercises = listOf(PlannedExercise(
                exerciseId = "press", cycles = listOf(CycleTarget(listOf(SetTarget(repsMin = 7, repsMax = 9, rir = 10)))),
            )))))
        for (placement in ProgramDeload.entries) {
            val started = plan.copy(deloadPlacement = placement).toWorkout("day", placement.sourceCycle, 1000, catalog = catalog)!!
            val recorded = started.copy(exercises = started.exercises.map { entry ->
                entry.copy(sets = entry.sets.map { it.copy(weightKg = 40.0, reps = 8, rir = 3, completed = true) })
            })
            val entry = recorded.exercises.single()
            val targets = entry.sets.associate { it.id to WorkingSetTarget(it.targetRepsMin, it.targetRepsMax, it.targetRir) }
            assertEquals(13, entry.sets.single().targetRir)
            assertEquals(13, recorded.targetRirLimit)
            val changed = recorded.withExerciseTargets(entry.id, targets, 75)
            assertEquals(recorded.copy(exercises = listOf(entry.copy(restSeconds = 75))), changed)
            // Target editing must still work after the source program has been deleted.
            val data = AppData(active = changed, history = listOf(recorded.copy(id = "saved", finishedAt = 2000)))
            assertTrue(data.programs.isEmpty())
            assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
            assertThrows(IllegalArgumentException::class.java) {
                recorded.withExerciseTargets(entry.id, mapOf(entry.sets.single().id to WorkingSetTarget(rir = 14)), 75)
            }
        }
        val normal = plan.toWorkout("day", 0, 1000, catalog = catalog)!!
        assertEquals(10, normal.targetRirLimit)
        assertThrows(IllegalArgumentException::class.java) {
            normal.withExerciseTargets(normal.exercises.single().id,
                mapOf(normal.exercises.single().sets.single().id to WorkingSetTarget(rir = 11)), 75)
        }
        assertEquals(10, normal.copy(programId = null, programCycle = -1).targetRirLimit)
    }

    @Test
    fun invalidTargetsAndRestAreRejectedAndOptionalBoundsAreAccepted() {
        val exercise = SessionExercise(exerciseId = "dip")
        val workout = Workout(name = "Training", exercises = listOf(exercise))
        for (target in listOf(WorkingSetTarget(0), WorkingSetTarget(-1), WorkingSetTarget(9, 4), WorkingSetTarget(rir = -1), WorkingSetTarget(rir = 11))) {
            assertTrue(runCatching { workout.withExerciseTargets(exercise.id, mapOf(exercise.sets[0].id to target), null) }.exceptionOrNull() is IllegalArgumentException)
        }
        for (rest in listOf(-1, 1801)) {
            assertTrue(runCatching { workout.withExerciseTargets(exercise.id, emptyMap(), rest) }.exceptionOrNull() is IllegalArgumentException)
        }
        for (target in listOf(WorkingSetTarget(), WorkingSetTarget(repsMin = 2), WorkingSetTarget(repsMax = 5), WorkingSetTarget(1, 1, 10))) {
            assertTrue(target.isValid())
        }
        for (rest in listOf(0, 1800)) {
            assertEquals(rest, workout.withExerciseTargets(exercise.id, emptyMap(), rest).exercises[0].restSeconds)
        }
    }

    @Test
    fun emptyWarmupsInsertBeforeWorkingRowsWithoutChangingExistingSets() {
        val warmup = LoggedSet(warmup = true, reps = 4)
        val working = LoggedSet(weightKg = 50.0, reps = 9, completed = true, targetRepsMin = 6)
        val exercise = SessionExercise(id = "exercise", exerciseId = "dip", sets = listOf(warmup, working))
        val other = SessionExercise(exerciseId = "press")
        val workout = Workout(name = "Training", exercises = listOf(exercise, other))
        val changed = workout.withEmptyWarmupSet(exercise.id).withEmptyWarmupSet(exercise.id)
        val sets = changed.exercises[0].sets
        assertEquals(warmup, sets.first())
        assertEquals(working, sets.last())
        assertEquals(4, sets.map { it.id }.distinct().size)
        sets.subList(1, 3).forEach {
            assertTrue(it.warmup)
            assertNull(it.reps)
            assertNull(it.weightKg)
            assertFalse(it.completed)
            assertNull(it.targetRepsMin)
        }
        assertEquals(other, changed.exercises[1])
        assertEquals(changed, DataCodec.decode(DataCodec.encode(AppData(active = changed))).active)
        assertEquals(1, Workout(name = "Empty", exercises = listOf(exercise.copy(sets = emptyList()))).withEmptyWarmupSet(exercise.id).exercises[0].sets.size)
    }

    @Test
    fun pauseAndSelectionSurviveBackupWithoutCountingPausedTime() {
        val workout =
            Workout(
                name = "Training",
                startedAt = 1000,
                selectedExerciseId = "selected",
                pausedDurationMs = 2000,
            )
        val paused = workout.withPause(true, 13000)
        assertEquals(10L, paused.elapsedSeconds(60000))
        val restored = DataCodec.decode(DataCodec.encode(AppData(active = paused))).active!!
        assertEquals(paused, restored)
        assertEquals("selected", restored.selectedExerciseId)
        val resumed = restored.withPause(false, 18000)
        assertNull(resumed.pausedAt)
        assertEquals(7000L, resumed.pausedDurationMs)
        assertEquals(12L, resumed.elapsedSeconds(20000))
        assertEquals(resumed, resumed.withPause(false, 21000))
        assertEquals(12L, resumed.copy(finishedAt = 20000).elapsedSeconds(30000))
    }

    @Test
    fun savedDurationExcludesLongPauseIncludingFinishWhilePaused() {
        val active = Workout(name = "Training", startedAt = 1000)
        val resumed = active.withPause(true, 61000).withPause(false, 361000)
        val finished = resumed.copy(finishedAt = 421000)
        val finishWhilePaused =
            active.withPause(true, 121000).withPause(false, 421000).copy(finishedAt = 421000)
        for (workout in listOf(finished, finishWhilePaused)) {
            val restored =
                DataCodec.decode(DataCodec.encode(AppData(history = listOf(workout))))
                    .history
                    .single()
            assertEquals(120L, restored.elapsedSeconds(900000))
            assertEquals(2L, restored.elapsedSeconds(900000) / 60)
        }
    }

    @Test
    fun backupPreservesSessionHistoryAndPreferences() {
        val set = LoggedSet(weightKg = 42.5, reps = 9, rir = 2, completed = true)
        val workout =
            Workout(
                name = "Upper",
                exercises =
                    listOf(
                        SessionExercise(exerciseId = "press", sets = listOf(set), notes = "Seat 3")
                    ),
            )
        val source =
            AppData(
                active = workout,
                history = listOf(workout.copy(id = "history", finishedAt = 123456)),
                routines = listOf(Routine(name = "Upper", exerciseIds = listOf("press"))),
                favorites = setOf("press"),
                customExercises =
                    listOf(Exercise("press", "My Press", "Chest", "Dumbbell", custom = true)),
                preferences =
                    Preferences(
                        pounds = true,
                        restSeconds = 90,
                        autoRest = false,
                        displayName = "Athlete",
                    ),
            )
        assertEquals(source, DataCodec.decode(DataCodec.encode(source)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedBackupRejected() {
        DataCodec.decode("{\"schemaVersion\":999}")
    }

    @Test
    fun restDeadlineAndDashboardChoicesSurviveBackup() {
        val deadline = System.currentTimeMillis() + 120000
        val source =
            AppData(
                active = Workout(name = "Training", restUntil = deadline),
                preferences =
                    Preferences(
                        dashboardAllWorkouts = true,
                        showWeeklyWorkouts = false,
                        showInsights = false,
                        showHabits = false,
                    ),
            )
        val restored = DataCodec.decode(DataCodec.encode(source))
        assertEquals(deadline, restored.active!!.restUntil)
        assertEquals(source, restored)
    }

}
