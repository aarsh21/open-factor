package org.openfactor.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class RepeatWorkoutTest {
    private val warmup = LoggedSet(weightKg = 20.0, reps = 12, warmup = true, completed = true)
    private val work = LoggedSet(weightKg = 65.5, reps = 7, partialReps = 2, rir = 1, completed = true)
    private val entry = SessionExercise(exerciseId = "bench", sets = listOf(warmup, work))
    private val saved = Workout(name = "Push", startedAt = 10, finishedAt = 20, exercises = listOf(entry))

    @Test fun repeatingAnOlderDayKeepsItsOwnHintsUntilConfirmed() {
        val newer = saved.copy(id = "newer", startedAt = 30, finishedAt = 40, exercises = listOf(
            entry.copy(sets = listOf(work.copy(weightKg = 90.0))),
        ))
        val commands = WorkoutCommands(AppData(history = listOf(newer, saved)), CoroutineScope(Dispatchers.Unconfined), {})
        commands.repeatWorkout(saved.id)
        val active = commands.data.value.active!!
        val fresh = active.exercises.single()
        assertTrue(fresh.sets.first().warmup)
        assertTrue(fresh.sets.all { it.weightKg == null && it.reps == null && it.rir == null && !it.completed })
        assertEquals(active, DataCodec.decode(DataCodec.encode(commands.data.value)).active)
        assertEquals(active, DataCodec.decodeHistory(DataCodec.encodeHistory(listOf(active)).toByteArray()).single())
        assertFalse(DataCodec.workoutDocument(active).toString().contains("repeatHints"))
        assertNull(commands.finish())
        val hints = fresh.repeatHints!!.associateBy { it.id }
        val (first, last) = fresh.sets
        assertEquals(20.0, hints[first.id]?.weightKg)
        assertEquals(65.5, hints[last.id]?.weightKg)
        commands.toggleSetCompletion(fresh.id, first.id)
        commands.editSet(fresh.id, last.id) { it.copy(weightKg = 67.5) }
        commands.toggleSetCompletion(fresh.id, last.id, hints[last.id])
        assertEquals(active.id, commands.finish())
        val done = commands.data.value.history.first().exercises.single()
        assertNull(done.repeatHints)
        assertEquals(warmup.copy(id = first.id), done.sets.first())
        assertEquals(work.copy(id = last.id, weightKg = 67.5, rir = null), done.sets.last())
        assertEquals(saved, commands.data.value.history.last())
    }

    @Test fun alternatingSidesMyoAndDuplicateEntriesGetIndependentRows() {
        val root = work.copy(kind = SetKind.MYO)
        val extra = root.copy(id = "extra", weightKg = 55.0, segmentOf = root.id)
        val paired = entry.copy(sets = listOf(root, extra)).withSplitSides()
        val old = saved.copy(exercises = listOf(paired.copy(supersetId = "pair"),
            entry.copy(id = "again", supersetId = "pair", sets = listOf(warmup, work.copy(completed = false)))))
        val (first, second) = old.forRepeat(50, setOf("bench"), emptyMap()).exercises
        assertNotEquals("pair", first.supersetId)
        assertEquals(first.supersetId, second.supersetId)
        assertEquals(4, first.validateSetLinks().logicalSets().single().logs.size)
        assertEquals(listOf(65.5, 65.5, 55.0, 55.0), first.repeatHints!!.map { it.weightKg })
        assertEquals(first.sets.map { it.id }, first.repeatHints.map { it.id })
        assertTrue(first.sets.none { row -> paired.sets.any { it.id == row.id } })
        assertEquals(second.sets.first().id, second.repeatHints!!.single().id)
    }
}
