package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextTest {
    private val push = Routine("push", "Push", listOf("bench"))
    private val pull = Routine("pull", "Pull", listOf("row"))
    private val legs = Routine("legs", "Legs", listOf("squat"))
    private val all = listOf(push, pull, legs)

    private fun trained(routine: String?, at: Long, completed: Boolean = true) = Workout(
        name = "Workout", startedAt = at, finishedAt = at + 1, routineId = routine,
        exercises = listOf(SessionExercise(exerciseId = "bench", sets = listOf(LoggedSet(weightKg = 60.0, reps = 8, completed = completed)))),
    )

    @Test fun nothingToSuggestWithoutTemplates() = assertNull(AppData(history = listOf(trained("gone", 1))).upNext())

    @Test fun startsAtTheTopThenRotatesAndWraps() {
        assertEquals(push, AppData(routines = all).upNext()?.routine)
        assertEquals(pull, AppData(routines = all, history = listOf(trained("push", 1))).upNext()?.routine)
        assertEquals(push, AppData(routines = all, history = listOf(trained("legs", 3), trained("pull", 2))).upNext()?.routine)
    }

    @Test fun usesTheNewestWorkoutWhateverOrderHistoryIsIn() {
        val next = AppData(routines = all, history = listOf(trained("push", 1), trained("pull", 9), trained("legs", 4))).upNext()
        assertEquals(legs, next?.routine)
        assertEquals(4L, next?.last?.startedAt)
    }

    @Test fun freestyleEmptyAndDeletedTemplateWorkoutsDoNotMoveTheRotation() {
        val history = listOf(trained(null, 9), trained("deleted", 8), trained("legs", 7, completed = false), trained("push", 1))
        assertEquals(pull, AppData(routines = all, history = history).upNext()?.routine)
    }

    @Test fun aSplitSuppliesItsOwnOrderAndSkipsRestAndDeletedDays() {
        val split = TemplateSplit(name = "Mine", days = listOf("legs", null, "deleted", "push", null))
        assertEquals(legs, AppData(routines = all, templateSplits = listOf(split)).upNext()?.routine)
        assertEquals(push, AppData(routines = all, templateSplits = listOf(split), history = listOf(trained("legs", 1))).upNext()?.routine)
        assertEquals(legs, AppData(routines = all, templateSplits = listOf(split), history = listOf(trained("push", 1))).upNext()?.routine)
    }

    @Test fun aSingleTemplateRepeats() =
        assertEquals(push, AppData(routines = listOf(push), history = listOf(trained("push", 1))).upNext()?.routine)
}
