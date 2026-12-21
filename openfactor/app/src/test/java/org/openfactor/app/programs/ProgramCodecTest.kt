package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class ProgramCodecTest {

    @Test
    fun normalProgramNumbersRejectCoercionAndOverflow() {
        val plan = validationProgram()
        for (key in listOf("repsMin", "repsMax", "rir", "restSeconds")) {
            for (value in listOf(1.5, "1", true, 4_294_967_297L, -4_294_967_295L)) {
                val json = ProgramCodec.encode(plan)
                val target = firstTarget(json)
                val fields = if (key == "restSeconds") target else target.getJSONArray("sets").getJSONObject(0)
                fields.put(key, value)
                assertThrows("$key must reject $value", IllegalArgumentException::class.java) { ProgramCodec.decode(json) }
            }
        }
        for (value in listOf(1.5, "1", true, 4_294_967_297L, org.json.JSONObject.NULL)) {
            val json = ProgramCodec.encode(plan).put("cycleCount", value)
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(json) }
        }
        assertEquals(plan, ProgramCodec.decode(ProgramCodec.encode(plan)))
    }

    @Test
    fun programSkipRequiresABooleanInsteadOfChangingThePrescriptionSilently() {
        for (value in listOf("true", "false", 0, 1, org.json.JSONObject.NULL)) {
            val json = ProgramCodec.encode(validationProgram())
            firstTarget(json).put("skip", value)
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(json) }
        }
        for (skip in listOf(false, true)) {
            val json = ProgramCodec.encode(validationProgram())
            firstTarget(json).put("skip", skip)
            assertEquals(skip, ProgramCodec.decode(json).days.single().exercises.single().cycles.single().skip)
        }
    }

    @Test
    fun strictProgramNumbersKeepLegacyDefaultsOptionalTargetsAndIntegralJsonNumbers() {
        val legacy = ProgramCodec.encode(validationProgram(7)).apply { remove("cycleCount") }
        val target = firstTarget(legacy).apply { remove("skip"); put("restSeconds", 0.0) }
        target.getJSONArray("sets").getJSONObject(0).apply {
            put("repsMin", org.json.JSONObject.NULL)
            put("repsMax", 9999.0)
            put("rir", 10.0)
        }
        val decoded = ProgramCodec.decode(legacy)
        assertEquals(7, decoded.cycleCount)
        val restored = decoded.days.single().exercises.single().cycles.first()
        assertFalse(restored.skip)
        assertEquals(0, restored.restSeconds)
        assertNull(restored.sets.single().repsMin)
        assertEquals(9999, restored.sets.single().repsMax)
        assertEquals(10, restored.sets.single().rir)
        assertEquals(decoded, ProgramCodec.decode(ProgramCodec.encode(decoded)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidRepRangeRejectedOnImport() {
        val p =
            TrainingProgram(
                name = "Invalid",
                days =
                    listOf(
                        ProgramDay(
                            exercises =
                                listOf(
                                    PlannedExercise(
                                        exerciseId = "press",
                                        cycles =
                                            List(7) {
                                                CycleTarget(
                                                    sets =
                                                        listOf(SetTarget(repsMin = 10, repsMax = 5))
                                                )
                                            },
                                    )
                                )
                        )
                    ),
            )
        ProgramCodec.decode(ProgramCodec.encode(p))
    }

    @Test(expected = IllegalArgumentException::class)
    fun incompleteCyclesRejectedOnImport() {
        val p =
            TrainingProgram(
                name = "Invalid",
                days =
                    listOf(
                        ProgramDay(
                            exercises =
                                listOf(
                                    PlannedExercise(
                                        exerciseId = "press",
                                        cycles = listOf(CycleTarget()),
                                    )
                                )
                        )
                    ),
            )
        ProgramCodec.decode(ProgramCodec.encode(p))
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateExerciseIdsRejectedBeforeRendering() {
        val e = PlannedExercise(exerciseId = "press")
        ProgramCodec.decode(
            ProgramCodec.encode(
                TrainingProgram(
                    name = "Invalid",
                    days = listOf(ProgramDay(exercises = listOf(e, e))),
                )
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateProgramIdsRejectedBeforeRendering() {
        val p = TrainingProgram(name = "Invalid")
        DataCodec.decode(DataCodec.encode(AppData(programs = listOf(p, p))))
    }
}
