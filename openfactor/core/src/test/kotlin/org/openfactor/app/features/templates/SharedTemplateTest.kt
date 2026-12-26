package org.openfactor.app.features.templates

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.*
import org.junit.Test
import org.openfactor.app.*
import java.nio.ByteBuffer

class SharedTemplateTest {
    private val bench = Exercise("bench", "Bench", "Chest", "Bar")
    private val equipment = listOf(EquipmentItem("band", "Band", "Bands & Ropes"))
    private val own = CustomExerciseDraft("Band hold", SetMetric.DURATION, bodyPercent = "22.5",
        primary = listOf("Chest"), secondary = listOf("Triceps"), resistance = listOf(setOf("band")),
        instructions = "personal instructions", alternateNames = "private nickname").toExercise(equipment, "sender-id")
    private val catalog = listOf(bench, own, own.copy(id = "other", name = "Not shared")).associateBy { it.id }
    private val targets = listOf(TemplateExercise(bench.id, 4, 5, 7, 0, "private note"), TemplateExercise(own.id, 2, null, null, null))
    private val routine = Routine("personal-id", "Poussée 🏋", targets.map { it.exerciseId }, targets)
    private val old = Routine("old", "Push", listOf(bench.id))
    private val week = TemplateSplit("one", "My week", listOf("old", null, "old", null, null, null, null))
    private val before = AppData(routines = listOf(old), templateSplits = listOf(week))
    private fun read(bytes: ByteArray = TemplateFile.encode(routine, catalog)) =
        TemplateFile.read(bytes.inputStream(), listOf(bench), equipment)
    private fun client(initial: AppData = before, write: (AppData) -> Unit = {}) =
        WorkoutCommands(initial, CoroutineScope(SupervisorJob()), write, catalog = { listOf(bench) })

    @Test fun workoutCountsSurviveSavingBackupSharingAndStartingWithoutCarryingAnyPerformance() {
        val warmup = LoggedSet(warmup = true, completed = true, weightKg = 30.0, reps = 10)
        val work = LoggedSet(completed = true, weightKg = 65.0, reps = 8, rir = 2, kind = SetKind.MYO)
        val extra = work.copy(id = "mini", segmentOf = work.id)
        val paired = SessionExercise(exerciseId = bench.id, sets = listOf(warmup, work, extra)).withSplitSides()
        val workout = Workout(name = " Push ", notes = "Private", exercises = listOf(paired,
            SessionExercise(exerciseId = own.id, sets = List(3) { LoggedSet() }),
            SessionExercise(exerciseId = bench.id, sets = listOf(LoggedSet())),
        ))
        val expected = listOf(TemplateExercise(bench.id, 2, null, null, null, warmupSets = 1),
            TemplateExercise(own.id, 3, null, null, null))
        val client = client(AppData(active = workout, customExercises = listOf(own)))
        assertNull(client.saveRoutine(workout.asTemplate()))
        assertEquals(workout.id, client.finish(saveTemplate = true))
        val saved = DataCodec.decode(DataCodec.encode(client.data.value)).routines
        assertEquals(2, saved.size)
        for (template in saved) {
            assertEquals("Push", template.name)
            assertEquals(expected, template.prescriptions)
            val file = read(TemplateFile.encode(template, catalog))
            val receiver = client(AppData())
            assertNotNull(receiver.addTemplate(file, TemplatePlacement(null, 2)))
            val week = receiver.data.value.templateSplits.single()
            assertNull(receiver.startRoutine(week.days[2]!!, week.id, 2))
            val active = receiver.data.value.active!!
            assertEquals(listOf(bench.id, file.custom.single().id), active.exercises.map { it.exerciseId })
            assertEquals(listOf(true, false, false), active.exercises.first().sets.map { it.warmup })
            assertEquals(3, active.exercises.last().sets.size)
            assertTrue(active.exercises.all { it.repeatHints == null })
            active.exercises.flatMap { it.sets }.forEach { assertEquals(LoggedSet(id = it.id, warmup = it.warmup), it) }
        }
    }

    @Test fun warmupOnlyDoesNotInventAWorkingSetAndCountsAreBounded() {
        val template = Workout(name = "Warm-up", exercises = listOf(
            SessionExercise(exerciseId = bench.id, sets = listOf(LoggedSet(warmup = true))),
        )).asTemplate()
        val bytes = TemplateFile.encode(template, catalog)
        assertTrue(read(bytes).routine.toWorkout(1).exercises.single().sets.single().warmup)
        for (invalid in listOf(-1, 0, 31, Int.MAX_VALUE)) {
            val corrupt = bytes.clone().apply { ByteBuffer.wrap(this).putInt(size - 22, invalid) }
            assertThrows(Exception::class.java) { read(corrupt) }
        }
    }

    @Test fun oneTemplateTravelsWithoutSenderIdentityOrOtherPersonalData() {
        val bytes = TemplateFile.encode(routine, catalog)
        val raw = String(bytes, Charsets.ISO_8859_1)
        for (secret in listOf("sender-id", "personal-id", "Not shared", "private note", "personal instructions", "private nickname"))
            assertFalse(secret, raw.contains(secret))
        val file = read(bytes)
        val imported = file.custom.single()
        assertEquals(own.copy(id = imported.id, instructions = "", aliases = emptyList()), imported)
        assertNotEquals(own.id, imported.id)
        assertNotEquals(routine.id, file.routine.id)
        assertEquals(routine.name, file.routine.name)
        assertEquals(listOf(targets.first().copy(note = ""), targets.last().copy(exerciseId = imported.id)), file.routine.prescriptions)
        assertEquals("private note", read(TemplateFile.encode(routine, catalog, true)).routine.prescriptions.first().note)
        assertEquals(old.effectivePrescriptions(), read(TemplateFile.encode(old, catalog)).routine.prescriptions)
    }

    @Test fun badInputIsRejectedBeforeItCanBePreviewed() {
        val bytes = TemplateFile.encode(old, catalog)
        fun rejected(value: ByteArray) { assertThrows(Exception::class.java) { read(value) } }
        for (size in bytes.indices) rejected(bytes.copyOf(size))
        rejected(bytes + 0.toByte())
        rejected(ByteArray(512 * 1024 + 1))
        rejected(bytes.clone().apply { this[2] = 0 })
        rejected(bytes.clone().apply { ByteBuffer.wrap(this).putInt(size - 18, 31) })
        rejected(bytes.clone().apply { ByteBuffer.wrap(this).putInt(size - 14, -2) })
        val duplicate = Routine(name = "Pair", exerciseIds = listOf("bench", "press"))
        val pair = TemplateFile.encode(duplicate, catalog + ("press" to bench.copy(id = "press")))
        rejected(pair.toString(Charsets.ISO_8859_1).replace("press", "bench").toByteArray(Charsets.ISO_8859_1))
        assertThrows(Exception::class.java) { TemplateFile.read(bytes.inputStream(), listOf(own.copy(id = "bench")), equipment) }
        assertThrows(Exception::class.java) { TemplateFile.read(TemplateFile.encode(routine, catalog).inputStream(), listOf(bench), emptyList()) }
    }

    @Test fun oneWriteAddsAWorkoutAndItsExercisesToTheChosenDayWithUndo() {
        val writes = mutableListOf<AppData>()
        val client = client { writes.add(it) }
        val file = read()
        val undo = client.addTemplate(file, TemplatePlacement(week, 2))!!
        val saved = writes.single()
        assertEquals(before.copy(routines = listOf(old, file.routine), customExercises = file.custom,
            templateSplits = listOf(week.copy(days = listOf("old", null, file.routine.id, null, null, null, null)))), saved)
        assertEquals(saved, DataCodec.decode(DataCodec.encode(saved)))
        assertNull(client.addTemplate(file))
        assertNull(client.addTemplate(read(), TemplatePlacement(week, 1)))
        assertEquals(1, writes.size)
        client.settings { it.copy(pounds = true) }
        assertTrue(undo.possible(client.data.value))
        client.undoTemplateImport(undo)
        assertEquals(before.copy(preferences = before.preferences.copy(pounds = true)), client.data.value)
    }

    @Test fun newWeekOrTemplateOnlyAndMatchingCustomExercisesAreSafe() {
        val file = read()
        val same = file.custom.single().copy(id = "local")
        val different = same.copy(id = "other", bodyweight = 0.0)
        val client = client(AppData(customExercises = listOf(different, same)))
        val undo = client.addTemplate(file, TemplatePlacement(null, 4))!!
        val saved = client.data.value
        assertEquals(listOf(different, same), saved.customExercises)
        assertEquals("local", saved.routines.single().exerciseIds.last())
        assertEquals(saved.routines.single().id, saved.templateSplits.single().days[4])
        assertEquals(saved.templateSplits.single().id, saved.nextSplitId)
        assertNull(client.startRoutine(file.routine.id))
        assertFalse(undo.possible(client.data.value))
        client.undoTemplateImport(undo)
        assertNotNull(client.data.value.active)
        assertEquals(1, client.data.value.routines.size)
        val only = client()
        assertNotNull(only.addTemplate(file))
        assertEquals(before.templateSplits, only.data.value.templateSplits)
    }

    @Test fun rejectedWriteNeverPublishesHalfAnImport() {
        val client = client { error("disk full") }
        assertNull(client.addTemplate(read(), TemplatePlacement(null, 7)))
        assertThrows(PersistenceWriteException::class.java) { client.addTemplate(read(), TemplatePlacement(null, 0)) }
        assertEquals(before, client.data.value)
    }
}
