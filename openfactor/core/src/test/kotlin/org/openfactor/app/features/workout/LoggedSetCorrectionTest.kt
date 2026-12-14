package org.openfactor.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class LoggedSetCorrectionTest {
    private val metrics = listOf(SetMetric.WEIGHT, SetMetric.REPS)
    private val bench = Exercise("bench", "Bench press", "Chest", "Barbell")

    private fun backspace(text: String) = keypadEdit(KeypadEdit(text, replace = false), KeypadKey.Backspace, SetMetric.REPS, pounds = false).text
    private fun digit(text: String, d: Int) = keypadEdit(KeypadEdit(text, replace = false), KeypadKey.Digit(d), SetMetric.REPS, pounds = false).text

    @Test fun correctingALoggedSetThroughEmptyKeepsItLogged() {
        val logged = LoggedSet(id = "s", weightKg = 60.0, reps = 8, completed = true)
        // The keypad path: Backspace to empty, then type the corrected value.
        val emptied = logged.withTypedActual(SetMetric.REPS, backspace("8"), pounds = false)
        assertTrue(emptied.completed)
        assertNull(emptied.reps)
        assertTrue(emptied.needsCorrection(metrics))
        assertEquals(listOf(SetMetric.REPS), emptied.invalidMetrics(metrics))
        // A transient invalid value ("0" reps) is also an error, not an un-log.
        val zero = emptied.withTypedActual(SetMetric.REPS, digit("", 0), pounds = false)
        assertTrue(zero.completed && zero.needsCorrection(metrics))
        val fixed = zero.withTypedActual(SetMetric.REPS, digit("", 9), pounds = false)
        assertEquals(LoggedSet(id = "s", weightKg = 60.0, reps = 9, completed = true), fixed)
        assertFalse(fixed.needsCorrection(metrics))
        // An unlogged set is never "needing correction"; it is simply not ready.
        assertFalse(LoggedSet().needsCorrection(metrics))
    }

    @Test fun correctionsNameTheExerciseRowAndValue() {
        val entry = SessionExercise(id = "e", exerciseId = "bench", sets = listOf(
            LoggedSet(id = "w", warmup = true, weightKg = 20.0, reps = 10, completed = true),
            LoggedSet(id = "a", weightKg = 60.0, reps = 8, completed = true),
            LoggedSet(id = "b", weightKg = null, reps = null, completed = true),
            LoggedSet(id = "c", weightKg = null, reps = 8, completed = false),
        ))
        val corrections = entry.setCorrections(metrics, "Bench Press")
        assertEquals(listOf("b"), corrections.map { it.setId })
        assertEquals("Bench Press · Set 2 is logged without valid weight and reps. Enter it or mark the set incomplete.", corrections.single().message)
        assertEquals("Warm-up 1", entry.rowLabel("w"))
        val workout = Workout(name = "Push", exercises = listOf(entry, entry.copy(id = "e2", sets = listOf(LoggedSet(id = "x", weightKg = 50.0, completed = true)))))
        val all = workout.setCorrections({ metrics }, { "Bench Press" })
        assertEquals(listOf("b", "x"), all.map { it.setId })
        assertTrue(all.finishBlockedMessage()!!.endsWith("1 more logged set needs the same."))
        assertNull(emptyList<SetCorrection>().finishBlockedMessage())
    }

    @Test fun logAllAndEffortWaitForTheCorrection() {
        val entry = SessionExercise(id = "e", exerciseId = "bench", sets = listOf(
            LoggedSet(id = "a", weightKg = 60.0, reps = 8, completed = true),
            LoggedSet(id = "b", weightKg = 60.0, reps = null, completed = true),
            LoggedSet(id = "c", weightKg = 60.0, reps = 8),
        ))
        // "Log all" would report the exercise done around an invalid log.
        assertFalse(entry.canLogAllSets(metrics))
        val done = entry.copy(sets = entry.sets.map { it.copy(completed = true) })
        // Mid-correction, the effort question never falls back to an earlier set.
        val editingLast = done.copy(sets = done.sets.map { if (it.id == "c") it.copy(reps = null) else it.copy(reps = 8) })
        assertNull(editingLast.lastEffortSet(metrics))
        assertEquals("c", editingLast.copy(sets = editingLast.sets.map { it.copy(reps = 8) }).lastEffortSet(metrics)?.id)
    }

    @Test fun editingALoggedSetNeverRestartsRestOrAdvancesAndFinishRefusesInvalidLogs() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val first = SessionExercise(id = "e1", exerciseId = "bench", sets = listOf(LoggedSet(id = "s1", weightKg = 60.0, reps = 8)))
            val second = SessionExercise(id = "e2", exerciseId = "bench", sets = listOf(LoggedSet(id = "s2", weightKg = 60.0, reps = 8)))
            var now = 1_000L
            var writes = 0
            val commands = WorkoutCommands(
                AppData(active = Workout(id = "w", name = "Push", startedAt = 0, exercises = listOf(first, second), selectedExerciseId = "e1")),
                scope, write = { writes++ }, catalog = { listOf(bench) }, nowMillis = { now },
            )
            commands.toggleSetCompletion("e1", "s1")
            val logged = commands.data.value.active!!
            assertEquals("e2", logged.selectedExerciseId)
            assertEquals(1_000L + 120_000L, logged.restUntil)
            commands.selectExercise("e1")
            commands.clearRest()
            now = 50_000L
            // Backspace through empty, then the corrected value: the row stays logged throughout.
            commands.editSet("e1", "s1") { it.withTypedActual(SetMetric.REPS, "", pounds = false) }
            val emptied = commands.data.value.active!!
            assertTrue(emptied.exercises[0].sets.single().completed)
            assertEquals(0L, emptied.restUntil)
            assertEquals("e1", emptied.selectedExerciseId)
            assertNull(commands.finish())
            assertNotNull(commands.data.value.active)
            commands.editSet("e1", "s1") { it.withTypedActual(SetMetric.REPS, "10", pounds = false) }
            val fixed = commands.data.value.active!!
            assertEquals(LoggedSet(id = "s1", weightKg = 60.0, reps = 10, completed = true), fixed.exercises[0].sets.single())
            assertEquals(0L, fixed.restUntil)
            assertEquals("e1", fixed.selectedExerciseId)
            assertEquals("w", commands.finish())
            assertEquals(10, commands.data.value.history.single().exercises[0].sets.single().reps)
        } finally { scope.cancel() }
    }
}
