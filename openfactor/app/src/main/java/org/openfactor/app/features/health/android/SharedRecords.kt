package org.openfactor.app

import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import java.time.Instant
import java.time.ZoneId

/** An unknown nutrient stays unset; Health Connect must never read it as zero. */
internal fun FoodEntry.record(now: Instant, zone: ZoneId, version: Long): NutritionRecord {
    val start = eatenAt(now, zone)
    fun grams(nutrient: Nutrient) = serving.known(nutrient)?.let(Mass::grams)
    fun milligrams(nutrient: Nutrient) = serving.known(nutrient)?.let(Mass::milligrams)
    val end = maxOf(minOf(start.plusSeconds(60), now), start.plusSeconds(1))
    return NutritionRecord(
        startTime = start, startZoneOffset = zone.rules.getOffset(start),
        endTime = end, endZoneOffset = zone.rules.getOffset(end),
        metadata = Metadata.manualEntry(SharedFood.recordId(id), version),
        name = if (serving.kind == FoodKind.AI) "${serving.name} (AI estimate)" else serving.name,
        mealType = when (meal) {
            Meal.BREAKFAST -> MealType.MEAL_TYPE_BREAKFAST
            Meal.LUNCH -> MealType.MEAL_TYPE_LUNCH
            Meal.SNACKS -> MealType.MEAL_TYPE_SNACK
            Meal.DINNER -> MealType.MEAL_TYPE_DINNER
        },
        energy = serving.known(Nutrient.KCAL)?.let(Energy::kilocalories),
        protein = grams(Nutrient.PROTEIN), totalCarbohydrate = grams(Nutrient.CARBS), totalFat = grams(Nutrient.FAT),
        dietaryFiber = grams(Nutrient.FIBRE), sugar = grams(Nutrient.SUGARS), saturatedFat = grams(Nutrient.SATURATED_FAT),
        sodium = milligrams(Nutrient.SODIUM), calcium = milligrams(Nutrient.CALCIUM), iron = milligrams(Nutrient.IRON),
    )
}

/** Only what is known: no calories are estimated, and no set is given a time nobody recorded. */
internal fun Workout.record(zone: ZoneId, version: Long): ExerciseSessionRecord {
    val start = Instant.ofEpochMilli(startedAt)
    val end = Instant.ofEpochMilli(sessionEnd())
    return ExerciseSessionRecord(
        startTime = start, startZoneOffset = zone.rules.getOffset(start),
        endTime = end, endZoneOffset = zone.rules.getOffset(end),
        metadata = Metadata.manualEntry(SharedWorkout.recordId(id), version),
        exerciseType = if (liftedOrRepeated()) ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            else ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
        title = name,
    )
}
