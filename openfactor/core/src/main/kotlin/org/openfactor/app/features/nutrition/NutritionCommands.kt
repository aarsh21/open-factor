package org.openfactor.app

import java.time.LocalDate

private val entryOrder = compareBy<FoodEntry>({ it.date }, { it.loggedAt })

private fun NutritionLog.with(added: List<FoodEntry>): NutritionLog {
    if (added.isEmpty()) return this
    val ids = added.mapTo(HashSet()) { it.id }
    val all = ArrayList<FoodEntry>(entries.size + added.size)
    entries.filterNotTo(all) { it.id in ids }
    if (!all.isInOrder()) return copy(entries = (all + added).sortedWith(entryOrder))
    // A log is in order already, and what was just eaten belongs at its end or close to it.
    for (entry in added) {
        var at = all.size
        while (at > 0 && entry.isBefore(all[at - 1])) at--
        all.add(at, entry)
    }
    return copy(entries = all)
}

private fun FoodEntry.isBefore(other: FoodEntry): Boolean = date.compareTo(other.date).let { if (it == 0) loggedAt < other.loggedAt else it < 0 }

private fun List<FoodEntry>.isInOrder(): Boolean {
    for (i in 1 until size) if (this[i].isBefore(this[i - 1])) return false
    return true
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
    if (servings.isEmpty()) return emptyList()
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

/** Compare and change in the same command. Stale sheets and late Undo cannot replace newer entries. */
fun WorkoutCommands.changeFoodEntry(before: FoodEntry, after: FoodEntry): FoodEntry? {
    require(before.id == after.id)
    var saved: FoodEntry? = null
    nutrition { log ->
        if (before !in log.entries) log
        else after.copy(updatedAt = nowMillis()).let { saved = it; log.with(listOf(it)) }
    }
    return saved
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
    var removed = emptyList<FoodEntry>()
    nutrition { log ->
        val (selected, kept) = log.entries.partition { it.id in ids }
        removed = selected
        log.copy(entries = kept)
    }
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
class FoodEdit(
    val food: Food, val before: Food?, val entries: List<FoodEntry>,
    internal val applied: Map<String, FoodServing> = emptyMap(),
)

fun NutritionLog.canUndoFoodEdit(edit: FoodEdit): Boolean =
    edit.food in foods && edit.entries.size == edit.applied.size &&
        entries.all { entry -> edit.applied[entry.id]?.let { it == entry.serving } != false }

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
        edit = FoodEdit(saved, before, corrected.map { it.first }, corrected.associate { it.second.id to it.second.serving })
        log.copy(foods = log.foods.filterNot { it.id == saved.id } + saved).replacing(corrected.map { it.second })
    }
    return edit
}

/** Takes the whole edit back: the food as it was, or gone if it was new, and every entry it corrected. */
fun WorkoutCommands.undoFoodEdit(edit: FoodEdit) = nutrition { log ->
    if (!log.canUndoFoodEdit(edit)) return@nutrition log
    val originals = edit.entries.associate { it.id to it.serving }
    val now = nowMillis()
    log.copy(
        foods = log.foods.filterNot { it.id == edit.food.id } + listOfNotNull(edit.before),
        entries = log.entries.map { entry ->
            originals[entry.id]?.let { entry.copy(serving = it, updatedAt = now) } ?: entry
        },
    )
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
    var removed: Food? = null
    nutrition { log ->
        removed = log.foods.find { it.id == id }
        log.copy(foods = log.foods.filterNot { it.id == id })
    }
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
    var removed: SavedMeal? = null
    nutrition { log ->
        removed = log.meals.find { it.id == id }
        log.copy(meals = log.meals.filterNot { it.id == id })
    }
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
