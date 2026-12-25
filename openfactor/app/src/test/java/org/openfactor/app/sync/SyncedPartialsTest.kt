package org.openfactor.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A phone that has not been updated sends a workout back without the partial reps it never knew about. */
class SyncedPartialsTest {
    private fun set(id: String, reps: Int, partials: Int?) = LoggedSet(id = id, weightKg = 40.0, reps = reps, partialReps = partials, completed = true)
    private val mine = Workout(id = "w", name = "Pull", startedAt = 1, finishedAt = 2,
        exercises = listOf(SessionExercise(id = "e", exerciseId = "row", sets = listOf(set("a", 8, 3), set("b", 8, 2), set("c", 8, null)))))
    private fun sent(change: (JSONObject) -> Unit) = DataCodec.workoutDocument(mine).also(change).toString()
    private fun JSONObject.sets() = syncedSets()

    @Test fun anOlderPhoneDoesNotEraseThem() {
        val body = sent { workout -> workout.put("name", "Back"); workout.sets().forEach { it.remove("partialReps") } }
        assertEquals(mine.copy(name = "Back"), decodeSyncedWorkout(body, "w", mine))
        assertEquals("a phone without the workout takes it as it is", listOf(null, null, null), decodeSyncedWorkout(body, "w")!!.exercises[0].sets.map { it.partialReps })
    }

    @Test fun theyStayWithTheirOwnExercise() {
        val two = mine.copy(exercises = listOf(SessionExercise(id = "e", exerciseId = "row", sets = listOf(set("s", 8, 3))), SessionExercise(id = "f", exerciseId = "curl", sets = listOf(set("s", 8, null)))))
        val body = DataCodec.workoutDocument(two).also { workout -> workout.syncedSets().forEach { it.remove("partialReps") } }.toString()
        assertEquals(two, decodeSyncedWorkout(body, "w", two))
    }

    @Test fun whatWasRemovedOnPurposeStaysRemoved() {
        val body = sent { workout ->
            workout.sets()[0].put("partialReps", JSONObject.NULL)
            workout.sets()[1].apply { remove("partialReps"); put("reps", 6) }
        }
        assertEquals("said to be gone, and gone with the reps they followed", listOf(null, null, null), decodeSyncedWorkout(body, "w", mine)!!.exercises[0].sets.map { it.partialReps })
        assertNull(decodeSyncedWorkout("null", "w", mine))
    }

    @Test fun aPageFromTheServerKeepsThemInTheHistory() {
        val body = sent { workout -> workout.put("name", "Back"); workout.sets().forEach { it.remove("partialReps") } }
        val page = SyncPage("session", listOf(RecordChange("w", 2, body, Decision.ACCEPT)), 1)
        assertEquals(listOf(mine.copy(name = "Back")), page.merged(AppData(history = listOf(mine))))
    }
}
