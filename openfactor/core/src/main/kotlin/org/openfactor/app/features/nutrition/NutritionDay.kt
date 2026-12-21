package org.openfactor.app

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow

/** Everything a day's screen needs, derived once per log change. */
class NutritionDay(val date: LocalDate, val entries: List<FoodEntry>) {
    val totals = NutrientTotals(entries.map { it.serving })
    private val byMeal = entries.groupBy { it.meal }

    fun meal(meal: Meal): List<FoodEntry> = byMeal[meal].orEmpty()
}

fun NutritionLog.day(date: LocalDate): NutritionDay = NutritionDay(date, entries.filter { it.date == date })

/** Oldest first, one per calendar day; null marks a day without a log, not a day without food. */
fun NutritionLog.week(ending: LocalDate): List<Pair<LocalDate, NutrientTotals?>> {
    val first = ending.minusDays(6)
    val byDate = entries.filter { it.date in first..ending }.groupBy { it.date }
    return (0L..6L).map { first.plusDays(it) }.map { date -> date to byDate[date]?.let { day -> NutrientTotals(day.map { it.serving }) } }
}

/**
 * What this person usually has for [meal], most likely first, each with its latest amount. A log counts
 * half as much every two weeks, and a quarter when it was another meal. Foods already logged for this meal
 * today are left out, so the list always offers the next thing.
 */
fun NutritionLog.usuals(meal: Meal, date: LocalDate, limit: Int = 6): List<FoodServing> {
    val scores = HashMap<String, Double>()
    val latest = HashMap<String, FoodServing>()
    val done = HashSet<String>()
    for (entry in entries) {
        val age = ChronoUnit.DAYS.between(entry.date, date)
        if (age !in 0..USUAL_WINDOW_DAYS) continue
        val key = entry.serving.key
        if (age == 0L && entry.meal == meal) done += key
        scores.merge(key, .5.pow(age / 14.0) * if (entry.meal == meal) 1.0 else .25, Double::plus)
        // Entries are in time order; the same meal's amount wins over another meal's.
        if (entry.meal == meal || key !in latest) latest[key] = entry.serving
    }
    return scores.entries.filter { it.key !in done }.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
        .take(limit).map { latest.getValue(it.key) }
}

data class EarlierMeal(val date: LocalDate, val meal: Meal, val servings: List<FoodServing>) {
    val kcal: Double get() = servings.sumOf { it.nutrients.kcal }
}

/** The last time this meal was logged within a week, offered as one tap while today's is still empty. */
fun NutritionLog.earlierMeal(meal: Meal, date: LocalDate): EarlierMeal? {
    if (entries.any { it.date == date && it.meal == meal }) return null
    val last = entries.lastOrNull { it.meal == meal && it.date < date && it.date >= date.minusDays(7) } ?: return null
    return EarlierMeal(last.date, meal, entries.filter { it.date == last.date && it.meal == meal }.map { it.serving })
}

/** How often each food was logged, to put familiar foods first in search. */
fun NutritionLog.familiarity(): Map<String, Int> = entries.mapNotNull { it.serving.foodId }.groupingBy { it }.eachCount()

/** The serving last used for a food, so a repeat starts from the usual amount. */
fun NutritionLog.lastServing(foodId: String): FoodServing? = entries.lastOrNull { it.serving.foodId == foodId }?.serving

/** "2 rotis", "1½ katori", "150 g": how the amount reads next to a food. */
fun FoodServing.amountLabel(): String {
    val measure = measure ?: return "Calories only"
    val base = if (measure.isPlainWeight) "${grams.foodNumber()} $unit" else "${count.portionNumber()} ${measure.spoken(count)}"
    val fat = fat ?: return base
    val spoons = kotlin.math.abs(extraFat) / fat.teaspoonGrams
    return "$base, ${spoons.portionNumber()} tsp ${if (extraFat > 0) "more" else "less"} ${fat.label}"
}

/** Typed grams: the measure is the unit itself. */
val FoodMeasure.isPlainWeight: Boolean get() = label == "g" || label == "ml"

fun gramMeasure(byVolume: Boolean) = FoodMeasure(if (byVolume) "ml" else "g", 1.0)

/** Quarters read as people say them. */
fun Double.portionNumber(): String {
    val whole = kotlin.math.floor(this + .001).toInt()
    val mark = when {
        kotlin.math.abs(this - whole) < .02 -> ""
        kotlin.math.abs(this - whole - .25) < .02 -> "¼"
        kotlin.math.abs(this - whole - .5) < .02 -> "½"
        kotlin.math.abs(this - whole - .75) < .02 -> "¾"
        else -> return foodNumber(if (this < 10) 2 else 1)
    }
    return if (whole == 0 && mark.isNotEmpty()) mark else "$whole$mark"
}

private const val USUAL_WINDOW_DAYS = 60L
