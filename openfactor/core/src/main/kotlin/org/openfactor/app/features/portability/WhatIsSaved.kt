package org.openfactor.app

/** Everything somebody has put into the app, counted and named, most of it first by how much work it was. A backup holds all of it. */
fun AppData.whatIsSaved(): List<String> = listOf(
    history.size to ("workout" to "workouts"),
    nutrition.entries.size to ("food eaten" to "foods eaten"),
    nutrition.foods.size + nutrition.meals.size to ("food or meal of your own" to "foods and meals of your own"),
    scaleWeights.size to ("weigh-in" to "weigh-ins"),
    bodyMeasurements.size to ("day of measurements" to "days of measurements"),
    progressPhotos.sumOf { it.photos.size } to ("progress photo" to "progress photos"),
    healthConnect.dailySteps.size to ("day of steps" to "days of steps"),
    routines.size to ("template" to "templates"),
    customExercises.size to ("exercise of your own" to "exercises of your own"),
).filter { it.first > 0 }.map { (count, name) -> count.counted(name.first, name.second) }

/**
 * Whether a whole backup can take the place of this without a loss. The gym every phone starts with, which has
 * [everything], is none, and neither is how the app looks.
 */
fun AppData.nothingToLose(everything: Set<String>): Boolean = whatIsSaved().isEmpty() && active == null && workoutDraft == null && programs.isEmpty() && programDraft == null &&
    templateSplits.isEmpty() && favorites.isEmpty() && exerciseDefaults.isEmpty() && nutrition == NutritionLog() &&
    preferences.stepGoal == null && preferences.foodNotes.isEmpty() && profileUnset() &&
    gyms.map { it.copy(id = "") } in listOf(emptyList(), listOf(GymProfile("", "Everything gym", equipmentIds = everything)))

internal fun AppData.profileUnset() = preferences.displayName == NO_NAME && preferences.weeklyWorkoutGoal == null && onboarding.gender == ProfileGender.UNSPECIFIED && onboarding.heightCm.isBlank()

fun Int.counted(one: String, many: String): String = "%,d ".format(java.util.Locale.ROOT, this) + if (this == 1) one else many

/** "2 workouts, 5 weigh-ins and 1 template" */
fun List<String>.inWords(): String = if (size < 2) joinToString() else dropLast(1).joinToString(", ") + " and " + last()
