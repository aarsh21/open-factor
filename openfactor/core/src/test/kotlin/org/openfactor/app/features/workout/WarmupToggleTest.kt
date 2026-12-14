package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

/** The past-workout editor and the live logger share one warm-up toggle; it never creates new set shapes. */
class WarmupToggleTest {
    @Test fun myoSetMarkedWarmupThenWorkingNeverGainsABlankComponent() {
        val myo = SessionExercise(exerciseId = "press", sets = listOf(LoggedSet(id = "root", weightKg = 40.0, reps = 12, completed = true)))
            .withSetKind("root", SetKind.MYO)
        assertEquals(2, myo.sets.size)
        val warm = myo.withWarmupToggled("root")
        assertEquals(listOf("root"), warm.sets.map { it.id })
        assertTrue(warm.sets.single().warmup)
        assertEquals(SetKind.STANDARD, warm.sets.single().kind)
        val working = warm.withWarmupToggled("root")
        assertEquals(listOf(LoggedSet(id = "root", weightKg = 40.0, reps = 12, completed = true)), working.sets)
        working.validateSetLinks()
    }

    @Test fun failureAndLegacyMyoWarmupsBecomeStandardAndSidesMoveTogether() {
        val failure = SessionExercise(exerciseId = "press", sets = listOf(LoggedSet(id = "f", kind = SetKind.FAILURE, rir = 0)))
        assertEquals(SetKind.STANDARD, failure.withWarmupToggled("f").sets.single().kind)
        // Older data could hold a Myo warm-up; returning it to working must not add a component.
        val legacy = SessionExercise(exerciseId = "press", sets = listOf(LoggedSet(id = "m", kind = SetKind.MYO, warmup = true)))
        val restored = legacy.withWarmupToggled("m")
        assertEquals(listOf(LoggedSet(id = "m", kind = SetKind.STANDARD, warmup = false)), restored.sets)
        val sides = SessionExercise(exerciseId = "press", sets = listOf(LoggedSet(id = "l"))).withSplitSides()
        val right = sides.sets.first { it.side == SetSide.RIGHT }.id
        val warmSides = sides.withWarmupToggled(right)
        assertTrue(warmSides.sets.all { it.warmup })
        warmSides.validateSetLinks()
        assertSame(sides, sides.withWarmupToggled("missing"))
    }
}
