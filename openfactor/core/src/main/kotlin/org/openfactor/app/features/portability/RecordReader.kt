package org.openfactor.app

import java.time.LocalDate
import java.util.Optional
import java.util.stream.Collectors

/**
 * The records there are thousands of, read without a [org.json.JSONObject] for each: workouts, food entries and the
 * bundled exercises. The rules are [DataCodec]'s and [NutritionCodec]'s, and `RecordReaderTest` holds the two together.
 * Null means "not sure": those bytes go to the ordinary decoder, which accepts them its own way or says what is wrong.
 */
internal object RecordReader {
    /** A history kept in one file is years of training, and nothing can be shown before all of it is read. */
    fun workouts(bytes: ByteArray): List<Workout>? {
        if (bytes.size < LONG) return read(bytes) { list { workout() } }
        val slices = JsonBytes.slices(bytes, (bytes.size / LONG + 1).coerceAtMost(MOST_SLICES)) ?: return null
        val parts = slices.parallelStream().map { slice ->
            Optional.ofNullable(attempt { JsonBytes(bytes, slice.first, slice.last + 1).run { rest { workout() } } })
        }.collect(Collectors.toList())
        return if (parts.all { it.isPresent }) parts.flatMap { it.get() } else null
    }
    fun foodEntries(bytes: ByteArray): List<FoodEntry>? = read(bytes) { list { foodEntry() } }
    fun exercises(bytes: ByteArray): List<Exercise>? = read(bytes) { list { exercise() } }

    private inline fun <T> read(bytes: ByteArray, records: JsonBytes.() -> T): T? = attempt { JsonBytes(bytes).run { records().also { end() } } }

    private inline fun <T> attempt(records: () -> T): T? =
        try { records() } catch (_: JsonBytes.Unexpected) { null } catch (_: IllegalArgumentException) { null } catch (_: java.time.DateTimeException) { null }

    private const val LONG = 256 * 1024
    private const val MOST_SLICES = 16

    private fun unsure(): Nothing = throw JsonBytes.Unexpected
    private fun <T : Any> T?.present(): T = this ?: unsure()

    private inline fun <T> JsonBytes.unlessNull(value: () -> T): T? = if (nothing()) null else value()

    /** Ids that older versions wrote as an empty string or the word null. */
    private fun JsonBytes.link(): String? = unlessNull { string() }?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonBytes.actual(maximum: Double = Double.MAX_VALUE): Double? =
        unlessNull { double().also { if (it !in 0.0..maximum) unsure() } }

    private fun JsonBytes.workout(): Workout {
        var id: String? = null; var name: String? = null; var startedAt: Long? = null; var finishedAt: Long? = null
        var exercises = emptyList<SessionExercise>(); var notes = ""; var restUntil = 0L; var programId: String? = null
        var selected: String? = null; var pausedAt: Long? = null; var paused = 0L; var programDay: String? = null
        var cycle: Int? = null; var gym: String? = null; var routine: String? = null; var prompts = emptyList<EffortPrompt>()
        fields { key ->
            when (key) {
                "id" -> id = string()
                "name" -> name = string()
                "startedAt" -> startedAt = long()
                "finishedAt" -> finishedAt = unlessNull { long() }
                "exercises" -> exercises = list { sessionExercise() }
                "notes" -> notes = string()
                "restUntil" -> restUntil = long()
                "programId" -> programId = link()
                "selectedExerciseId" -> selected = link()
                "pausedAt" -> pausedAt = unlessNull { long() }
                "pausedDurationMs" -> paused = long().coerceAtLeast(0)
                "programDayId" -> programDay = link()
                "programCycle" -> cycle = unlessNull { int() }
                "gymId" -> gym = link()
                "routineId" -> routine = link()
                "effortPrompts" -> prompts = list { effortPrompt() }
                else -> skip()
            }
        }
        return Workout(id.present(), name.present(), startedAt.present(), finishedAt, exercises, notes, restUntil, programId,
            selected, pausedAt, paused, programDay, cycle, gym, routine, prompts)
    }

    private fun JsonBytes.effortPrompt(): EffortPrompt {
        var exercise: String? = null; var afterRest = false
        fields { key -> when (key) { "exerciseId" -> exercise = string(); "afterRest" -> afterRest = boolean(); else -> skip() } }
        return EffortPrompt(exercise.present(), afterRest)
    }

    private fun JsonBytes.sessionExercise(): SessionExercise {
        var id: String? = null; var exercise: String? = null; var sets = emptyList<LoggedSet>(); var notes = ""
        var rest: Int? = null; var superset: String? = null; var reviewed = emptySet<String>(); var dismissed = false
        var name: String? = null; var metrics = emptyList<SetMetric>()
        var hints: List<LoggedSet>? = null
        fields { key ->
            when (key) {
                "id" -> id = string()
                "exerciseId" -> exercise = string()
                "sets" -> sets = list { loggedSet() }
                "repeatHints" -> hints = list { loggedSet() }
                "notes" -> notes = string()
                "restSeconds" -> rest = unlessNull { int() }
                "supersetId" -> superset = unlessNull { string().also { if (it.isBlank()) unsure() } }
                "reviewedEffortSetIds" -> reviewed = strings().toSet()
                "lastNoteDismissed" -> dismissed = boolean()
                "exerciseName" -> name = unlessNull { string() }
                "fallbackMetrics" -> metrics = strings().map(SetMetric::valueOf).distinct()
                else -> skip()
            }
        }
        return SessionExercise(id.present(), exercise.present(), sets, notes, rest, superset, reviewed, dismissed, name, metrics, hints).validateSetLinks()
    }

    private fun JsonBytes.loggedSet(): LoggedSet {
        // A set saved before these could be empty has neither key, and meant exactly this.
        var weight: Double? = 0.0; var reps: Int? = 8
        var id: String? = null; var rir: Int? = null; var completed = false; var warmup = false
        var repsMin: Int? = null; var repsMax: Int? = null; var targetRir: Int? = null; var assistance: Double? = null
        var duration: Double? = null; var distance: Double? = null; var kind = SetKind.STANDARD; var side: SetSide? = null
        var pair: String? = null; var segment: String? = null; var partials: Int? = null
        fields { key ->
            when (key) {
                "id" -> id = string()
                "weightKg" -> weight = actual(5000.0)
                "reps" -> reps = actual(9999.0)?.let { if (it % 1.0 == 0.0) it.toInt() else unsure() }
                "rir" -> rir = unlessNull { int().coerceIn(0, 10) }
                "completed" -> completed = boolean()
                "warmup" -> warmup = boolean()
                "targetRepsMin" -> repsMin = unlessNull { int() }
                "targetRepsMax" -> repsMax = unlessNull { int() }
                "targetRir" -> targetRir = unlessNull { int() }
                "assistanceKg" -> assistance = actual(5000.0)
                "durationSeconds" -> duration = actual()
                "distanceMeters" -> distance = actual()
                "kind" -> kind = SetKind.valueOf(string())
                "side" -> side = unlessNull { SetSide.valueOf(string()) }
                "pairId" -> pair = unlessNull { string() }
                "segmentOf" -> segment = unlessNull { string() }
                "partialReps" -> partials = unlessNull { int() }?.also { if (it !in 1..MAX_PARTIAL_REPS) unsure() }
                else -> skip()
            }
        }
        return LoggedSet(id.present(), weight, reps, rir, completed, warmup, repsMin, repsMax, targetRir, assistance, duration, distance, kind, side, pair, segment, partials)
    }

    private fun JsonBytes.foodEntry(): FoodEntry {
        var id: String? = null; var date: LocalDate? = null; var meal: Meal? = null; var logged: Long? = null; var updated: Long? = null
        var foodId: String? = null; var name: String? = null; var kind: FoodKind? = null; var standIn = false; var ai = false
        var cite = ""; var per100: Nutrients? = null; var grams: Double? = null; var measure: FoodMeasure? = null
        var byVolume = false; var extraFat = 0.0; var fat: CookingFat? = null
        fields { key ->
            when (key) {
                "id" -> id = string()
                "date" -> date = LocalDate.parse(string())
                "meal" -> meal = Meal.valueOf(string())
                "loggedAt" -> logged = long()
                "updatedAt" -> updated = unlessNull { long() }
                "foodId" -> foodId = unlessNull { string() }
                "name" -> name = string()
                "kind" -> kind = FoodKind.valueOf(string())
                "standIn" -> standIn = boolean()
                "ai" -> ai = boolean()
                "cite" -> cite = unlessNull { string() }.orEmpty()
                "per100" -> per100 = nutrients()
                "grams" -> grams = double()
                "measure" -> measure = unlessNull { measure() }
                "byVolume" -> byVolume = boolean()
                "extraFat" -> extraFat = unlessNull { double() } ?: 0.0
                "fat" -> fat = unlessNull { CookingFat.valueOf(string()) }
                else -> skip()
            }
        }
        val serving = FoodServing(foodId, name.present(), if (standIn) FoodKind.STAND_IN else if (ai) FoodKind.AI else kind.present(),
            cite, per100.present(), grams.present(), measure, byVolume, extraFat, fat)
        return FoodEntry(id.present(), date.present(), meal.present(), serving, logged.present(), updated ?: logged.present())
    }

    private fun JsonBytes.nutrients(): Nutrients {
        val values = list { unlessNull { double() } }
        if (values.size !in 4..Nutrient.entries.size) unsure()
        return Nutrients(if (values.size == Nutrient.entries.size) values else List(Nutrient.entries.size) { values.getOrNull(it) })
    }

    private fun JsonBytes.measure(): FoodMeasure {
        var label: String? = null; var grams: Double? = null
        list { if (label == null) label = string() else if (grams == null) grams = double() else unsure() }
        return FoodMeasure(label.present(), grams.present())
    }

    /** Only the exercises that come with the app; one somebody made is a [DataCodec] record. */
    private fun JsonBytes.exercise(): Exercise {
        var id: String? = null; var name: String? = null; var muscle = "Other"; var equipment = "Other"
        var secondary = emptyList<String>(); var frames = emptyList<String>(); var instructions = ""; var video: String? = null
        var muscles = emptyList<String>(); var aliases = emptyList<String>(); var options = emptyList<String>()
        var properties = emptyMap<String, String>(); var bodyweight = 0.0; var boost = 0.0; var clips = emptyList<String>()
        var categories = emptyList<String>(); var resistance = emptyList<Set<String>>(); var support = emptyList<Set<String>>()
        var facts = ExerciseGenerationFacts()
        fields { key ->
            when (key) {
                "id" -> id = string()
                "name" -> name = string()
                "muscle" -> muscle = string()
                "equipment" -> equipment = string()
                "secondary" -> secondary = strings()
                "frames" -> frames = strings()
                "instructions" -> instructions = string()
                "video" -> video = link()
                "muscles" -> muscles = strings()
                "aliases" -> aliases = strings()
                "equipmentOptions" -> options = strings()
                "properties" -> properties = LinkedHashMap<String, String>().also { fields { property -> it[property] = string() } }
                "bodyweight" -> bodyweight = double().also { if (it < 0.0) unsure() }
                "searchBoost" -> boost = double()
                "clips" -> clips = strings()
                "browseCategories" -> categories = strings()
                "resistanceEquipment" -> resistance = list { strings().toSet() }
                "supportEquipment" -> support = list { strings().toSet() }
                "generationFacts" -> facts = generationFacts()
                "custom", "archived" -> if (boolean()) unsure()
                else -> skip()
            }
        }
        return Exercise(id.present(), name.present(), muscle, equipment, secondary, frames, instructions, video, false,
            muscles.ifEmpty { listOf(muscle) }, aliases, options, properties, bodyweight, boost, clips, categories, resistance, support, false, facts)
    }

    private fun JsonBytes.generationFacts(): ExerciseGenerationFacts {
        val lists = HashMap<String, List<String>?>(); val levels = HashMap<String, Double?>()
        fields { key ->
            if (key in ExerciseGenerationFacts.listFields) lists[key] = unlessNull { strings() }
            else levels[key] = unlessNull { double() }
        }
        // The order the ordinary decoder and every export use.
        return ExerciseGenerationFacts(ExerciseGenerationFacts.listFields.filter { it in lists }.associateWith { lists[it] },
            if (levels.keys.all { it in ExerciseGenerationFacts.recommendationFields })
                ExerciseGenerationFacts.recommendationFields.filter { it in levels }.associateWith { levels[it] } else unsure())
    }
}
