package org.openfactor.app

import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The fast reader and the ordinary decoder have to agree on every byte the fast one accepts. */
class RecordReaderTest {
    private val random = Random(42)
    private val names = listOf("Bench press", "Dal tadka", "Großer Lift \"PR\" \\ 100%", "દાળ ભાત", "💪 day", "tab\there\nline", "a/b", "\u0001\u007f\u2028", "", "null", "x".repeat(300))
    private fun <T> some(value: () -> T): T? = if (random.nextInt(3) == 0) null else value()
    private fun name() = names[random.nextInt(names.size)]
    private fun amount() = when (random.nextInt(5)) { 0 -> 0.0; 1 -> random.nextInt(400).toDouble(); 2 -> random.nextInt(4_000) / 10.0; 3 -> random.nextDouble() * 4_999; else -> 1.0 / (1 + random.nextInt(900)) }

    private fun set(id: String) = LoggedSet(id, some { amount() }, some { random.nextInt(50) }, some { random.nextInt(11) }, random.nextBoolean(), random.nextBoolean(),
        some { 5 }, some { 8 }, some { 2 }, some { amount() }, some { amount() * 1_000 }, some { amount() * 1e6 }, partialReps = some { 1 + random.nextInt(20) })

    /** A set for each side, and one with its extra. */
    private fun linked(id: String) = listOf(set("$id-l").copy(side = SetSide.LEFT, warmup = true), set("$id-r").copy(side = SetSide.RIGHT, warmup = true, pairId = "$id-l"),
        set("$id-1").copy(kind = SetKind.MYO, warmup = false), set("$id-2").copy(kind = SetKind.MYO, warmup = false, segmentOf = "$id-1"))

    private fun workout(index: Int) = Workout(id = "w$index", name = name(), startedAt = random.nextLong(-5, 2_000_000_000_000), finishedAt = some { random.nextLong(2_000_000_000_000) },
        exercises = List(random.nextInt(4)) { exercise -> SessionExercise(id = "e$index-$exercise", exerciseId = "bench-$exercise", sets = List(random.nextInt(5)) { set("s$index-$exercise-$it") } + if (random.nextInt(4) == 0) linked("l$index-$exercise") else emptyList(),
            notes = name(), restSeconds = some { 90 }, supersetId = some { "pair" }, reviewedEffortSetIds = if (random.nextBoolean()) setOf("a", "b") else emptySet(),
            lastNoteDismissed = random.nextBoolean(), exerciseName = some { "Named" }, fallbackMetrics = if (random.nextBoolean()) listOf(SetMetric.entries.random(random)) else emptyList()) },
        notes = name(), restUntil = random.nextLong(2_000_000_000_000), programId = some { "p" }, selectedExerciseId = some { "e" }, pausedAt = some { 7L }, pausedDurationMs = random.nextLong(9_000),
        programDayId = some { "d" }, programCycle = some { 3 }, gymId = some { "g" }, routineId = some { "r" }, effortPrompts = if (random.nextBoolean()) listOf(EffortPrompt("e", random.nextBoolean())) else emptyList())

    private fun entry(index: Int): FoodEntry {
        val food = Food("of:$index", name().ifBlank { "Food" }.take(100), Nutrients(List(Nutrient.entries.size) { if (it < 4) random.nextInt(90) / 10.0 else some { random.nextInt(90) / 10.0 } }), listOf(FoodMeasure("katori", 150.0)))
        val serving = if (random.nextInt(4) == 0) FoodServing.quick("Quick", Nutrients.of(120.5, 3.0, 20.25, 1.0)) else food.serving(count = 1.0 + random.nextInt(30) / 10.0)
        return FoodEntry("f$index", LocalDate.of(2020, 1, 1).plusDays(random.nextLong(3_000)), Meal.entries.random(random), serving, random.nextLong(2_000_000_000_000))
    }

    private fun ordinaryWorkouts(text: String) = DataCodec.decodeHistory(text)
    private fun ordinaryFood(text: String) = NutritionCodec.decodeEntries(JSONArray(text))

    @Test fun readsWhatTheAppWrites() {
        val workouts = List(400, ::workout)
        val text = DataCodec.encodeHistory(workouts)
        assertEquals(workouts, ordinaryWorkouts(text))
        assertEquals("nothing here needs the ordinary decoder", workouts, RecordReader.workouts(text.toByteArray()))
        val entries = List(800, ::entry)
        val food = NutritionCodec.encodeEntries(entries).toString()
        assertEquals(entries, ordinaryFood(food))
        assertEquals(entries, RecordReader.foodEntries(food.toByteArray()))
        // Spaces are as good as none, and an empty list is a list.
        assertEquals(entries, RecordReader.foodEntries(JSONArray(food).toString(2).toByteArray()))
        assertEquals(emptyList<Workout>(), RecordReader.workouts(" [ ] \n".toByteArray()))
    }

    @Test fun aLongHistoryIsTheSameReadInParts() {
        val workouts = List(4_000, ::workout)
        val bytes = DataCodec.encodeHistory(workouts).toByteArray()
        assertTrue("long enough for several threads: ${bytes.size}", bytes.size > 2_000_000)
        assertEquals(workouts, RecordReader.workouts(bytes))
        val slices = JsonBytes.slices(bytes, 16)!!
        assertTrue(slices.size in 8..16)
        assertEquals("every byte but the brackets and the commas between", bytes.size - 2 - (slices.size - 1), slices.sumOf { it.count() })
        // One damaged workout is still damage.
        for (at in listOf(1, bytes.size / 3, bytes.size / 2, bytes.size - 2)) {
            assertNull(RecordReader.workouts(bytes.copyOf().also { it[at] = 1 }))
            assertNull(RecordReader.workouts(bytes.copyOf(at)))
        }
        assertEquals(listOf(1..2, 4..4), JsonBytes.slices("[11,2]".toByteArray(), 6))
        listOf("", "[", "{}", "[}", "[\"]", "[[]", "[1]]", "x[1]", "[\"\\").forEach { assertNull(it, JsonBytes.slices(it.toByteArray(), 2)) }
    }

    @Test fun readsTheAppsOwnExercises() {
        val bytes = File("../app/src/main/assets/catalog.json").readBytes()
        val expected = DataCodec.catalog(bytes.toString(Charsets.UTF_8))
        val read = RecordReader.exercises(bytes)
        assertTrue(expected.size > 100)
        assertEquals(expected, read)
        assertEquals("facts keep their order", expected.map { it.generationFacts.toString() }, read!!.map { it.generationFacts.toString() })
    }

    @Test fun olderRecordsMeanTheSame() {
        listOf(
            """[{"id":"a","name":"Old","startedAt":1}]""",
            """[{"id":"a","name":"Old","startedAt":1,"exercises":[{"id":"e","exerciseId":"x","sets":[{"id":"s"}]}]}]""",
            """[{"id":"a","name":"Old","startedAt":1,"programId":"null","gymId":"","routineId":null,"pausedDurationMs":-4}]""",
            """[{"id":"a","name":"Old","startedAt":1,"exercises":[{"id":"e","exerciseId":"x","sets":[{"id":"s","weightKg":null,"reps":null,"rir":14}]}]}]""",
            """[{"id":"a","name":"Old","startedAt":1,"unknown":{"deep":[1,true,null,{"x":"y"}]}}]""",
        ).forEach { text -> assertEquals(text, ordinaryWorkouts(text), RecordReader.workouts(text.toByteArray())) }
    }

    /** Whatever the bytes are, the answer is the ordinary decoder's, or no answer at all. */
    private fun <T> agree(bytes: ByteArray, fast: (ByteArray) -> List<T>?, ordinary: (String) -> List<T>): Boolean {
        val read = fast(bytes) ?: return false
        val expected = try { ordinary(bytes.toString(Charsets.UTF_8)) } catch (failure: Exception) {
            // Android keeps the last of two equal keys, and so does the fast reader; only the library for these tests refuses.
            if (failure.message.orEmpty().startsWith("Duplicate key")) return false
            throw AssertionError("Accepted what the ordinary decoder refuses: ${bytes.toString(Charsets.UTF_8).take(2_000)}", failure)
        }
        assertEquals(bytes.toString(Charsets.UTF_8).take(2_000), expected, read)
        return true
    }

    @Test fun damagedRecordsAreNeverReadDifferently() {
        val workouts = DataCodec.encodeHistory(List(2, ::workout)).toByteArray()
        val food = NutritionCodec.encodeEntries(List(3, ::entry)).toString().toByteArray()
        val pieces = listOf("null", "true", "-1", "0", "1.5", "1e3", "00", "\"\"", "\"x\"", "[]", "{}", ",", ":", "]", "}", "\\", "\\u12", "9999999999999999999", "NaN", " ", "'").map { it.toByteArray() }
        var accepted = 0
        repeat(6_000) { round ->
            val source = if (round % 2 == 0) workouts else food
            val at = random.nextInt(source.size)
            val end = (at + random.nextInt(1, 12)).coerceAtMost(source.size)
            val damaged = when (random.nextInt(4)) {
                0 -> source.copyOf(at)
                1 -> source.copyOfRange(0, at) + source.copyOfRange(end, source.size)
                2 -> source.copyOfRange(0, at) + pieces.random(random) + source.copyOfRange(end, source.size)
                else -> source.copyOf().also { it[at] = random.nextInt(32, 127).toByte() }
            }
            if (if (round % 2 == 0) agree(damaged, RecordReader::workouts, ::ordinaryWorkouts) else agree(damaged, RecordReader::foodEntries, ::ordinaryFood)) accepted++
        }
        assertTrue("most of this is damage, some only changes a value: $accepted", accepted in 100..5_000)
    }

    @Test fun oddValuesAreLeftToTheOrdinaryDecoder() {
        fun set(body: String) = """[{"id":"a","name":"n","startedAt":1,"exercises":[{"id":"e","exerciseId":"x","sets":[{"id":"s",$body}]}]}]"""
        listOf(set(""""weightKg":-1"""), set(""""weightKg":5001"""), set(""""reps":2.5"""), set(""""side":"UP""""), set(""""completed":"true""""), set(""""weightKg":"20""""),
            """[{"id":"a","name":"n","startedAt":1.5}]""", """[{"id":1,"name":"n","startedAt":1}]""", """[{"id":"a","name":"n"}]""",
            """[{"id":"a","name":"n","startedAt":1}] x""", """[{"id":"a","name":"n","startedAt":1},]""", "", "{}", "[1]", """[{"id":"\ud83d","name":"n","startedAt":1}]""",
        ).forEach { assertNull(it, RecordReader.workouts(it.toByteArray())) }
        // The whole way round, those that an older version could write still load.
        assertEquals(20.0, DataCodec.decodeHistory(set(""""weightKg":"20"""").toByteArray()).single().exercises.single().sets.single().weightKg!!, 0.0)
        assertThrows(IllegalArgumentException::class.java) { DataCodec.decodeHistory(set(""""weightKg":-1""").toByteArray()) }
        assertThrows(Exception::class.java) { DataCodec.decodeHistory("not JSON".toByteArray()) }
    }

    @Test fun numbersAreExact() {
        fun read(text: String) = JsonBytes(text.toByteArray()).double()
        repeat(200_000) {
            val value = when (it % 5) {
                0 -> random.nextDouble() * 1e4
                1 -> random.nextInt(1_000_000) / 100.0
                2 -> Double.fromBits(random.nextLong()).takeIf(Double::isFinite) ?: 1.0
                3 -> random.nextLong(1L shl 53).toDouble()
                else -> random.nextInt(100_000) / 1000.0
            }
            val text = JSONObject.numberToString(value)
            if (text != "-0") assertEquals(text, value.toRawBits(), read(text).toRawBits())
            if (Math.abs(value) in 1e-3..1e7) value.toBigDecimal().toPlainString().let { plain -> assertEquals(plain, value.toRawBits(), read(plain).toRawBits()) }
        }
        listOf("01", "1.", ".5", "-", "+1", "1e", "1e999", "--1", "1-1").forEach { text -> assertThrows(text, JsonBytes.Unexpected::class.java) { read(text) } }
    }
}
