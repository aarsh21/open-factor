package org.openfactor.app

import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class UndoTransitionTest {
    @Test fun undoKeepsTheCorrectedWorkoutClock() {
        for (kind in listOf("remove", "swap")) {
            val entry = SessionExercise(exerciseId = "bench", sets = listOf(LoggedSet(), LoggedSet()))
            val w = Workout(name = "check", startedAt = 100000L, exercises = listOf(entry), restUntil = 180000L)
            val c = WorkoutCommands(AppData(active = w), CoroutineScope(Dispatchers.Default), {})
            val undo: () -> Unit = if (kind == "remove") {
                val u = checkNotNull(c.removeSetWithUndo(entry.id, entry.sets.first().id))
                val action: () -> Unit = { c.undoSetRemoval(u) }
                action
            } else {
                val u = checkNotNull(c.swapExercise(entry.id, "row", SwapScope.TODAY))
                val action: () -> Unit = { c.undoExerciseSwap(u) }
                action
            }
            c.shiftActiveWallClock(w.id, 3600000L)
            val shifted = c.data.value.active!!
            val now = 3760000L
            undo()
            val restored = c.data.value.active!!
            assertEquals(w.exercises, restored.exercises)
            assertEquals(shifted.elapsedSeconds(now), restored.elapsedSeconds(now))
            assertEquals(shifted.restUntil, restored.restUntil)
        }
    }

    @Test fun undoChangesOnlyTheCorrectedServing() {
        val m = WorkoutCommands(AppData(), CoroutineScope(Dispatchers.Default), {})
        val food = m.saveOwnFood(Food("f", "Banana", Nutrients.of(90.0, 1.0, 20.0, 0.0)))
        val day = LocalDate.now()
        val entry = m.logFood(food.serving(), day, Meal.LUNCH)
        val edit = m.saveFoodEdit(food.copy(name = "Banana fruit"), setOf(day))
        m.moveFoodEntry(entry.id, Meal.LUNCH, Meal.DINNER)
        check(edit.food in m.data.value.nutrition.foods)
        m.undoFoodEdit(edit)
        val restored = m.data.value.nutrition.entries.single()
        assertEquals(Meal.DINNER, restored.meal)
        assertEquals(entry.serving, restored.serving)
    }

    @Test fun laterEditsWithdrawUndoAndRejectStaleSheets() {
        val commands = WorkoutCommands(AppData(), CoroutineScope(Dispatchers.Default), {})
        val food = commands.saveOwnFood(Food("f", "Banana", Nutrients.of(90.0, 1.0, 20.0, 0.0)))
        val day = LocalDate.now()
        val entry = commands.logFood(food.serving(), day, Meal.LUNCH)
        val edit = commands.saveFoodEdit(food.copy(name = "Fruit"), setOf(day))
        assertNull(commands.changeFoodEntry(entry, entry.copy(meal = Meal.DINNER)))
        commands.updateFoodEntry(entry)
        val current = commands.data.value
        assertFalse(current.nutrition.canUndoFoodEdit(edit))
        commands.undoFoodEdit(edit)
        assertEquals(current, commands.data.value)
    }

    @Test fun anOldDialogCannotDiscardOrPrepareAReplacement() {
        val replacement = Workout(name = "New", exercises = listOf(SessionExercise(exerciseId = "row",
            sets = listOf(LoggedSet(completed = true, reps = 4, weightKg = 10.0)))))
        val commands = WorkoutCommands(AppData(active = replacement), CoroutineScope(Dispatchers.Default), {})
        assertEquals(FinishStep.Unavailable, commands.prepareFinish("old"))
        commands.discard("old")
        assertEquals(replacement, commands.data.value.active)
        val broken = replacement.copy(exercises = listOf(SessionExercise(exerciseId = "row", sets = listOf(LoggedSet(completed = true)))))
        commands.replaceData(AppData(active = broken))
        assertTrue(commands.prepareFinish(broken.id) is FinishStep.Correct)
        assertNull(commands.finish(expectedWorkoutId = broken.id))
    }

    @Test fun restHasOneDeadlineAndCannotFireAfterFinish() {
        val w = Workout(name = "Rest", startedAt = 1L, restUntil = 500L)
        assertEquals(RestPhase.COUNTING, w.restPhase(499L))
        assertEquals(RestPhase.DUE, w.restPhase(500L))
        assertEquals(RestPhase.OFF, w.copy(restUntil = 0L).restPhase(500L))
        assertEquals(RestPhase.OFF, w.copy(finishedAt = 450L).restPhase(500L))
    }

    @Test fun onlyTheRowThatIsStillOnScreenCanChangeItsCompletion() {
        val set = LoggedSet(weightKg = 60.0, reps = 8)
        val entry = SessionExercise(exerciseId = "bench", sets = listOf(set))
        val workout = Workout(name = "Bench", exercises = listOf(entry))
        val commands = WorkoutCommands(AppData(active = workout), CoroutineScope(Dispatchers.Default), {})
        fun tap(id: String = workout.id, completed: Boolean = false) = commands.commitSet(id, entry.id, set.id, completed, null)
        assertEquals(SetCommit.REJECTED, tap("previous"))
        assertEquals(SetCommit.LOGGED, tap())
        assertEquals(SetCommit.REJECTED, tap())
        assertEquals(SetCommit.UNCHECKED, tap(completed = true))
    }
}
