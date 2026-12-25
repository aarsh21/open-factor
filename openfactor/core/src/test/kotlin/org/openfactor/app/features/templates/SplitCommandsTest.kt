package org.openfactor.app.features.templates

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.*
import org.junit.Test
import org.openfactor.app.*

class SplitCommandsTest {
    private val push = Routine("push", "Push", listOf("bench"))
    private val pull = Routine("pull", "Pull", listOf("row"))
    private val old = TemplateSplit("old", "Old", listOf("push", null, null, null, null, null, null))
    private fun client(data: AppData) = WorkoutCommands(data, CoroutineScope(SupervisorJob()), write = {})
    private fun week(vararg days: String?) = days.toList() + List(7 - days.size) { null }

    @Test fun aNewSplitLeadsAndIsNamedAfterItsWorkouts() {
        val commands = client(AppData(routines = listOf(push, pull), templateSplits = listOf(old)))
        assertNull(commands.saveSplit(TemplateSplit("new", "  ", week("push", "pull", null, "push"))))
        assertEquals(listOf("new", "old"), commands.data.value.templateSplits.map { it.id })
        assertEquals("Push / Pull", commands.data.value.templateSplits.first().name)
        assertNull(commands.saveSplit(TemplateSplit("old", "Renamed", week("pull"))))
        assertEquals("an edited one stays where it is", listOf("new", "old"), commands.data.value.templateSplits.map { it.id })
        assertEquals("Renamed", commands.data.value.templateSplits.last().name)
        assertEquals(commands.data.value, DataCodec.decode(DataCodec.encode(commands.data.value)))
    }

    @Test fun whatCannotBeASplitIsRefusedAndChangesNothing() {
        val commands = client(AppData(routines = listOf(push)))
        val before = commands.data.value
        for (split in listOf(TemplateSplit("a", "Rest", week()), TemplateSplit("a", "Gone", week("deleted")), TemplateSplit("a", "x".repeat(81), week("push")),
            TemplateSplit("a", "Short", listOf("push")))) assertNotNull("$split", commands.saveSplit(split))
        assertEquals(before, commands.data.value)
        val long = List(6) { Routine("r$it", "A very long template name $it", listOf("bench")) }
        assertTrue(splitNameFor(long.map { it.id }, long).length <= SPLIT_NAME_LIMIT)
    }

    @Test fun deletingASplitKeepsItsTemplatesAndUndoPutsItBack() {
        val start = AppData(routines = listOf(push, pull), templateSplits = listOf(old, TemplateSplit("b", "B", week("push", "pull"))))
        val commands = client(start)
        val removal = commands.deleteSplit("b")!!
        assertEquals(start.copy(templateSplits = listOf(old)), commands.data.value)
        assertTrue(commands.undoSplitRemoval(removal))
        assertEquals(start, commands.data.value)
        assertFalse("only once", commands.undoSplitRemoval(removal))
        assertNull(commands.deleteSplit("unknown"))
        commands.deleteSplit("b")
        commands.deleteRoutine("pull")
        assertTrue(commands.undoSplitRemoval(removal))
        assertEquals("a template deleted meanwhile is a rest day", week("push"), commands.data.value.templateSplits.last().days)
    }

    @Test fun deletingATemplateLeavesARestDay() {
        val commands = client(AppData(routines = listOf(push, pull), templateSplits = listOf(old, TemplateSplit("b", "B", week("push", "pull")))))
        commands.deleteRoutine("push")
        assertEquals(listOf(TemplateSplit("b", "B", week(null, "pull"))), commands.data.value.templateSplits)
    }

    @Test fun undoPutsATemplateBackOnItsDaysButNotOnOnesThatWereUsedSince() {
        val start = AppData(routines = listOf(push, pull), templateSplits = listOf(old, TemplateSplit("b", "B", week("push", "pull", "push"))))
        val commands = client(start)
        val removal = commands.deleteRoutine("push")!!
        assertEquals(listOf("b"), commands.data.value.templateSplits.map { it.id })
        assertTrue(commands.undoRoutineRemoval(removal))
        assertEquals(start, commands.data.value)
        assertFalse("only once", commands.undoRoutineRemoval(removal))
        assertNull(commands.deleteRoutine("unknown"))
        val again = commands.deleteRoutine("push")!!
        commands.saveSplit(TemplateSplit("b", "Mine now", week("pull", "pull")))
        assertTrue(commands.undoRoutineRemoval(again))
        assertEquals(listOf(old, TemplateSplit("b", "Mine now", week("pull", "pull", "push"))), commands.data.value.templateSplits)
    }

    @Test fun undoingARenameRestoresEvenANameThatIsTooLongToType() {
        val long = Workout(id = "w", name = "x".repeat(120), startedAt = 1, finishedAt = 2)
        val commands = client(AppData(history = listOf(long)))
        commands.renameWorkout("w", "Short")
        commands.undoRename("w", "Short", long.name)
        assertEquals(long, commands.data.value.history.single())
        commands.renameWorkout("w", "Short"); commands.renameWorkout("w", "Later")
        commands.undoRename("w", "Short", long.name)
        assertEquals("a later name is not undone", "Later", commands.data.value.history.single().name)
    }

    @Test fun aSavedWorkoutTakesItsNewNameEverywhere() {
        val done = Workout(id = "w", name = "Upper", startedAt = 1, finishedAt = 2, exercises = listOf(SessionExercise(exerciseId = "bench")))
        val commands = client(AppData(history = listOf(done, done.copy(id = "other")), pastWorkoutEdit = PastWorkoutEdit(done, done)))
        commands.renameWorkout("w", "  Chest day ")
        assertEquals(listOf("Chest day", "Upper"), commands.data.value.history.map { it.name })
        assertEquals(PastWorkoutEdit(done.copy(name = "Chest day"), done.copy(name = "Chest day")), commands.data.value.pastWorkoutEdit)
        commands.renameWorkout("w", "   ")
        assertEquals("Chest day", commands.data.value.history.first().name)
        commands.renameWorkout("w", "x".repeat(300))
        assertEquals(WORKOUT_NAME_LIMIT, commands.data.value.history.first().name.length)
    }
}
