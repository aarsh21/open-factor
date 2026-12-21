package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class ProgramTargetEditingTest {

    @Test
    fun reopeningAndScopeNavigationWithoutEditsPreserveDifferentiatedTargets() {
        val first =
            CycleTarget(listOf(SetTarget(repsMin = 6, repsMax = 10, rir = 2)), restSeconds = 45)
        val second =
            CycleTarget(
                listOf(SetTarget(repsMin = 8, repsMax = 12, rir = 1)),
                skip = true,
                restSeconds = 90,
            )
        val cycles = List(7) { if (it == 1) second else first }
        assertFalse(cycles.haveEquivalentTargets())
        val reopened = applyCycleTargetEdit(cycles, -1, first, edited = false)
        assertSame(cycles, reopened)
        assertEquals(cycles, applyCycleTargetEdit(reopened, 1, second, edited = false))
        assertEquals(cycles, applyCycleTargetEdit(reopened, 2, first, edited = false))
        val p =
            TrainingProgram(
                name = "Training",
                days =
                    listOf(
                        ProgramDay(
                            exercises =
                                listOf(PlannedExercise(exerciseId = "press", cycles = reopened))
                        )
                    ),
            )
        assertEquals(
            cycles,
            ProgramCodec.decode(ProgramCodec.encode(p)).days.single().exercises.single().cycles,
        )
    }

    @Test
    fun intentionalSingleCycleAndAllCycleEditsHaveDistinctScopes() {
        val first = CycleTarget(listOf(SetTarget(repsMin = 6, repsMax = 10)), restSeconds = 45)
        val changed =
            CycleTarget(
                listOf(SetTarget(repsMin = 8, repsMax = 12, rir = 1)),
                skip = true,
                restSeconds = 90,
            )
        val cycles = List(7) { first }
        val single = applyCycleTargetEdit(cycles, 1, changed, edited = true)
        assertEquals(changed, single[1])
        assertEquals(first, single[0])
        assertEquals(first, single[2])
        val all = applyCycleTargetEdit(single, -1, changed, edited = true)
        assertTrue(all.all { it == changed })
        assertTrue(all.haveEquivalentTargets())
    }

    @Test
    fun resizingKeepsAsymmetricTargetsAndExtendsOnlyTheFinalPrescription() {
        val cycles =
            List(3) { index ->
                CycleTarget(
                    listOf(SetTarget(id = "set-$index", repsMin = 5 + index, repsMax = 9 + index)),
                    skip = index == 1,
                    restSeconds = if (index == 2) 0 else null,
                )
            }
        val plan =
            TrainingProgram(
                name = "Variable",
                cycleCount = 3,
                icon = "diamond",
                cycleUnit = ProgramCycleUnit.WEEK,
                days =
                    listOf(
                        ProgramDay(
                            id = "upper",
                            exercises =
                                listOf(PlannedExercise(exerciseId = "press", cycles = cycles)),
                        ),
                        ProgramDay(id = "rest"),
                    ),
            )
        val expanded = plan.resizeCycles(5)
        val targets = expanded.days.first().exercises.single().cycles
        assertEquals(cycles, targets.take(3))
        assertEquals(listOf(7, 7), targets.drop(3).map { it.sets.single().repsMin })
        assertTrue(targets.drop(3).all { it.restSeconds == 0 && !it.skip })
        assertNotEquals(targets[2].sets.single().id, targets[3].sets.single().id)
        assertNotEquals(targets[3].sets.single().id, targets[4].sets.single().id)
        assertEquals(
            cycles.take(2),
            expanded.resizeCycles(2).days.first().exercises.single().cycles,
        )
        assertEquals(plan, ProgramCodec.decode(ProgramCodec.encode(plan)))
        assertEquals(expanded, ProgramCodec.decode(ProgramCodec.encode(expanded)))
        assertEquals(3, plan.cycleCount)
        val legacy =
            ProgramCodec.encode(plan).also {
                it.remove("icon")
                it.remove("cycleUnit")
            }
        val restored = ProgramCodec.decode(legacy)
        assertEquals("rocket", restored.icon)
        assertEquals(ProgramCycleUnit.CYCLE, restored.cycleUnit)
    }

    @Test
    fun targetSavingScopesChangeOnlySelectedInstancesAndCycles() {
        val catalog =
            listOf(
                Exercise("press", "Press", "Chest", "Barbell"),
                Exercise(
                    "hold",
                    "Hold",
                    "Abs",
                    "Bodyweight",
                    properties = mapOf("Metrics" to "Duration"),
                ),
            )
        fun entry(id: String, min: Int) =
            PlannedExercise(
                id = id,
                exerciseId = "press",
                cycles =
                    List(3) { index ->
                        CycleTarget(
                            listOf(SetTarget(id = "$id-$index", repsMin = min + index)),
                            restSeconds = 75,
                        )
                    },
            )
        val plan =
            TrainingProgram(
                name = "Scopes",
                cycleCount = 3,
                days =
                    listOf(
                        ProgramDay(
                            id = "upper",
                            exercises = listOf(entry("source", 5), entry("second", 11)),
                        ),
                        ProgramDay(
                            id = "lower",
                            exercises = listOf(entry("third", 17).copy(exerciseId = "hold")),
                        ),
                    ),
            )
        val changed =
            CycleTarget(
                listOf(SetTarget(id = "new", repsMin = 8, repsMax = 13, rir = 1)),
                skip = true,
                restSeconds = 0,
            )
        val single =
            plan.withTargets(
                "upper",
                "source",
                mapOf(1 to changed),
                TargetSaveScope.EXERCISE,
                catalog,
            )
        assertEquals(changed, single.days[0].exercises[0].cycles[1])
        assertEquals(plan.days[0].exercises[0].cycles[0], single.days[0].exercises[0].cycles[0])
        assertEquals(plan.days[0].exercises[1], single.days[0].exercises[1])
        assertEquals(plan.days[1], single.days[1])
        val day =
            plan.withTargets("upper", "source", mapOf(1 to changed), TargetSaveScope.DAY, catalog)
        assertEquals(8, day.days[0].exercises[1].cycles[1].sets.single().repsMin)
        assertEquals("second-1", day.days[0].exercises[1].cycles[1].sets.single().id)
        assertTrue(day.days[0].exercises[1].cycles[1].skip)
        assertEquals(0, day.days[0].exercises[1].cycles[1].restSeconds)
        assertEquals(plan.days[1], day.days[1])
        val all =
            plan.withTargets(
                "upper",
                "source",
                mapOf(1 to changed, 2 to changed),
                TargetSaveScope.PROGRAM,
                catalog,
            )
        all.days
            .flatMap { it.exercises }
            .forEach { exercise ->
                val expected = if (exercise.exerciseId == "hold") null else 8
                assertEquals(
                    listOf(expected, expected),
                    exercise.cycles.drop(1).map { it.sets.single().repsMin },
                )
                if (exercise.exerciseId == "hold")
                    exercise.cycles.drop(1).forEach {
                        assertNull(it.sets.single().repsMax)
                        assertNull(it.sets.single().rir)
                        assertTrue(it.skip)
                        assertEquals(0, it.restSeconds)
                    }
            }
        assertEquals(
            plan.days[1].exercises.single().cycles[0],
            all.days[1].exercises.single().cycles[0],
        )
        assertEquals(
            plan,
            plan.withTargets("upper", "source", emptyMap(), TargetSaveScope.PROGRAM, catalog),
        )
        assertEquals(all, ProgramCodec.decode(ProgramCodec.encode(all)))
    }
}
