package org.openfactor.app

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** What can be put back on its own, in the order it is listed. */
enum class RestorePart {
    WORKOUTS, TEMPLATES, OWN_EXERCISES, FOOD_LOG, OWN_FOODS, FOOD_GOALS, WEIGHT, MEASUREMENTS, PHOTOS, STEPS,
    PROFILE, SETTINGS, EXERCISE_SETTINGS, GYMS,
}

/**
 * A file somebody chose to restore from. Only a [whole] one may replace the app. The parts of any file can be added to
 * what is there with [restoring].
 */
class BackupContents private constructor(
    val data: AppData,
    val whole: Boolean,
    val parts: Set<RestorePart>,
    /** Only the settings the file speaks of. */
    internal val settings: JSONObject,
    /** The workouts saved with their notes, null for all. Of the others the file says nothing about notes. */
    internal val noted: Set<String>? = null,
    /** Names of exercises by id, for those neither the catalog nor the file describes. */
    internal val exerciseNames: Map<String, String> = emptyMap(),
    /** In the file, but of no use without the finished workouts it leaves out. */
    val stranded: List<ExportCategory> = emptyList(),
) {
    companion object {
        /** [preferences] as the file has them. An older one does not speak of every setting. */
        fun whole(backup: AppData, preferences: JSONObject? = null): BackupContents {
            val data = backup.withProgramsAsSplits()
            // Named on lines of their own.
            val all = preferences ?: PreferencesCodec.encode(data.preferences)
            val settings = JSONObject().apply { all.keys().asSequence().filter { it != "displayName" && it != "weeklyWorkoutGoal" && it != "stepGoal" }.forEach { put(it, all.get(it)) } }
            return BackupContents(data, true, data.filled() + if (settings.length() > 0) setOf(RestorePart.SETTINGS) else emptySet(), settings)
        }

        fun isSelected(document: JSONObject) = document.optString("format") == SCOPED_EXPORT_FORMAT

        /**
         * A file saved with "Choose what to include". The long lists can be read one record at a time by the caller; they
         * are then empty in [document].
         */
        fun selected(document: JSONObject, workoutLog: List<Workout>? = null, foodLog: List<FoodEntry>? = null, names: Map<String, String>? = null): BackupContents {
            require(isSelected(document) && document.opt("formatVersion").let { it == 1 || it == 1L }) { "Unsupported backup version" }
            val from = document.optJSONObject("data") ?: JSONObject()
            val history = workoutLog ?: from.records("workoutLog").map(DataCodec::decodeWorkout)
            val routines = from.records("workouts").map(TemplateCodec::decodeRoutine)
            val profile = from.optJSONObject("userProfile") ?: JSONObject()
            val goals = from.optJSONObject("foodGoals") ?: JSONObject()
            val foods = from.optJSONObject("ownFoods") ?: JSONObject()
            val notes = from.records("workoutLogNotes").associateBy { it.getString("workoutId") }
            val settings = from.optJSONObject("workoutSettings") ?: JSONObject()
            if (from.has("userProfile")) settings.remove("weeklyWorkoutGoal")
            // The same reader a whole backup goes through, so the same things are refused.
            val shared = JSONObject().put("scaleWeights", from.optJSONArray("scaleWeight") ?: JSONArray()).put("bodyMeasurements", from.optJSONArray("bodyMetrics") ?: JSONArray())
            val data = AppData(
                history = history.filter { it.finishedAt != null }.map { it.withNotes(notes[it.id]) },
                routines = routines,
                templateSplits = TemplateCodec.decodeSplits(from.optJSONArray("templateSplits"), routines),
                // Up to 0.22 a plan for the week was a program.
                programs = from.records("trainingPrograms").map(ProgramCodec::decode),
                customExercises = from.optJSONArray("customExercises")?.let { DataCodec.ownExercises(it) }.orEmpty(),
                gyms = from.records("gymProfiles").map(GymCodec::decode),
                exerciseDefaults = ExerciseDefaultsCodec.decode(from.optJSONObject("exerciseSettings")),
                scaleWeights = BodyDataCodec.readWeights(shared), bodyMeasurements = BodyDataCodec.readMeasurements(shared),
                preferences = Preferences(
                    displayName = profile.optString("displayName").ifBlank { NO_NAME },
                    weeklyWorkoutGoal = profile.optInt("weeklyWorkoutGoal").takeIf { it in 1..7 },
                    stepGoal = goals.optInt("steps").takeIf { it in 1..100_000 },
                ),
                onboarding = OnboardingState(
                    gender = ProfileGender.entries.find { it.name == profile.optString("gender") } ?: ProfileGender.UNSPECIFIED,
                    heightCm = if (profile.isNull("heightCm")) "" else profile.getDouble("heightCm").bodyNumber(3),
                ),
                healthConnect = HealthConnectSyncState(dailySteps = from.records("steps").map { HealthConnectStepDay(java.time.LocalDate.parse(it.getString("date")), it.getLong("steps")) }),
                nutrition = NutritionLog(
                    entries = (foodLog ?: from.records("foodLog").map(ReadableFood::entry)).numbered({ it.id }) { entry, id -> entry.copy(id = id) },
                    foods = foods.records("foods").map(ReadableFood::food).numbered({ it.id }) { food, id -> food.copy(id = id) },
                    meals = foods.records("meals").map(ReadableFood::meal).numbered({ it.id }) { meal, id -> meal.copy(id = id) },
                    goals = ReadableFood.goals(goals),
                ),
            ).withProgramsAsSplits()
            val stranded = if (from.has("workoutLog")) emptyList()
                else listOf(ExportCategory.WORKOUT_LOG_NOTES, ExportCategory.EXERCISES, ExportCategory.MUSCLE_GROUPS).filter { from.has(it.key) }
            val parts = data.filled() + if (settings.length() > 0) setOf(RestorePart.SETTINGS) else emptySet()
            require(parts.isNotEmpty()) {
                if (stranded.isEmpty()) "There is nothing in this file" else stranded.inWordsWithoutWorkouts()
            }
            return BackupContents(data, false, parts, settings, notes.keys,
                // Where nobody knew the name, the file has the id in its place.
                names ?: (from.records("exercises") + from.records("muscleGroups")).map(::named).filter { it.first != it.second }.toMap(), stranded)
        }

        /** A row of the sets by exercise or by muscle: the only place where files from before 0.26 name an exercise. A row without is no reason to refuse the file. */
        fun named(row: JSONObject): Pair<String, String> = row.optString("exerciseId") to row.optString("exerciseName").ifBlank { row.optString("exerciseId") }

        private fun AppData.filled(): Set<RestorePart> = RestorePart.entries.filterTo(LinkedHashSet()) { part ->
            when (part) {
                RestorePart.WORKOUTS -> history.isNotEmpty()
                RestorePart.TEMPLATES -> routines.isNotEmpty() || templateSplits.isNotEmpty()
                RestorePart.OWN_EXERCISES -> customExercises.isNotEmpty()
                RestorePart.FOOD_LOG -> nutrition.entries.isNotEmpty()
                RestorePart.OWN_FOODS -> nutrition.foods.isNotEmpty() || nutrition.meals.isNotEmpty()
                RestorePart.FOOD_GOALS -> nutrition.goals != NutritionGoals() || preferences.stepGoal != null
                RestorePart.WEIGHT -> scaleWeights.isNotEmpty()
                RestorePart.MEASUREMENTS -> bodyMeasurements.isNotEmpty()
                RestorePart.PHOTOS -> progressPhotos.isNotEmpty()
                RestorePart.STEPS -> healthConnect.dailySteps.isNotEmpty()
                RestorePart.PROFILE -> preferences.displayName != NO_NAME || preferences.weeklyWorkoutGoal != null || onboarding.gender != ProfileGender.UNSPECIFIED || onboarding.heightCm.isNotBlank()
                RestorePart.SETTINGS -> false
                RestorePart.EXERCISE_SETTINGS -> exerciseDefaults.isNotEmpty() || favorites.isNotEmpty()
                RestorePart.GYMS -> gyms.isNotEmpty()
            }
        }

        private fun Workout.withNotes(saved: JSONObject?): Workout {
            if (saved == null) return this
            val entries = saved.records("exercises").associate { it.getString("entryId") to it.optString("notes") }
            return copy(notes = saved.optString("notes"), exercises = exercises.map { it.copy(notes = entries[it.id] ?: it.notes) })
        }
    }
}

/** What someone is called who never said. */
internal const val NO_NAME = "Athlete"

fun List<ExportCategory>.inWordsWithoutWorkouts(): String =
    "The file has ${map { it.label.replaceFirstChar(Char::lowercase) }.inWords()}, but not the finished workouts they belong to"

/** Two records that look exactly the same are still two. */
private fun <T> List<T>.numbered(id: (T) -> String, named: (T, String) -> T): List<T> {
    val seen = HashMap<String, Int>()
    return map { record -> (seen.merge(id(record), 1, Int::plus)!!).let { if (it == 1) record else named(record, "${id(record)}-$it") } }
}

internal fun JSONObject.records(key: String): List<JSONObject> = optJSONArray(key)?.let { list -> List(list.length(), list::getJSONObject) }.orEmpty()

/**
 * Food in a selected file is written by name, for people. Since 0.26 each record also carries itself exactly, under
 * [EXACT]. Before that its id and where its numbers came from were left out, so it is put together from what is
 * readable, is found again by how it looks, and counts as an estimate.
 */
object ReadableFood {
    /** One way to tell a record. [alone]: only when no other record of either side looks like it. */
    internal class Look<T>(val alone: Boolean = false, val of: (T) -> Any)

    internal const val EXACT = "record"
    private const val LOOKS = "restored:"
    private fun id(vararg parts: Any?) = LOOKS + UUID.nameUUIDFromBytes(parts.joinToString("\u0000").toByteArray())
    internal fun known(id: String) = !id.startsWith(LOOKS)

    fun entry(row: JSONObject): FoodEntry = row.optJSONObject(EXACT)?.let(NutritionCodec::decodeEntry) ?: run {
        val serving = serving(row)
        val meal = row.getString("meal").let { label -> Meal.entries.first { it.label == label } }
        FoodEntry(id(row.getString("date"), meal, row.getLong("loggedAt"), serving.name, serving.grams.toFloat()), java.time.LocalDate.parse(row.getString("date")), meal, serving, row.getLong("loggedAt"))
    }

    internal fun food(row: JSONObject): Food = row.optJSONObject(EXACT)?.let(NutritionCodec::decodeFood) ?: run {
        val brand = row.optString("brand"); val barcode = row.optString("barcode")
        Food(id(row.getString("name"), brand, barcode), row.getString("name"), nutrients(row.getJSONObject("nutrients")), brand = brand, barcode = barcode,
            measures = row.records("measures").map { FoodMeasure(it.getString("name"), it.getDouble("amount")) }, byVolume = row.optString("per").endsWith(" ml"))
    }

    internal fun meal(row: JSONObject): SavedMeal = row.optJSONObject(EXACT)?.let(NutritionCodec::decodeMeal) ?: run {
        val items = row.records("items").map(::serving)
        SavedMeal(id(row.getString("name"), items.joinToString { it.name }), row.getString("name"), items, 0)
    }

    internal fun goals(row: JSONObject): NutritionGoals {
        fun goal(key: String) = if (row.isNull(key)) null else row.getInt(key)
        return NutritionGoals(goal("kcal"), goal("protein"), row.optJSONObject("plan")?.let(BodyPlan::decode), goal("carbs"), goal("fat"))
    }

    private fun serving(row: JSONObject): FoodServing {
        val total = nutrients(row.getJSONObject("nutrients"))
        if (row.isNull("amount")) return FoodServing.quick(row.getString("food"), total)
        val grams = row.getDouble("amount")
        val count = if (row.isNull("measureCount")) 0.0 else row.getDouble("measureCount")
        return FoodServing(null, row.getString("food"), FoodKind.RECIPE, "", total * (100 / grams), grams,
            if (row.isNull("measure") || count <= 0) null else FoodMeasure(row.getString("measure"), grams / count), row.optString("unit") == "ml")
    }

    private fun nutrients(row: JSONObject) = Nutrients(Nutrient.entries.map { row.named(it).let { key -> if (row.isNull(key)) null else row.getDouble(key) } })
    private fun JSONObject.named(nutrient: Nutrient) = nutrient.name.lowercase() + "_" + nutrient.unit

    /** The same food at the same moment, whatever its id. The amount may have been put right since. */
    internal fun looks(entry: FoodEntry): Any = listOf(entry.date, entry.meal, entry.loggedAt, entry.serving.name)
    /**
     * What tells an entry, surest first. It may have been moved to another meal, or its food renamed, but the moment it
     * was logged stays: with the name it is enough, and without when nothing else was logged then.
     */
    internal val entryLooks = listOf<Look<FoodEntry>>(Look { looks(it) to it.serving.grams.toFloat() }, Look(of = ::looks), Look { it.loggedAt to it.serving.name }, Look(alone = true) { it.loggedAt })
    /** Two foods or meals may share a name. Then only one that is the same throughout is known to be the same. */
    internal val foodLooks = listOf<Look<Food>>(Look { looks(it) to it.per100g.close() }, Look(alone = true, of = ::looks))
    internal val mealLooks = listOf<Look<SavedMeal>>(Look { meal -> looks(meal) to meal.items.map { it.grams.toFloat() to it.nutrients.close() } }, Look(alone = true, of = ::looks))
    private fun Nutrients.close() = values.map { it?.toFloat() }

    /** [mine] with the amount an older file has for it. What the file does not say, such as where the numbers are from, stays. */
    internal fun amountOf(mine: FoodEntry, saved: FoodEntry): FoodEntry = when {
        mine.serving.isQuickAdd != saved.serving.isQuickAdd -> saved.copy(id = mine.id)
        mine.serving.isQuickAdd -> if (mine.serving.nutrients == saved.serving.nutrients) mine else mine.copy(serving = saved.serving)
        mine.serving.grams.toFloat() == saved.serving.grams.toFloat() -> mine
        else -> mine.copy(serving = mine.serving.copy(grams = saved.serving.grams))
    }
    internal fun looks(food: Food): Any = listOf(food.name, food.brand, food.barcode)
    internal fun looks(meal: SavedMeal): Any = meal.name to meal.items.map { it.name }
}
