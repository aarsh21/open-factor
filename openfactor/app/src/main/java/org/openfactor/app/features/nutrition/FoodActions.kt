package org.openfactor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Every food edit, each with its own way back. A rejected save changes nothing and offers nothing. */
@Stable
internal class FoodActions(
    private val commands: WorkoutCommands,
    private val feel: Feel,
    private val offerUndo: (String, (AppData) -> Boolean, () -> Boolean) -> Unit,
) {
    fun log(servings: List<FoodServing>, date: LocalDate, meal: Meal): List<FoodEntry> {
        var added = emptyList<FoodEntry>()
        runPersistenceAction { added = commands.logFood(servings, date, meal) }
        // Only a saved log is felt: a failed one must not feel like success.
        if (added.isNotEmpty()) feel.play(Touch.LOGGED)
        return added
    }

    /** False when nothing was saved. */
    fun logWithUndo(servings: List<FoodServing>, date: LocalDate, meal: Meal): Boolean {
        val added = log(servings, date, meal).ifEmpty { return false }
        val what = added.singleOrNull()?.serving?.name ?: counted(added.size, "food")
        offerUndo("Added $what to ${meal.label.lowercase()}", present(added)) { runPersistenceAction { remove(added) } }
        return true
    }

    fun remove(entries: List<FoodEntry>) {
        commands.deleteFoodEntries(entries.mapTo(HashSet()) { it.id })
        feel.play(Touch.UNDONE)
    }

    fun deleteWithUndo(entries: List<FoodEntry>): Boolean {
        var removed = emptyList<FoodEntry>()
        if (!runPersistenceAction { removed = commands.deleteFoodEntries(entries.mapTo(HashSet()) { it.id }) } || removed.isEmpty()) return false
        offerUndo("${removed.singleOrNull()?.serving?.name ?: counted(removed.size, "food")} removed",
            { data -> data.nutrition.entries.none { entry -> removed.any { it.id == entry.id } } },
        ) { runPersistenceAction { commands.restoreFoodEntries(removed) } }
        return true
    }

    fun update(before: FoodEntry, after: FoodEntry): Boolean {
        if (before.copy(updatedAt = 0) == after.copy(updatedAt = 0)) return true
        var saved: FoodEntry? = null
        if (!runPersistenceAction { saved = commands.changeFoodEntry(before, after) }) return false
        val current = saved ?: return false
        offerUndo("${after.serving.name} changed", { current in it.nutrition.entries },
        ) { runPersistenceAction { commands.changeFoodEntry(current, before) } }
        return true
    }

    /** The same food at another meal of the same day. False when it could not be moved: it stays where it was, or it is gone. */
    fun move(entry: FoodEntry, to: Meal): Boolean {
        if (entry.meal == to) return true
        var moved: FoodEntry? = null
        if (!runPersistenceAction { moved = commands.moveFoodEntry(entry.id, entry.meal, to) }) return false
        val now = moved ?: return false
        feel.play(Touch.LOGGED)
        offerUndo("${now.serving.name} moved to ${to.label.lowercase()}", { data -> data.nutrition.entries.any { it.id == entry.id && it.meal == to } },
        ) { runPersistenceAction { commands.moveFoodEntry(entry.id, to, entry.meal) } }
        return true
    }

    fun saveMeal(name: String, items: List<FoodServing>): Boolean {
        var saved: SavedMeal? = null
        runPersistenceAction { saved = commands.saveMeal(name, items) }
        val meal = saved ?: return false
        offerUndo("${meal.name} saved", { data -> meal in data.nutrition.meals }) { runPersistenceAction { commands.deleteSavedMeal(meal.id) } }
        return true
    }

    fun deleteMeal(meal: SavedMeal): Boolean {
        var deleted: SavedMeal? = null
        if (!runPersistenceAction { deleted = commands.deleteSavedMeal(meal.id) }) return false
        val removed = deleted ?: return false
        offerUndo("${removed.name} deleted", { data -> data.nutrition.meals.none { it.id == removed.id } }) { runPersistenceAction { commands.restoreSavedMeal(removed) } }
        return true
    }

    /** What was logged of it on [days] follows, and one Undo takes back both. */
    fun saveFood(food: Food, days: Set<LocalDate>, entryId: String, from: Food?): Food? {
        var saved: FoodEdit? = null
        runPersistenceAction { saved = commands.saveFoodEdit(food, days, entryId.ifEmpty { null }, from) }
        val edit = saved ?: return null
        if (edit.before != null || edit.entries.isNotEmpty()) offerUndo("${edit.food.name} changed", { data -> data.nutrition.canUndoFoodEdit(edit) },
        ) { runPersistenceAction { commands.undoFoodEdit(edit) } }
        return edit.food
    }

    fun deleteFood(food: Food): Boolean {
        var deleted: Food? = null
        if (!runPersistenceAction { deleted = commands.deleteOwnFood(food.id) }) return false
        val removed = deleted ?: return false
        offerUndo("${removed.name} deleted", { data -> data.nutrition.foods.none { it.id == removed.id } }) { runPersistenceAction { commands.restoreOwnFood(removed) } }
        return true
    }

    fun saveGoals(goals: NutritionGoals): Boolean = runPersistenceAction { commands.saveNutritionGoals(goals) }

    private fun present(added: List<FoodEntry>): (AppData) -> Boolean = { data -> data.nutrition.entries.containsAll(added) }
}

/** The person's foods first, then the bundled ones: what an id means right now. */
internal class FoodFinder(private val log: NutritionLog, private val library: FoodLibrary?) {
    private val mine = log.foods.associateBy { it.id }
    private val last by lazy { HashMap<String, FoodServing>().apply { for (entry in log.entries) entry.serving.foodId?.let { put(it, entry.serving) } } }

    fun find(id: String): Food? = mine[id] ?: library?.find(id)

    /** The person's own label comes first: they had the pack in their hands. */
    fun withBarcode(digits: String): Food? = log.foods.filter { it.barcode.isNotEmpty() && Barcode.key(it.barcode) == Barcode.key(digits) }.maxByOrNull { it.updatedAt }
        ?: library?.withBarcode(digits)

    fun current(meal: SavedMeal) = meal.copy(items = meal.items.map(::again))

    fun usual(food: Food): FoodAmount = food.usualAmount(last[food.id])

    /** An earlier serving logged again: same amount, with the food's present numbers when it still exists. */
    fun again(serving: FoodServing): FoodServing = serving.foodId?.let(::find)?.usualAmount(serving)?.serving() ?: serving
}

/** Refreshes with the clock while visible, so an app left open since lunch offers dinner. */
@Composable
internal fun rememberMealNow(): Meal {
    var meal by remember { mutableStateOf(Meal.at(LocalTime.now())) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                meal = Meal.at(LocalTime.now())
                delay(60_000L)
            }
        }
    }
    return meal
}

internal fun Double.wholeNumber(): String = String.format(Locale.US, "%,d", roundToInt())
internal fun Double.kcalText(): String = wholeNumber() + " kcal"

/** "~" marks a number worked out from a typical recipe; the detail page says how. */
internal val FoodServing.kcalShort: String get() = (if (kind.estimate) "~" else "") + nutrients.kcal.wholeNumber()

internal fun Nutrient.amount(value: Double?): String = when {
    value == null -> "Not stated"
    this == Nutrient.KCAL -> value.kcalText()
    else -> "${value.foodNumber()} $unit"
}

internal fun LocalDate.dayTitle(today: LocalDate): String = when (this) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> format(DateTimeFormatter.ofPattern(if (year == today.year) "EEE d MMM" else "d MMM yyyy"))
}

/** A stretch of days as people say it: 21 – 27 Dec, or with the year once it is another one. */
internal fun ClosedRange<LocalDate>.spoken(today: LocalDate): String {
    val year = if (endInclusive.year == today.year && start.year == today.year) "" else " yyyy"
    val from = if (start.year != endInclusive.year) "d MMM yyyy" else if (start.month != endInclusive.month) "d MMM" else "d"
    return start.format(DateTimeFormatter.ofPattern(from)) + " – " + endInclusive.format(DateTimeFormatter.ofPattern("d MMM$year"))
}

internal fun LocalDate.longDay(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
