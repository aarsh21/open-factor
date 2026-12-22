package org.openfactor.app

import java.time.LocalDate

private val entryOrder = compareBy<FoodEntry>({ it.date }, { it.loggedAt })

private fun NutritionLog.with(added: List<FoodEntry>): NutritionLog {
    if (added.isEmpty()) return this
    val ids = added.mapTo(HashSet()) { it.id }
    return copy(entries = (entries.filterNot { it.id in ids } + added).sortedWith(entryOrder))
}

private fun WorkoutCommands.nutrition(block: (NutritionLog) -> NutritionLog) = update { it.copy(nutrition = block(it.nutrition)) }

/** Logs [servings] in one durable save and returns the new records, so the caller can offer an undo. */
fun WorkoutCommands.logFood(servings: List<FoodServing>, date: LocalDate, meal: Meal): List<FoodEntry> {
    val now = nowMillis()
    val added = servings.mapIndexed { index, serving -> FoodEntry(date = date, meal = meal, serving = serving, loggedAt = now + index) }
    // Logging is also the opt-in: whoever logs a food wants to find it again.
    update { it.copy(nutrition = it.nutrition.with(added), preferences = it.preferences.copy(foodTracking = true)) }
    return added
}

fun WorkoutCommands.logFood(serving: FoodServing, date: LocalDate, meal: Meal): FoodEntry = logFood(listOf(serving), date, meal).single()

/** Changes the amount, meal or day of an entry that is still in the log. */
fun WorkoutCommands.updateFoodEntry(entry: FoodEntry) = nutrition { log ->
    if (log.entries.none { it.id == entry.id }) log else log.with(listOf(entry.copy(updatedAt = nowMillis())))
}

fun WorkoutCommands.deleteFoodEntries(ids: Set<String>): List<FoodEntry> {
    val removed = data.value.nutrition.entries.filter { it.id in ids }
    nutrition { log -> log.copy(entries = log.entries.filterNot { it.id in ids }) }
    return removed
}

/** Puts back exactly what was removed; an entry that is present again is left alone. */
fun WorkoutCommands.restoreFoodEntries(removed: List<FoodEntry>) = nutrition { log ->
    val present = log.entries.mapTo(HashSet()) { it.id }
    log.with(removed.filterNot { it.id in present })
}

/** Creates or replaces a food of the person's own. A recipe's numbers always follow its ingredients. */
fun WorkoutCommands.saveOwnFood(food: Food): Food {
    val saved = food.copy(
        name = food.name.trim(), kind = if (food.recipe == null) FoodKind.CUSTOM else FoodKind.MY_RECIPE,
        per100g = food.recipe?.per100g() ?: food.per100g, updatedAt = nowMillis(),
        // What described the bundled food it may have started from no longer applies. A label copied from a photo cites nothing, and says so for good.
        cite = "", source = food.source.takeIf { food.recipe == null && food.cite.isEmpty() }.orEmpty(), note = "", hindi = "", aliases = "", category = "", region = "", state = "", prominence = 0,
    )
    nutrition { log -> log.copy(foods = log.foods.filterNot { it.id == saved.id } + saved) }
    return saved
}

/** Logged days keep their own frozen values, so deleting a food never changes the past. */
fun WorkoutCommands.deleteOwnFood(id: String): Food? {
    val removed = data.value.nutrition.foods.find { it.id == id }
    nutrition { log -> log.copy(foods = log.foods.filterNot { it.id == id }) }
    return removed
}

fun WorkoutCommands.restoreOwnFood(food: Food) = nutrition { log ->
    if (log.foods.any { it.id == food.id }) log else log.copy(foods = log.foods + food)
}

fun WorkoutCommands.saveMeal(name: String, items: List<FoodServing>, id: String = newId()): SavedMeal {
    val saved = SavedMeal(id, name.trim(), items, nowMillis())
    nutrition { log -> log.copy(meals = log.meals.filterNot { it.id == id } + saved) }
    return saved
}

fun WorkoutCommands.deleteSavedMeal(id: String): SavedMeal? {
    val removed = data.value.nutrition.meals.find { it.id == id }
    nutrition { log -> log.copy(meals = log.meals.filterNot { it.id == id }) }
    return removed
}

fun WorkoutCommands.restoreSavedMeal(meal: SavedMeal) = nutrition { log ->
    if (log.meals.any { it.id == meal.id }) log else log.copy(meals = log.meals + meal)
}

fun WorkoutCommands.saveNutritionGoals(goals: NutritionGoals) = nutrition { it.copy(goals = goals) }

/** Hides or shows food everywhere. The log itself is never touched. */
fun WorkoutCommands.setFoodTracking(on: Boolean) = update { it.copy(preferences = it.preferences.copy(foodTracking = on)) }
