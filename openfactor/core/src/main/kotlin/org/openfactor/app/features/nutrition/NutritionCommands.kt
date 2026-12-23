package org.openfactor.app

import java.time.LocalDate

private val entryOrder = compareBy<FoodEntry>({ it.date }, { it.loggedAt })

private fun NutritionLog.with(added: List<FoodEntry>): NutritionLog {
    if (added.isEmpty()) return this
    val ids = added.mapTo(HashSet()) { it.id }
    return copy(entries = (entries.filterNot { it.id in ids } + added).sortedWith(entryOrder))
}

/** Changes entries where they stand: a corrected food does not move down its meal. */
private fun NutritionLog.replacing(changed: List<FoodEntry>): NutritionLog {
    if (changed.isEmpty()) return this
    val byId = changed.associateBy { it.id }
    return copy(entries = entries.map { byId[it.id] ?: it })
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

/** Only the meal changes, on the entry as it is now. Null when it is gone or no longer at [from]. */
fun WorkoutCommands.moveFoodEntry(id: String, from: Meal, to: Meal): FoodEntry? {
    var moved: FoodEntry? = null
    nutrition { log ->
        val entry = log.entries.find { it.id == id && it.meal == from }
        if (entry == null) log else entry.copy(meal = to, updatedAt = nowMillis()).let { moved = it; log.with(listOf(it)) }
    }
    return moved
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

/** What was logged of a food would come to more than an entry can hold with its new numbers. Nothing was saved. */
class FoodTooDense : IllegalArgumentException("What you logged of this would be more than fits. Check the numbers and the serving weight.")

/** A saved food, what it replaced and the log entries it corrected, as they were. */
class FoodEdit(val food: Food, val before: Food?, val entries: List<FoodEntry>)

/**
 * Creates or replaces a food of the person's own, and corrects what was logged of it on [days] in the same save.
 * [entryId] is the entry it was edited from, which follows even when it was a bundled food until now: [from], whose
 * servings say whether one of them was renamed. Throws [FoodTooDense] rather than leave an entry behind on its old numbers.
 */
fun WorkoutCommands.saveFoodEdit(food: Food, days: Set<LocalDate> = emptySet(), entryId: String? = null, from: Food? = null): FoodEdit {
    val saved = food.asOwn(nowMillis())
    var edit = FoodEdit(saved, null, emptyList())
    nutrition { log ->
        val before = log.foods.find { it.id == saved.id }
        val corrected = log.entries.filter { it.id == entryId || it.serving.foodId == saved.id && it.date in days }
            .mapNotNull { entry -> saved.corrected(entry.serving, before ?: from).takeIf { it != entry.serving }?.let { entry to entry.copy(serving = it, updatedAt = saved.updatedAt) } }
        edit = FoodEdit(saved, before, corrected.map { it.first })
        log.copy(foods = log.foods.filterNot { it.id == saved.id } + saved).replacing(corrected.map { it.second })
    }
    return edit
}

/** Takes the whole edit back: the food as it was, or gone if it was new, and every entry it corrected. */
fun WorkoutCommands.undoFoodEdit(edit: FoodEdit) = nutrition { log ->
    log.copy(foods = log.foods.filterNot { it.id == edit.food.id } + listOfNotNull(edit.before))
        .replacing(edit.entries.map { it.copy(updatedAt = nowMillis()) })
}

/**
 * The same amount of the food as it is now. A serving that was renamed or weighed again is still that serving; one that
 * was taken off the food, which leaves the next one first just as it was, keeps the weight that was eaten.
 */
private fun Food.corrected(eaten: FoodServing, before: Food?): FoodServing {
    val measure = eaten.measure ?: return eaten
    val now = when {
        measure.isPlainWeight -> gramMeasure(byVolume)
        else -> measures.find { it.called == measure.called }
            ?: measures.firstOrNull()?.takeIf { new -> before != null && before.measures.firstOrNull()?.called == measure.called && before.measures.none { it.called == new.called && it.grams == new.grams } } ?: measure
    }
    val fat = addedFat?.let { eaten.extraFat / it.teaspoonGrams } ?: 0.0
    // A new weight can make a large amount impossible. What was eaten then stands in grams, with the new numbers.
    return FoodAmount(this, now, eaten.count, fat).to(eaten.count).takeIf { it.valid }?.serving()
        ?: FoodAmount(this, gramMeasure(byVolume), eaten.grams, fat).to(eaten.grams).takeIf { it.valid }?.serving() ?: throw FoodTooDense()
}

fun WorkoutCommands.saveOwnFood(food: Food): Food = saveFoodEdit(food).food

/** A recipe's numbers always follow its ingredients. */
private fun Food.asOwn(now: Long): Food {
    val food = this
    return food.copy(
        name = food.name.trim(), kind = if (food.recipe == null) FoodKind.CUSTOM else FoodKind.MY_RECIPE,
        per100g = food.recipe?.per100g() ?: food.per100g, updatedAt = now,
        // What described the bundled food it may have started from no longer applies. A label copied from a photo cites nothing, and says so for good.
        cite = "", source = food.source.takeIf { food.recipe == null && food.cite.isEmpty() }.orEmpty(), note = "", hindi = "", aliases = "", category = "", region = "", state = "", prominence = 0,
    )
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

/** Questions about a goal that were left half way are forgotten: finishing them later must not replace this one. */
fun WorkoutCommands.saveNutritionGoals(goals: NutritionGoals) = update {
    it.copy(nutrition = it.nutrition.copy(goals = goals), onboarding = it.onboarding.copy(profileDraft = it.onboarding.profileDraft?.withoutGoal()))
}

/** Hides or shows food everywhere. The log itself is never touched. */
fun WorkoutCommands.setFoodTracking(on: Boolean) = update { it.copy(preferences = it.preferences.copy(foodTracking = on)) }
