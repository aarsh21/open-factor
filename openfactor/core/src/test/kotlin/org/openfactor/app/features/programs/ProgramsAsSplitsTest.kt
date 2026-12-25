package org.openfactor.app.features.programs

import org.junit.Assert.*
import org.junit.Test
import org.openfactor.app.*

class ProgramsAsSplitsTest {
    private fun sets(count: Int, min: Int? = 8, max: Int? = 12, rir: Int? = null) = List(count) { SetTarget(repsMin = min, repsMax = max, rir = rir) }
    private fun entry(exercise: String, vararg cycles: CycleTarget) = PlannedExercise(exerciseId = exercise, cycles = cycles.toList())
    private fun day(id: String, vararg entries: PlannedExercise) = ProgramDay(id, "Day $id", exercises = entries.toList())
    private fun program(id: String, vararg days: ProgramDay, weeks: Int = 1) = TrainingProgram(id, "Plan $id", days = days.toList(), cycleCount = weeks)

    @Test fun everyProgramBecomesASplitAndTheActiveOneLeads() {
        val mine = Routine("mine", "Mine", listOf("row"))
        val old = program("old", day("a", entry("bench", CycleTarget(sets(3, 5, 8), restSeconds = 150))))
        val active = program("active", day("b", entry("squat", CycleTarget(sets(4)))), day("rest"), day("c", entry("row", CycleTarget(sets(2)))))
        val before = AppData(routines = listOf(mine), templateSplits = listOf(TemplateSplit("s", "Kept", listOf("mine", null, null, null, null, null, null))),
            programs = listOf(old, active), activeProgramId = "active")
        val after = before.withProgramsAsSplits()
        assertEquals(listOf("active", "s", "old"), after.templateSplits.map { it.id })
        assertEquals(listOf("b", null, "c", null, null, null, null), after.templateSplits.first().days)
        assertEquals(setOf("mine", "a", "b", "c"), after.routines.map { it.id }.toSet())
        assertEquals(TemplateExercise("bench", 3, 5, 8, 150), after.routines.single { it.id == "a" }.prescriptions.single())
        assertTrue(after.routines.all { it.validationError() == null })
        assertNull(after.activeProgramId)
        assertEquals("the originals stay in the data", listOf("old", "active"), after.programs.map { it.id })
        assertEquals(after, DataCodec.decode(DataCodec.encode(after)))
    }

    @Test fun convertingAgainChangesNothingEvenAfterTheSplitIsDeleted() {
        val once = AppData(programs = listOf(program("p", day("a", entry("bench", CycleTarget(sets(3))))))).withProgramsAsSplits()
        assertSame(once, once.withProgramsAsSplits())
        val deleted = once.copy(routines = emptyList(), templateSplits = emptyList())
        assertSame(deleted, deleted.withProgramsAsSplits())
        assertSame(deleted.programs, DataCodec.decode(DataCodec.encode(deleted)).let { restored -> assertEquals(deleted, restored.withProgramsAsSplits()); deleted.programs })
        val empty = AppData()
        assertSame(empty, empty.withProgramsAsSplits())
    }

    @Test fun anUnsavedDraftIsKeptToo() {
        val draft = program("draft", day("a", entry("bench", CycleTarget(sets(3)))))
        val after = AppData(programDraft = draft).withProgramsAsSplits()
        assertNull(after.programDraft)
        assertEquals(listOf("draft"), after.templateSplits.map { it.id })
        assertEquals(listOf(draft.copy(asSplit = true)), after.programs)
        // A draft of a saved program changes nothing that was saved.
        val saved = program("p", day("a", entry("bench", CycleTarget(sets(3)))))
        val both = AppData(programs = listOf(saved), programDraft = saved.copy(name = "Half done")).withProgramsAsSplits()
        assertEquals("Plan p", both.templateSplits.single().name)
        assertNull(both.programDraft)
    }

    @Test fun moreThanAWeekGivesUpRestDaysAndThenTakesAnotherWeek() {
        val days = (1..9).map { day("d$it", entry("bench", CycleTarget(sets(1)))) }
        val after = AppData(programs = listOf(program("p", *(days.take(3) + day("rest") + days.drop(3)).toTypedArray()))).withProgramsAsSplits()
        assertEquals(listOf("p", "p-2"), after.templateSplits.map { it.id })
        assertEquals(listOf("Plan p", "Plan p 2"), after.templateSplits.map { it.name })
        assertEquals((1..9).map { "d$it" }, after.templateSplits.flatMap { it.days }.filterNotNull())
        assertTrue(after.templateSplits.all { it.days.size == 7 })
        assertEquals(after, DataCodec.decode(DataCodec.encode(after)))
    }

    @Test fun weeksThatDifferAndEffortGoIntoTheNote() {
        val changing = program("p", day("a", entry("bench", CycleTarget(sets(3, 6, 8, 2)), CycleTarget(skip = true), CycleTarget(sets(1, 5, 5) + sets(2, 8, 10)))), weeks = 3)
        val target = AppData(programs = listOf(changing)).withProgramsAsSplits().routines.single().prescriptions.single()
        assertEquals(3, target.sets)
        assertTrue(target.note, target.note.lines().size == 3 && "3 × 6–8, 2 RIR" in target.note && target.note.lines()[1].endsWith("skip") && target.note.endsWith("1 × 5, 2 × 8–10"))
        val same = program("q", day("b", entry("bench", CycleTarget(sets(3)), CycleTarget(sets(3)))), weeks = 2)
        assertEquals("", AppData(programs = listOf(same)).withProgramsAsSplits().routines.single().prescriptions.single().note)
    }

    @Test fun anExerciseThatComesTwiceIsOneEntryWithTheSetsOfBoth() {
        val twice = program("p", day("a", entry("bench", CycleTarget(sets(3, 5, 5))), entry("row", CycleTarget(sets(2))), entry("bench", CycleTarget(sets(2, 10, 12)))))
        val template = AppData(programs = listOf(twice)).withProgramsAsSplits().routines.single()
        assertEquals(listOf("bench", "row"), template.exerciseIds)
        assertEquals(TemplateExercise("bench", 5, 5, 12, template.prescriptions.first().restSeconds, template.prescriptions.first().note), template.prescriptions.first())
        assertNull(template.validationError())
    }

    @Test fun aProgramWithoutWorkoutsLeavesNoEmptySplit() {
        val after = AppData(programs = listOf(program("p", day("a")))).withProgramsAsSplits()
        assertTrue(after.templateSplits.isEmpty() && after.routines.isEmpty())
        assertTrue(after.programs.single().asSplit)
    }

    @Test fun workoutsDoneFromAProgramSayWhatIsNext() {
        val done = Workout(id = "w", name = "Day a", startedAt = 1000, finishedAt = 2000, programId = "p", programDayId = "a",
            exercises = listOf(SessionExercise(exerciseId = "bench", sets = listOf(LoggedSet(completed = true, reps = 5, weightKg = 50.0)))))
        val plan = program("p", day("a", entry("bench", CycleTarget(sets(3)))), day("b", entry("row", CycleTarget(sets(3)))))
        val after = AppData(programs = listOf(plan), activeProgramId = "p", history = listOf(done)).withProgramsAsSplits()
        assertEquals("b", after.upNext()?.routine?.id)
        assertEquals(done, after.copy(history = listOf(done)).rotation()?.let { after.history.single() })
    }
}
