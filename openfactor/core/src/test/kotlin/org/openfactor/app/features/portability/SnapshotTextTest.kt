package org.openfactor.app

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SnapshotTextTest {
    private val full = AppData(
        active = Workout(id = "live", name = "Push \"A\" / größe 💪", startedAt = 1_000, exercises = listOf(SessionExercise(id = "e", exerciseId = "bench", sets = listOf(LoggedSet(id = "s", weightKg = 62.5, reps = 8))))),
        history = listOf(Workout(id = "old", name = "Old", startedAt = 1, finishedAt = 2)),
        favorites = setOf("bench", "squat"),
        customExercises = listOf(Exercise("mine", "My \\ press", "Chest", "Machine", custom = true)),
        activeProgramId = "program",
        scaleWeights = listOf(ScaleWeightRecord(id = "w", date = LocalDate.of(2026, 12, 1), weightKg = 80.25)),
        workoutDraft = WorkoutDraft("Draft", notes = "line\nline"),
        nutrition = NutritionLog(entries = listOf(FoodEntry("f", LocalDate.of(2026, 12, 1), Meal.LUNCH, FoodServing.quick("Thali", Nutrients.of(700.0, 20.0, 100.0, 22.0)), 5)),
            goals = NutritionGoals(2_000, 100)),
    )

    private fun same(expected: JSONObject, text: String) {
        assertTrue("$text\nis not\n$expected", expected.similar(JSONObject(text)))
        // Android keeps the order of a document's entries, and a person can open a backup.
        val keys = DataCodec.parts.map { it.key }.filter(expected::has).map { text.indexOf("\"$it\":") }
        assertTrue(keys.none { it < 0 })
    }

    @Test fun writesExactlyTheDocumentHoweverOftenItIsAsked() {
        val text = SnapshotText()
        val states = listOf(
            AppData(), full, full,
            full.copy(active = full.active!!.copy(notes = "typed")),
            full.copy(active = null, workoutDraft = null, activeProgramId = null),
            full.copy(preferences = full.preferences.copy(pounds = true)),
            full.copy(history = emptyList(), nutrition = full.nutrition.copy(entries = emptyList())),
            AppData(),
        )
        states.forEach { data ->
            same(DataCodec.document(data), text.of(data))
            assertEquals(data, DataCodec.decode(text.of(data)))
        }
    }

    @Test fun addsTheArchivesOfRecordsKeptElsewhere() {
        val archives = mapOf("storageHistory" to JSONArray(listOf("a".repeat(64), "b".repeat(64))), "storageFood" to JSONObject().put("2026-12", "c".repeat(64)),
            "storageHistoryChecksum" to StorageRecoverySnapshot.checksum(listOf("a".repeat(64), "b".repeat(64))))
        val slim = full.copy(history = emptyList(), nutrition = full.nutrition.copy(entries = emptyList()))
        val expected = DataCodec.document(slim).also { archives.forEach { (key, value) -> it.put(key, value) } }
        same(expected, SnapshotText().of(slim, archives))
        val references = StorageRecoverySnapshot.References(JSONObject(SnapshotText().of(slim, archives)))
        assertEquals(listOf("a".repeat(64), "b".repeat(64)), references.history)
        assertEquals(3, references.all.size)
    }

    @Test fun everyRecordOfTheAppIsPartOfTheDocument() {
        val fields = AppData::class.java.declaredFields.filter { !it.isSynthetic && !java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        assertEquals(fields, DataCodec.parts.map { it.key }.toSet() - "schemaVersion")
    }
}
