package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class HistoryBoundaryTest {
    @Test fun setupAcrossMidnightDoesNotMoveTheEarlierWeighIn() {
        val day = LocalDate.of(2026, 12, 22)
        val old = ScaleWeightRecord(date = day, weightKg = 80.0, bodyFatPercent = 18.0)
        val data = AppData(scaleWeights = listOf(old))
        val draft = data.profileSetupDraft(day).copy(weightEdited = true, weightText = "78")
        val saved = data.copy(onboarding = data.onboarding.copy(profileDraft = draft))
        val reopened = DataCodec.decode(DataCodec.encode(saved))
        val next = reopened.withProfileSetup(reopened.onboarding.profileDraft!!, day.plusDays(1)).scaleWeights
        assertEquals(old, next.single { it.date == day })
        assertNull(next.single { it.date != day }.bodyFatPercent)
        assertEquals(old.copy(weightKg = 78.0), data.withProfileSetup(draft, day).scaleWeights.single())
    }

    @Test fun syncedActualsCanBeEditedWithoutTheCustomCatalog() {
        for (set in listOf(LoggedSet(durationSeconds = 60.0), LoggedSet(distanceMeters = 500.0), LoggedSet(assistanceKg = 5.0, reps = 8))) {
            val entry = SessionExercise(exerciseId = "custom", exerciseName = "My exercise", sets = listOf(set.copy(completed = true)))
            val workout = Workout(name = "Test", startedAt = 100, finishedAt = 200, exercises = listOf(entry))
            val synced = DataCodec.decodeHistory("[${DataCodec.workoutDocument(workout)}]").single()
            assertNull(synced.copy(notes = "Edited").pastEditError(emptyList()))
            val commands = WorkoutCommands(AppData(history = listOf(synced)), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), {})
            commands.repeatWorkout(workout.id)
            val active = commands.data.value.active!!
            val repeated = DataCodec.decodeHistory(DataCodec.encodeHistory(listOf(active))).single().exercises.single()
            assertEquals("My exercise", repeated.exerciseName)
            assertEquals(entry.metrics(null), repeated.metrics(null))
            assertNull(repeated.sets.single().durationSeconds)
            assertEquals(false, DataCodec.workoutDocument(active).toString().contains("fallbackMetrics"))
            commands.toggleSetCompletion(repeated.id, repeated.sets.single().id, set.copy(completed = true))
            assertEquals(active.id, commands.finish())
        }
    }
}
