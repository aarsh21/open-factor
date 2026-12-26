package org.openfactor.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/** Names and order recovered from ExportTimeFrame in the retained source specimen. */
enum class ExportTimeFrame(val label: String) {
    SEVEN_DAYS("Last 7 days"), FOURTEEN_DAYS("Last 14 days"), THIRTY_DAYS("Last 30 days"),
    THIS_MONTH("This month"), LAST_MONTH("Last month"), ALL_TIME("All time");

    /** Local policy: inclusive calendar dates; this month ends today, not in the future. */
    fun dates(today: LocalDate): ClosedRange<LocalDate>? = when (this) {
        SEVEN_DAYS -> today.minusDays(6)..today
        FOURTEEN_DAYS -> today.minusDays(13)..today
        THIRTY_DAYS -> today.minusDays(29)..today
        THIS_MONTH -> today.withDayOfMonth(1)..today
        LAST_MONTH -> today.withDayOfMonth(1).minusMonths(1)..today.withDayOfMonth(1).minusDays(1)
        ALL_TIME -> null
    }
}

/** Every kind of record there is. What a full backup holds beyond these is private to it: photos, drafts and a workout in progress. */
enum class ExportCategory(val key: String, val label: String, val group: String) {
    WORKOUT_LOG("workoutLog", "Finished workouts", "Training"),
    WORKOUT_LOG_NOTES("workoutLogNotes", "Workout notes", "Training"),
    EXERCISES("exercises", "Sets by exercise", "Training"),
    MUSCLE_GROUPS("muscleGroups", "Sets by muscle", "Training"),
    WORKOUTS("workouts", "Templates and splits", "Training"),
    CUSTOM_EXERCISES("customExercises", "Your own exercises", "Training"),
    FOOD_LOG("foodLog", "Food log", "Food"),
    OWN_FOODS("ownFoods", "Your own foods and meals", "Food"),
    FOOD_GOALS("foodGoals", "Food goals", "Food"),
    SCALE_WEIGHT("scaleWeight", "Weight", "Body"),
    BODY_METRICS("bodyMetrics", "Measurements", "Body"),
    STEPS("steps", "Steps", "Body"),
    USER_PROFILE("userProfile", "Profile", "Settings"),
    WORKOUT_SETTINGS("workoutSettings", "Workout settings", "Settings"),
    EXERCISE_SETTINGS("exerciseSettings", "Exercise settings", "Settings"),
    GYM_PROFILES("gymProfiles", "Gym equipment", "Settings"),
}

data class ScopedExportRequest(val timeFrame: ExportTimeFrame = ExportTimeFrame.ALL_TIME, val categories: Set<ExportCategory> = emptySet()) {
    fun validate() = require(categories.isNotEmpty()) { "Select at least one category" }
}

internal const val SCOPED_EXPORT_FORMAT = "open-factor-scoped-export"

/** Part of the data, written to be read elsewhere. Restoring one adds to the app ([BackupContents]) and never replaces it. */
object ScopedDataExport {
    fun document(
        data: AppData,
        catalog: List<Exercise>,
        request: ScopedExportRequest,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): JSONObject {
        request.validate()
        val dates = request.timeFrame.dates(today)
        fun includes(date: LocalDate) = dates == null || date in dates
        val workouts = data.history.filter {
            includes(Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate())
        }.sortedWith(compareBy<Workout> { it.startedAt }.thenBy { it.id })
        val chosen = request.categories
        val exercises = (catalog + data.customExercises).associateBy { it.id }
        val payload = JSONObject()
        // Only selected categories reach the codec; unselected private state is not serialized.
        val encoded = DataCodec.document(AppData(
            history = if (ExportCategory.WORKOUT_LOG in chosen || ExportCategory.EXERCISES in chosen) workouts.map { workout ->
                // Without the exercise itself, its name is all another phone can show.
                workout.copy(notes = "", exercises = workout.exercises.map { it.copy(notes = "", exerciseName = it.exerciseName ?: exercises[it.exerciseId]?.takeIf { own -> own.custom && ExportCategory.CUSTOM_EXERCISES !in chosen }?.name) })
            } else emptyList(),
            scaleWeights = if (ExportCategory.SCALE_WEIGHT in chosen) data.scaleWeights.filter { includes(it.date) } else emptyList(),
            bodyMeasurements = if (ExportCategory.BODY_METRICS in chosen) data.bodyMeasurements.filter { includes(it.date) } else emptyList(),
            routines = if (ExportCategory.WORKOUTS in chosen) data.routines else emptyList(),
            templateSplits = if (ExportCategory.WORKOUTS in chosen) data.templateSplits else emptyList(),
            customExercises = if (ExportCategory.CUSTOM_EXERCISES in chosen) data.customExercises else emptyList(),
            gyms = if (ExportCategory.GYM_PROFILES in chosen) data.gyms else emptyList(),
            exerciseDefaults = if (ExportCategory.EXERCISE_SETTINGS in chosen) data.exerciseDefaults else emptyMap(),
        ))
        chosen.forEach { category ->
            when (category) {
                ExportCategory.SCALE_WEIGHT -> payload.put(category.key, encoded.getJSONArray("scaleWeights"))
                ExportCategory.BODY_METRICS -> payload.put(category.key, encoded.getJSONArray("bodyMeasurements"))
                ExportCategory.WORKOUTS -> {
                    payload.put(category.key, encoded.getJSONArray("routines"))
                    if (data.templateSplits.isNotEmpty()) payload.put("templateSplits", encoded.getJSONArray("templateSplits"))
                }
                ExportCategory.WORKOUT_LOG -> payload.put(category.key, encoded.getJSONArray("history"))
                ExportCategory.GYM_PROFILES -> payload.put(category.key, encoded.getJSONArray("gyms"))
                ExportCategory.CUSTOM_EXERCISES -> payload.put(category.key, encoded.getJSONArray("customExercises"))
                ExportCategory.EXERCISE_SETTINGS -> payload.put(category.key, encoded.getJSONObject("exerciseDefaults"))
                ExportCategory.USER_PROFILE -> payload.put(category.key, JSONObject().put("displayName", data.preferences.displayName)
                    .put("gender", data.onboarding.gender.name)
                    .put("heightCm", data.onboarding.heightCm.bodyDecimal())
                    .put("weeklyWorkoutGoal", data.preferences.weeklyWorkoutGoal))
                ExportCategory.WORKOUT_SETTINGS -> payload.put(category.key, JSONObject()
                    .put("pounds", data.preferences.pounds).put("restSeconds", data.preferences.restSeconds)
                    .put("autoRest", data.preferences.autoRest).put("showRir", data.preferences.showRir)
                    .put("rateEffortAfterExercise", data.preferences.rateEffortAfterExercise)
                    .put("effortPromptTiming", data.preferences.effortPromptTiming.name)
                    .put("workoutKeypad", data.preferences.workoutKeypad)
                    .put("weeklyWorkoutGoal", data.preferences.weeklyWorkoutGoal ?: JSONObject.NULL)
                    .put("exerciseAutoNext", data.preferences.exerciseAutoNext)
                    .put("keepAlive", data.preferences.keepAlive).put("showWorkoutTimer", data.preferences.showWorkoutTimer)
                    .put("showBodyweightContribution", data.preferences.showBodyweightContribution)
                    .put("distanceImperial", data.preferences.distanceImperial)
                    .put("restAfterLastWarmupSet", data.preferences.restAfterLastWarmupSet)
                    .put("restBetweenExercises", data.preferences.restBetweenExercises)
                    .put("supersetAutoNext", data.preferences.supersetAutoNext)
                    .put("restBetweenSidesPercent", data.preferences.restBetweenSidesPercent)
                    .put("palette", data.preferences.palette.name))
                ExportCategory.WORKOUT_LOG_NOTES -> payload.put(category.key, JSONArray(workouts.map { workout ->
                    JSONObject().put("workoutId", workout.id).put("notes", workout.notes)
                        .put("exercises", JSONArray(workout.exercises.map {
                            JSONObject().put("entryId", it.id).put("exerciseId", it.exerciseId).put("notes", it.notes)
                        }))
                }))
                ExportCategory.EXERCISES, ExportCategory.MUSCLE_GROUPS -> payload.put(category.key,
                    JSONArray(workouts.flatMapIndexed { workoutIndex, workout -> workout.exercises.mapIndexed { entryIndex, entry ->
                        val exercise = exercises[entry.exerciseId]
                        val row = JSONObject().put("workoutId", workout.id).put("entryId", entry.id)
                            .put("date", Instant.ofEpochMilli(workout.startedAt).atZone(zone).toLocalDate().toString())
                            .put("exerciseId", entry.exerciseId).put("exerciseName", exercise?.name ?: entry.exerciseName ?: entry.exerciseId)
                        if (category == ExportCategory.MUSCLE_GROUPS) row
                            .put("primaryMuscles", JSONArray(exercise?.muscles ?: emptyList<String>()))
                            .put("secondaryMuscles", JSONArray(exercise?.secondary ?: emptyList<String>()))
                            .put("completedWorkingSetIds", JSONArray(entry.logicalSets().filter { !it.root.warmup && it.logs.any { log -> log.completed } }.map { it.root.id }))
                        else row.put("sets", encoded.getJSONArray("history").getJSONObject(workoutIndex)
                            .getJSONArray("exercises").getJSONObject(entryIndex).getJSONArray("sets"))
                        row
                    } }),
                )
                ExportCategory.STEPS -> payload.put(category.key, JSONArray(data.healthConnect.dailySteps.filter { includes(it.date) }.sortedBy { it.date }
                    .map { JSONObject().put("date", it.date.toString()).put("steps", it.count) }))
                ExportCategory.FOOD_LOG -> payload.put(category.key, JSONArray(data.nutrition.entries.filter { includes(it.date) }.map { entry ->
                    JSONObject().put("date", entry.date.toString()).put("meal", entry.meal.label).put("loggedAt", entry.loggedAt).eaten(entry.serving)
                        .put(ReadableFood.EXACT, NutritionCodec.encodeEntry(entry))
                }))
                ExportCategory.OWN_FOODS -> payload.put(category.key, JSONObject()
                    .put("foods", JSONArray(data.nutrition.foods.map { food ->
                        JSONObject().put("name", food.name).put("brand", food.brand).put("barcode", food.barcode)
                            .put("per", "100 ${food.unit}").put("nutrients", food.per100g.named())
                            .put("measures", JSONArray(food.measures.map { JSONObject().put("name", it.label).put("amount", it.grams).put("unit", food.unit) }))
                            .put("ingredients", food.recipe?.let { recipe -> JSONArray(recipe.items.map { JSONObject().put("name", it.name).put("grams", it.grams) }) } ?: JSONObject.NULL)
                            .put(ReadableFood.EXACT, NutritionCodec.encodeFood(food))
                    }))
                    .put("meals", JSONArray(data.nutrition.meals.map { meal ->
                        JSONObject().put("name", meal.name).put("items", JSONArray(meal.items.map { JSONObject().eaten(it) }))
                            .put(ReadableFood.EXACT, NutritionCodec.encodeMeal(meal))
                    })))
                ExportCategory.FOOD_GOALS -> payload.put(category.key, JSONObject().put("kcal", data.nutrition.goals.kcal ?: JSONObject.NULL)
                    .put("protein", data.nutrition.goals.protein ?: JSONObject.NULL).put("carbs", data.nutrition.goals.carbs ?: JSONObject.NULL).put("fat", data.nutrition.goals.fat ?: JSONObject.NULL)
                    .put("steps", data.preferences.stepGoal ?: JSONObject.NULL).put("plan", data.nutrition.goals.plan?.json()))
            }
        }
        return JSONObject()
            .put("format", SCOPED_EXPORT_FORMAT).put("formatVersion", 1)
            .put("timeFrame", request.timeFrame.name).put("asOfDate", today.toString())
            .put("timeZone", zone.id).put("fromDate", dates?.start?.toString() ?: JSONObject.NULL)
            .put("throughDate", dates?.endInclusive?.toString() ?: JSONObject.NULL)
            .put("policy", "Calendar dates are inclusive. Workouts use their start date in timeZone. Time limits apply to dated records only. Libraries and settings are current snapshots. Visibility does not filter exports. No photos, active sessions, drafts or reference media. Restoring it adds to the app and removes nothing.")
            .put("data", payload)
    }

    private fun JSONObject.eaten(serving: FoodServing) = put("food", serving.name).put("amount", serving.grams.takeUnless { serving.isQuickAdd } ?: JSONObject.NULL)
        .put("unit", serving.unit).put("measure", serving.measure?.label ?: JSONObject.NULL).put("measureCount", serving.measure?.let { serving.count } ?: JSONObject.NULL)
        .put("nutrients", serving.nutrients.named())

    /** By name, for whoever reads the file. What nobody stated is null, never zero. */
    private fun Nutrients.named() = JSONObject().also { json -> Nutrient.entries.forEach { json.put(it.name.lowercase() + "_" + it.unit, this[it] ?: JSONObject.NULL) } }
}
