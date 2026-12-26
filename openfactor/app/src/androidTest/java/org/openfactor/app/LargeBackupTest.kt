package org.openfactor.app

import android.util.JsonReader
import android.util.JsonWriter
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import org.junit.Assert.*
import org.junit.Test

class LargeBackupTest {
    @Test fun twoThousandWorkoutBackupPreparesAndReexportsWithoutTruncatingSets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val photos = ProgressPhotoStore(context)
        val data = AppData(history = List(2_000) { index ->
            val start = 1_600_000_000_000L + index * 86_400_000L
            Workout(id = "fixture-$index", name = "Synthetic training $index", startedAt = start, finishedAt = start + 3_600_000,
                exercises = List(6) { exercise -> SessionExercise(id = "entry-$index-$exercise", exerciseId = "bench",
                    notes = "Synthetic performance fixture", restSeconds = 90,
                    sets = List(5) { row -> LoggedSet(id = "set-$index-$exercise-$row", weightKg = 50.0, reps = 8, rir = 2,
                        completed = true, warmup = row == 0, targetRepsMin = 6, targetRepsMax = 15, targetRir = 2) }) })
        })
        val input = DataCodec.encode(data, pretty = false).toByteArray()
        photos.prepare(ByteArrayInputStream(input)).use { prepared ->
            assertEquals(data, prepared.data)
            assertEquals(48_000, prepared.data.history.sumOf { it.completedWorkingSets() })
        }
        val exported = ByteArrayOutputStream().also { photos.export(data, it) }.toByteArray()
        photos.prepare(ByteArrayInputStream(exported)).use { prepared -> assertEquals(data, prepared.data) }
    }

    @Test fun yearsOfChosenDataAreReadByTheRecordAndComeBackExactly() {
        val photos = ProgressPhotoStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val today = java.time.LocalDate.of(2026, 12, 26)
        val roti = Food("roti", "Test roti", Nutrients.of(250.0, 8.0, 50.0, 2.0), listOf(FoodMeasure("roti", 40.0)))
        val data = AppData(
            history = List(800) { index ->
                val start = 1_700_000_000_000L - index * 86_400_000L
                Workout(id = "w$index", name = "Synthetic $index", startedAt = start, finishedAt = start + 3_600_000, notes = "Note $index",
                    exercises = List(5) { entry -> SessionExercise(id = "e$index-$entry", exerciseId = "bench", sets = List(4) { row -> LoggedSet("s$index-$entry-$row", 50.0, 8, 2, completed = true) }) })
            },
            nutrition = NutritionLog(List(6_000) { FoodEntry("f$it", today.minusDays((5_999L - it) / 5), Meal.entries[it % 4], roti.serving(count = 2.0), it.toLong()) }),
        )
        val file = ScopedDataExport.document(data, emptyList(), ScopedExportRequest(categories = ExportCategory.entries.toSet()), today).toString().toByteArray()
        photos.prepare(ByteArrayInputStream(file)).use { prepared ->
            assertFalse(prepared.contents.whole)
            val back = AppData().restoring(prepared.contents, setOf(RestorePart.WORKOUTS, RestorePart.FOOD_LOG), emptySet()).data
            assertEquals(data.history, back.history)
            assertEquals(data.nutrition, back.nutrition)
        }
    }

    /** The same sets again, by exercise and by muscle, are most of a file with everything in it. They are not kept. */
    @Test fun setsWrittenAgainDoNotCountAgainstWhatFits() {
        fun rows(key: String) = "\"$key\":[" + List(500) { """{"exerciseId":"e${it % 3}","exerciseName":"Exercise ${it % 3}","sets":[{"id":"s","reps":8}]}""" }.joinToString(",") + "]"
        val reader = JsonReader("""{${rows("exercises")},${rows("muscleGroups")},"steps":[{"date":"2026-12-26","steps":7000}]}""".reader())
        val lists = BackupMetadataReader(reader, maxBudget = 3_000).selected()
        assertEquals(setOf("e0", "e1", "e2"), lists.names!!.keys)
        assertEquals(1, lists.rest.getJSONArray("steps").length())
        // Names are kept, so those still count: a file of nothing but names must not fill the memory.
        val names = "{\"exercises\":[" + List(500) { """{"exerciseId":"e$it","exerciseName":"Exercise $it"}""" }.joinToString(",") + "]}"
        assertThrows(IllegalArgumentException::class.java) { BackupMetadataReader(JsonReader(names.reader()), maxBudget = 3_000).selected() }
        assertThrows(IllegalArgumentException::class.java) { BackupMetadataReader(JsonReader(("{\"exercises\":[" + "{},".repeat(4_000) + "{}]}").reader()), maxBudget = 3_000).selected() }
    }

    @Test fun streamedBackupEscapesTextAndPreservesLegacyMetadata() {
        val photos = ProgressPhotoStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val data = AppData(history = listOf(Workout(name = "Quotes: \"lift\"", notes = "Line one\nBackslash \\ · 日本語")),
            preferences = Preferences(displayName = "A & B"))
        val exported = ByteArrayOutputStream().also { photos.export(data, it) }.toByteArray()
        assertEquals(data, DataCodec.decode(exported.toString(Charsets.UTF_8)))
        photos.prepare(ByteArrayInputStream(exported)).use { assertEquals(data, it.data) }
    }

    @Test fun streamingMetadataStillRejectsAnExhaustedBudget() {
        val writer = JsonWriter(java.io.StringWriter()).apply { beginObject() }
        assertThrows(IllegalArgumentException::class.java) {
            BackupMetadataWriter(writer, maxBudget = 128).field("array", org.json.JSONArray(listOf(1, 2, 3)))
        }
    }

    @Test fun metadataStillRejectsAnExhaustedNodeBudget() {
        JsonReader(StringReader("[1,2,3]")).use { reader ->
            assertThrows(IllegalArgumentException::class.java) { BackupMetadataReader(reader, maxBudget = 128).value() }
        }
    }
}
