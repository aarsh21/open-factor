package org.openfactor.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class WorkflowTransitionsTest {
    private fun commands(data: AppData) = WorkoutCommands(data, CoroutineScope(Dispatchers.Default), {})

    @Test fun aDraftSurvivesAnotherSessionAndRejectsAnOldStartOrDiscard() {
        val draft = WorkoutDraft(name = "Today")
        val commands = commands(AppData(workoutDraft = draft))
        commands.start()
        assertEquals(DraftPhase.WAITING_FOR_SESSION, commands.data.value.draftPhase)
        assertFalse(commands.startWorkoutDraft(draft))
        commands.discard()
        commands.editWorkoutDraft { it.copy(name = "Updated") }
        commands.discardWorkoutDraft(draft)
        assertFalse(commands.startWorkoutDraft(draft))
        assertEquals(DraftPhase.READY, commands.data.value.draftPhase)
        assertTrue(commands.startWorkoutDraft(commands.data.value.workoutDraft))
        assertEquals("Updated", commands.data.value.active?.name)
        assertEquals(DraftPhase.ABSENT, commands.data.value.draftPhase)
    }

    @Test fun aStaleSummaryCannotRemoveOrRepeatAReplacement() {
        val old = Workout(name = "Week 1", finishedAt = 100L, startedAt = 20L)
        val newer = old.copy(notes = "Corrected")
        val commands = commands(AppData(history = listOf(newer)))
        commands.deleteWorkout(old.id, old)
        assertFalse(commands.openFromHistory(old))
        assertEquals(listOf(newer), commands.data.value.history)
        assertEquals(HistoryAction.REPEAT, commands.data.value.historyAction(newer))
        assertTrue(commands.openFromHistory(newer))
        val active = commands.data.value.active
        assertEquals(HistoryAction.RESUME, commands.data.value.historyAction(newer))
        assertTrue(commands.openFromHistory(newer))
        assertSame(active, commands.data.value.active)
    }

    @Test fun theRightSideOfAMyoComponentBelongsToItsRoot() {
        val right = LoggedSet(pairId = "left", segmentOf = "root", side = SetSide.RIGHT, kind = SetKind.MYO)
        assertEquals(SetRole.COMPONENT_RIGHT, right.role)
        assertEquals("root", right.logicalRootId)
        assertEquals("left", right.componentId)
    }

    @Test fun completingASupersetTakesPriorityOverTheNextOrdinaryExercise() {
        val a = SessionExercise(exerciseId = "a", supersetId = "pair", sets = listOf(LoggedSet(completed = true)))
        val b = SessionExercise(exerciseId = "b")
        val c = SessionExercise(exerciseId = "c", supersetId = "pair")
        val w = Workout(name = "Test", exercises = listOf(a,b,c))
        val prefs = Preferences(supersetAutoNext = true, exerciseAutoNext = true)
        assertEquals(NextExercise.Superset(c.id), w.nextAfterSet(0, true, prefs))
        assertEquals(NextExercise.Unfinished(b.id), w.nextAfterSet(0, false, prefs))
        assertEquals(NextExercise.Stay, w.nextAfterSet(1, false, prefs))
    }

    @Test fun heavierValuesAndCompletedSetsRetireTheCue() {
        val last = LoggedSet(completed = true, targetRepsMax = 8, reps = 8, weightKg = 70.0)
        val set = LoggedSet(weightKg = 72.5)
        val se = SessionExercise(exerciseId = "a", sets = listOf(set))
        val paired = mapOf(set.id to last)
        assertEquals(LoadCue.ALREADY_HEAVIER, se.loadCue(listOf(last), paired))
        assertEquals(LoadCue.LOGGED, se.copy(sets = listOf(set.copy(completed = true))).loadCue(listOf(last), paired))
    }

    @Test fun noHistoryStartsInTheFirstSplitEvenWhenOnlyAnotherSplitHasRestDays() {
        val first = Routine(name = "First", exerciseIds = listOf("press"))
        val other = Routine(name = "Other", exerciseIds = listOf("row"))
        val splits = listOf(
            TemplateSplit(name = "Daily", days = List(7) { first.id }),
            TemplateSplit(name = "Alternate", days = listOf(other.id, null)),
        )
        val data = AppData(routines = listOf(first, other), templateSplits = splits)
        assertEquals(first, data.upNext()?.routine)
    }

    @Test fun rotationAndMigrationUseTheSurvivingTemplates() {
        val legacy = Routine(name = "A", exerciseIds = listOf("one"))
        val duplicate = Routine(name = "B", exerciseIds = listOf("two", "two"))
        val data = AppData(routines = listOf(legacy, duplicate))
        assertEquals(legacy, data.rotation()?.next?.routine)
        assertEquals(PrescriptionSource.LEGACY_REPEATED, duplicate.prescriptionSource)
        assertThrows(IllegalArgumentException::class.java) { data.withTemplateNote(duplicate.id, "two", "note") }
        val edited = data.withTemplateNote(legacy.id, "one", "note")
        assertEquals(PrescriptionSource.EXPLICIT, edited.routines.first().prescriptionSource)
        val planned = PlannedExercise(exerciseId = "one")
        val first = ProgramDeload.FIRST
        assertEquals(DeloadSelection.MissingMetrics, planned.deloadSelection(first, null))
        val override = CycleTarget(skip = true)
        assertEquals(DeloadSelection.Override(override), planned.copy(deloadTargets = mapOf(first to override)).deloadSelection(first, null))
    }
}
