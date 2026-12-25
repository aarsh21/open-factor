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

    @Test fun aWorkoutThatComesTwiceAWeekIsToldApartByTheOneBeforeIt() {
        val split = TemplateSplit(name = "Mine", days = listOf("push", "pull", "push", "legs", null, null, null))
        fun after(vararg done: String) = AppData(routines = all, templateSplits = listOf(split), history = done.mapIndexed { at, id -> trained(id, at + 1L) }.reversed()).upNext()?.routine
        assertEquals(pull, after("push"))
        assertEquals(push, after("push", "pull"))
        assertEquals(legs, after("push", "pull", "push"))
        assertEquals(push, after("push", "pull", "push", "legs"))
        assertEquals(pull, after("push", "pull", "push", "legs", "push"))
    }

    @Test fun aDayTheyPickedIsTheDayTheyAreOn() {
        val split = TemplateSplit("s", "Mine", listOf("push", "pull", "push", "legs", null, null, null))
        val catalog = listOf("bench", "row", "squat").map { Exercise(it, it, "Chest", "Barbell") }
        val started = AppData(routines = all, templateSplits = listOf(split)).withStartedRoutine("push", catalog, 5, "s", 2)
        val done = started.active!!.let { it.copy(finishedAt = 9, exercises = it.exercises.map { entry -> entry.copy(sets = entry.sets.map { set -> set.copy(completed = true, reps = 5) }) }) }
        val after = started.copy(active = null, history = listOf(done))
        assertEquals(legs, after.upNext()?.routine)
        assertEquals(legs, DataCodec.decode(DataCodec.encode(after)).upNext()?.routine)
        assertEquals("that day is another one now", pull, after.copy(templateSplits = listOf(split.copy(days = listOf("legs", "push", "pull", null, null, null, null)))).upNext()?.routine)
        assertEquals("a later workout says more", push, after.copy(history = listOf(trained("legs", 20), done)).upNext()?.routine)
    }

    @Test fun aSplitThatWasJustChosenComesNextUntilATemplateIsTrained() {
        val old = TemplateSplit("old", "Old", listOf("push", "pull", null, null, null, null, null))
        val chosen = TemplateSplit("new", "New", listOf("legs", null, null, null, null, null, null))
        val data = AppData(routines = all, templateSplits = listOf(old, chosen), history = listOf(trained("push", 1)), nextSplitId = "new")
        assertEquals(legs, data.upNext()?.routine)
        assertEquals("a rest day is not where they were", legs, data.copy(history = emptyList()).upNext()?.routine)
        assertEquals(pull, data.copy(nextSplitId = "deleted").upNext()?.routine)
        val commands = WorkoutCommands(data, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()), write = {})
        commands.update { it.copy(active = trained("pull", 5).copy(finishedAt = null)) }
        assertEquals(true, commands.finish() != null)
        assertNull(commands.data.value.nextSplitId)
        assertEquals("they went on with the old one", push, commands.data.value.upNext()?.routine)
    }

    @Test fun aSingleTemplateRepeats() =
        assertEquals(push, AppData(routines = listOf(push), history = listOf(trained("push", 1))).upNext()?.routine)
}
