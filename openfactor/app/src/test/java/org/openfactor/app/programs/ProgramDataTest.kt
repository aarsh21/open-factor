package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class ProgramDataTest {

    @Test
    fun persistedDeloadsDeriveCurrentEndpointsWithoutFreezingDefaultsOrActuals() {
        val repExercise = Exercise("press", "Press", "Chest", "Barbell", properties = mapOf("Metrics" to "Weight, Reps"))
        val timedExercise = Exercise("hold", "Hold", "Abs", "Bodyweight", properties = mapOf("Metrics" to "Duration"))
        val first = CycleTarget(List(3) { SetTarget("first-$it", 7, 9, 10 - it, if (it == 0) SetKind.FAILURE else SetKind.MYO) }, skip = true, restSeconds = 0)
        val last = CycleTarget(List(6) { SetTarget("last-$it", 3, 8, it, SetKind.MYO) }, restSeconds = 65)
        val entry = PlannedExercise("entry", "press", listOf(first, last))
        val plan = TrainingProgram("plan", "Endpoints", days = listOf(ProgramDay("day", "Upper", "gym", listOf(entry))), cycleCount = 2)
        for (placement in ProgramDeload.entries) {
            val configured = plan.copy(deloadPlacement = placement)
            val encoded = ProgramCodec.encode(configured)
            val jsonEntry = encoded.getJSONArray("days").getJSONObject(0).getJSONArray("exercises").getJSONObject(0)
            assertFalse(jsonEntry.has("deloadTargets"))
            assertEquals(2, jsonEntry.getJSONArray("cycles").length())
            val restored = ProgramCodec.decode(encoded)
            val workout = restored.toWorkout("day", placement.sourceCycle, 123, catalog = listOf(repExercise))!!
            assertEquals(placement.sourceCycle, workout.programCycle)
            assertEquals("gym", workout.gymId)
            val logged = workout.exercises.single()
            val isFirst = placement == ProgramDeload.FIRST
            assertEquals(if (isFirst) 2 else 4, logged.sets.size)
            assertEquals(if (isFirst) listOf(SetKind.STANDARD, SetKind.MYO) else List(4) { SetKind.MYO }, logged.sets.map { it.kind })
            assertEquals(if (isFirst) listOf(13, 12) else listOf(3, 4, 5, 6), logged.sets.map { it.targetRir })
            assertTrue(logged.sets.all { it.targetRepsMin == if (isFirst) 6 else 2 })
            assertTrue(logged.sets.all { it.targetRepsMax == if (isFirst) 7 else 6 })
            assertEquals(if (isFirst) 0 else 65, logged.restSeconds)
            assertTrue(logged.sets.all { it.reps == null && it.rir == null && it.weightKg == null && !it.completed })
            val data = AppData(
                programs = listOf(restored), programDraft = restored.copy(name = "Draft"), active = workout,
                history = listOf(Workout(name = "Unrelated", startedAt = 17)),
                exerciseDefaults = mapOf("press" to ExerciseDefaults("Pinned", 75, true)),
                scaleWeights = listOf(ScaleWeightRecord(weightKg = 83.0)),
            )
            assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
            val updated = restored.withTargets("day", "entry", mapOf((if (isFirst) 0 else 1) to CycleTarget(listOf(SetTarget("changed", 17, 23, 1)))), TargetSaveScope.EXERCISE, listOf(repExercise))
            val next = ProgramCodec.decode(ProgramCodec.encode(updated)).toWorkout("day", placement.sourceCycle, 456, catalog = listOf(repExercise))!!
            assertEquals(14, next.exercises.single().sets.single().targetRepsMin)
            assertEquals(18, next.exercises.single().sets.single().targetRepsMax)
            assertEquals(4, next.exercises.single().sets.single().targetRir)
            assertTrue(updated.days.single().exercises.single().deloadTargets.isEmpty())
        }
        val timed = plan.copy(deloadPlacement = ProgramDeload.FIRST, days = listOf(ProgramDay("day", exercises = listOf(entry.copy(exerciseId = "hold", cycles = List(2) { CycleTarget(listOf(SetTarget("timed"))) })))))
        assertNull(timed.toWorkout("day", -1, 1, catalog = listOf(timedExercise))!!.exercises.single().sets.single().targetRir)
        assertEquals(listOf(first, last), plan.days.single().exercises.single().cycles)
    }

    @Test
    fun explicitDeloadsSurvivePlacementChangesAndBypassGenerationIncludingSkipAndZeroRest() {
        val explicit = CycleTarget(listOf(SetTarget("override", 17, 23, 13, SetKind.FAILURE)), restSeconds = 0)
        val entry = PlannedExercise("entry", "unknown", listOf(CycleTarget()), mapOf(ProgramDeload.FIRST to explicit, ProgramDeload.LAST to explicit.copy(skip = true)))
        val plan = TrainingProgram("plan", "Overrides", days = listOf(ProgramDay("day", exercises = listOf(entry))), cycleCount = 1, deloadPlacement = ProgramDeload.FIRST)
        val restored = ProgramCodec.decode(ProgramCodec.encode(plan))
        val workout = restored.toWorkout("day", -1, 1)!!
        assertEquals(17, workout.exercises.single().sets.single().targetRepsMin)
        assertEquals(23, workout.exercises.single().sets.single().targetRepsMax)
        assertEquals(13, workout.exercises.single().sets.single().targetRir)
        assertEquals(SetKind.FAILURE, workout.exercises.single().sets.single().kind)
        assertEquals(0, workout.exercises.single().restSeconds)
        assertNull(restored.copy(deloadPlacement = ProgramDeload.LAST).toWorkout("day", 999, 1))
        val disabled = ProgramCodec.decode(ProgramCodec.encode(restored.copy(deloadPlacement = null)))
        assertEquals(entry.deloadTargets, disabled.days.single().exercises.single().deloadTargets)
        assertNull(disabled.toWorkout("day", -1, 1))
        val empty = entry.copy(deloadTargets = mapOf(ProgramDeload.FIRST to CycleTarget(emptyList())))
        assertNull(plan.copy(days = listOf(ProgramDay("day", exercises = listOf(empty)))).toWorkout("day", -1, 1))
    }

    @Test
    fun deloadRejectsWrongPeriodsAndMissingMetricFactsWithoutChangingLegacyNormalDispatch() {
        val entry = PlannedExercise("entry", "press", listOf(CycleTarget(listOf(SetTarget("s", 7, 9, 2)))))
        val legacy = org.json.JSONObject("""{"id":"old","name":"Old","cycleCount":1,"days":[{"id":"day","name":"Upper","exercises":[{"id":"entry","exerciseId":"press","cycles":[{"sets":[{"id":"s","repsMin":7,"repsMax":9,"rir":2}]}]}]}]}""")
        val plan = ProgramCodec.decode(legacy)
        assertNull(plan.deloadPlacement)
        assertTrue(plan.days.single().exercises.single().deloadTargets.isEmpty())
        assertEquals(SetKind.STANDARD, plan.days.single().exercises.single().cycles.single().sets.single().kind)
        assertFalse(ProgramCodec.encode(plan).has("deloadPlacement"))
        val catalog = listOf(Exercise("press", "Press", "Chest", "Barbell", properties = mapOf("Metrics" to "Reps")))
        for (placement in listOf(null, ProgramDeload.FIRST, ProgramDeload.LAST)) {
            val configured = plan.copy(deloadPlacement = placement)
            for (cycle in listOf(-2, -1, 1, 999, 1000)) {
                if (cycle != placement?.sourceCycle) assertNull(configured.toWorkout("day", cycle, 1, catalog = catalog))
            }
            assertEquals(2, configured.toWorkout("day", 0, 1)!!.exercises.single().sets.single().targetRir)
        }
        val configured = plan.copy(deloadPlacement = ProgramDeload.FIRST)
        assertNull(configured.toWorkout("day", -1, 1))
        assertNull(configured.toWorkout("day", -1, 1, catalog = listOf(catalog.single().copy(properties = emptyMap()))))
        val mixed = configured.copy(days = listOf(ProgramDay("day", exercises = listOf(entry, entry.copy(id = "missing", exerciseId = "missing")))))
        assertNull(mixed.toWorkout("day", -1, 1, catalog = catalog))
    }

    @Test
    fun deloadCodecValidatesOverridesWithoutBroadeningNormalTargetLimits() {
        val target = CycleTarget(listOf(SetTarget("s", 7, 9, 10)), restSeconds = 0)
        val entry = PlannedExercise("entry", "press", listOf(target), mapOf(ProgramDeload.FIRST to target))
        val plan = TrainingProgram("plan", "Validation", days = listOf(ProgramDay("day", exercises = listOf(entry))), cycleCount = 1, deloadPlacement = ProgramDeload.FIRST)
        fun jsonEntry(j: org.json.JSONObject) = j.getJSONArray("days").getJSONObject(0).getJSONArray("exercises").getJSONObject(0)
        for (rir in listOf(-1, 11, 13)) {
            val j = ProgramCodec.encode(plan)
            jsonEntry(j).getJSONArray("cycles").getJSONObject(0).getJSONArray("sets").getJSONObject(0).put("rir", rir)
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(j) }
        }
        for (rir in listOf(-1, 14, 1.5, "13")) {
            val j = ProgramCodec.encode(plan)
            jsonEntry(j).getJSONObject("deloadTargets").getJSONObject("FIRST").getJSONArray("sets").getJSONObject(0).put("rir", rir)
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(j) }
        }
        val invalidKind = ProgramCodec.encode(plan)
        jsonEntry(invalidKind).getJSONArray("cycles").getJSONObject(0).getJSONArray("sets").getJSONObject(0).put("kind", "UNKNOWN")
        assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(invalidKind) }
        for (key in listOf("MIDDLE", "-1", "999")) {
            val j = ProgramCodec.encode(plan)
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(j.put("deloadPlacement", key)) }
            j.put("deloadPlacement", "FIRST")
            jsonEntry(j).getJSONObject("deloadTargets").put(key, org.json.JSONObject())
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(j) }
        }
        val duplicate = entry.copy(deloadTargets = mapOf(ProgramDeload.FIRST to target.copy(sets = target.sets + target.sets)))
        assertThrows(IllegalArgumentException::class.java) {
            ProgramCodec.decode(ProgramCodec.encode(plan.copy(days = listOf(ProgramDay("day", exercises = listOf(duplicate))))))
        }
    }
}
