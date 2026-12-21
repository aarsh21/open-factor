package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class ProgramSessionTest {
    @Test
    fun failurePrescriptionsInitializeZeroEffortForNormalAndExplicitDeloadSessions() {
        val target = CycleTarget(listOf(SetTarget(id = "failure", repsMin = 6, repsMax = 10, rir = 2, kind = SetKind.FAILURE)))
        val entry = PlannedExercise(exerciseId = "press", cycles = listOf(target), deloadTargets = mapOf(ProgramDeload.FIRST to target))
        val plan = TrainingProgram(name = "Failure", cycleCount = 1, deloadPlacement = ProgramDeload.FIRST,
            days = listOf(ProgramDay(id = "day", exercises = listOf(entry))))
        for (cycle in listOf(0, ProgramDeload.FIRST.sourceCycle)) {
            val workout = plan.toWorkout("day", cycle, 1000)!!
            val log = workout.exercises.single().sets.single()
            assertNotEquals("failure", log.id)
            assertEquals(SetKind.FAILURE, log.kind)
            assertEquals(0, log.rir)
            assertEquals(2, log.targetRir)
            assertNull(log.reps)
            assertNull(log.weightKg)
            assertFalse(log.completed)
            val completed = workout.exercises.single().copy(sets = listOf(log.copy(weightKg = 40.0, reps = 8, completed = true)))
            assertNull(completed.pendingEffortSet(listOf(SetMetric.WEIGHT, SetMetric.REPS)))
            assertEquals(workout, DataCodec.decode(DataCodec.encode(AppData(active = workout))).active)
        }
        assertEquals(target, plan.days.single().exercises.single().cycles.single())
        assertEquals(plan, ProgramCodec.decode(ProgramCodec.encode(plan)))
        val standard = plan.copy(days = listOf(ProgramDay(id = "day", exercises = listOf(entry.copy(
            cycles = listOf(target.copy(sets = listOf(target.sets.single().copy(kind = SetKind.STANDARD)))),
        )))))
        assertNull(standard.toWorkout("day", 0, 1000)!!.exercises.single().sets.single().rir)
    }

    @Test
    fun manualDraftStartsWithRestAndConvertsOnlyTheEditedDay() {
        val first = ProgramDay(id = "rest")
        val workout = first.addExercise("chin-up", 7, "Workout A")
        assertEquals("Rest", first.name)
        assertTrue(first.exercises.isEmpty())
        assertEquals("Workout A", workout.name)
        assertEquals(7, workout.exercises.single().cycles.size)
        assertTrue(workout.exercises.single().cycles.all { it.sets.size == 1 && !it.skip })
        assertEquals(
            "Upper",
            first.copy(name = "Upper").addExercise("chin-up", 7, "Workout A").name,
        )
    }

    @Test
    fun draftAndLibrarySurviveBackupWithDifferentCycleTargets() {
        val cycles =
            List(7) { n ->
                CycleTarget(
                    listOf(SetTarget(id = "set-$n", repsMin = 6 + n, repsMax = 10 + n, rir = 2)),
                    skip = n == 5,
                    restSeconds = if (n == 6) 0 else 90,
                )
            }
        val p =
            TrainingProgram(
                id = "plan",
                name = "Training",
                days =
                    listOf(
                        ProgramDay(
                            id = "upper",
                            name = "Upper",
                            gymId = "garage",
                            exercises =
                                listOf(
                                    PlannedExercise(
                                        id = "press",
                                        exerciseId = "bench",
                                        cycles = cycles,
                                    )
                                ),
                        ),
                        ProgramDay(id = "rest"),
                    ),
            )
        val source =
            AppData(
                programs = listOf(p),
                programDraft = p.copy(name = "Editing"),
                activeProgramId = p.id,
            )
        assertEquals(source, DataCodec.decode(DataCodec.encode(source)))
        val old = DataCodec.decode("{\"schemaVersion\":1}")
        assertTrue(old.programs.isEmpty())
        assertNull(old.programDraft)
    }

    @Test
    fun startDayCarriesOnlySelectedCycleAndKeepsPlanUnchanged() {
        val cycles =
            List(7) { n ->
                CycleTarget(
                    listOf(SetTarget(repsMin = 6 + n, repsMax = 10 + n, rir = 2)),
                    skip = n == 1,
                    restSeconds = 45,
                )
            }
        val p =
            TrainingProgram(
                id = "plan",
                name = "Training",
                days =
                    listOf(
                        ProgramDay(
                            id = "day",
                            name = "Upper",
                            gymId = "garage",
                            exercises =
                                listOf(PlannedExercise(exerciseId = "press", cycles = cycles)),
                        ),
                        ProgramDay(id = "rest"),
                    ),
            )
        val w =
            p.toWorkout("day", 2, 1000, mapOf("press" to ExerciseDefaults("Default note", 75)))!!
        assertEquals("plan", w.programId)
        assertEquals("day", w.programDayId)
        assertEquals(2, w.programCycle)
        assertEquals("garage", w.gymId)
        assertEquals(1000L, w.startedAt)
        val e = w.exercises.single()
        val set = e.sets.single()
        assertNull(set.reps)
        assertEquals(8, set.targetRepsMin)
        assertEquals(12, set.targetRepsMax)
        assertEquals(2, set.targetRir)
        assertNull(set.rir)
        assertFalse(set.completed)
        assertEquals(45, e.restSeconds)
        assertEquals("", e.notes)
        val entered =
            w.copy(exercises = listOf(e.copy(sets = listOf(set.copy(weightKg = 37.5, reps = 9)))))
        val complete =
            entered.toggleSetCompletion(e.id, set.id, Preferences(restSeconds = 120), 2000)
        assertEquals(47000L, complete.restUntil)
        assertEquals(w, DataCodec.decode(DataCodec.encode(AppData(active = w))).active)
        assertNull(p.toWorkout("rest", 0, 1000))
        assertNull(p.toWorkout("day", 1, 1000))
        assertNull(p.toWorkout("day", 7, 1000))
        assertNull(p.toWorkout("missing", 0, 1000))
        assertFalse(p.days.first().exercises.first().cycles.first().skip)
    }

    @Test
    fun zeroRestOverrideDoesNotStartGlobalRest() {
        val p =
            TrainingProgram(
                name = "Training",
                days =
                    listOf(
                        ProgramDay(
                            exercises =
                                listOf(
                                    PlannedExercise(
                                        exerciseId = "press",
                                        cycles =
                                            List(7) {
                                                CycleTarget(restSeconds = if (it == 0) 0 else null)
                                            },
                                    )
                                )
                        )
                    ),
            )
        val defaults = mapOf("press" to ExerciseDefaults(restSeconds = 75))
        val w = p.toWorkout(p.days.first().id, 0, 1000, defaults)!!
        val e = w.exercises.single()
        val entered =
            w.copy(
                exercises =
                    listOf(e.copy(sets = listOf(e.sets.single().copy(weightKg = 37.5, reps = 9))))
            )
        assertEquals(
            0L,
            entered.toggleSetCompletion(e.id, e.sets.single().id, Preferences(), 2000).restUntil,
        )
        val fallback = p.toWorkout(p.days.first().id, 1, 1000, defaults)!!
        assertEquals(75, fallback.exercises.single().restSeconds)
    }
}
