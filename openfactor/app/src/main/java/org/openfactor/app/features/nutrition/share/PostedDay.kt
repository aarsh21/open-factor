package org.openfactor.app

import java.time.format.DateTimeFormatter
import java.util.Locale

/** Only what can be printed. No profile, goals, notes, photos, identifiers or times of eating. */
internal data class PostedDay(val date: String, val kcal: String, val meals: List<PostedMeal>, val macros: List<PostedMacro>) {
    val foods = meals.flatMap { it.foods }
    val estimate = when (foods.count { it.ai }) {
        0 -> null
        1 -> "Includes an AI estimate"
        else -> "Includes AI estimates"
    }
    val styles = FoodStyle.entries.filter { it != FoodStyle.RIBBONS || macros.any { macro -> macro.grams != null && macro.grams > 0 } }

    fun spoken(style: FoodStyle) = buildList {
        add(date)
        add("$kcal kcal")
        estimate?.let { add(it) }
        when (style) {
            FoodStyle.CITRUS -> if (macros.any { it.grams != null }) macros.forEach { add(it.spoken) }
            FoodStyle.RIBBONS -> macros.filter { it.grams != null }.forEach { add(it.spoken) }
            FoodStyle.TIFFIN -> meals.forEach { add("${it.name} ${it.kcal.kcalText()}") }
            FoodStyle.RECEIPT -> receipt.forEach { line ->
                add(line.name + if (line.ai) ", AI estimate" else "")
                line.energy?.let { add("$it kcal") }
            }
        }
    }.joinToString()

    /** Keep every meal on even the longest slip. Give each another line in turn while it has more to print. */
    val receipt: List<ReceiptLine> = buildList {
        val limits = IntArray(meals.size)
        var left = 20 - meals.size
        while (left > 0 && meals.indices.any { limits[it] < meals[it].foods.size }) {
            for ((i, meal) in meals.withIndex()) if (left > 0 && limits[i] < meal.foods.size) {
                limits[i]++
                left--
            }
        }
        meals.forEachIndexed { i, meal ->
            add(ReceiptLine(meal.name, meal.kcal.wholeNumber(), heading = true))
            val shown = if (limits[i] < meal.foods.size) limits[i] - 1 else limits[i]
            meal.foods.take(shown).forEach { add(ReceiptLine(it.name, it.kcal.wholeNumber(), ai = it.ai)) }
            if (shown < meal.foods.size) add(ReceiptLine("and ${meal.foods.size - shown} more"))
        }
    }
}

internal data class PostedFood(val name: String, val kcal: Double, val ai: Boolean)
internal data class PostedMeal(val name: String, val foods: List<PostedFood>) {
    val kcal = foods.sumOf { it.kcal }
}
internal data class ReceiptLine(val name: String, val energy: String? = null, val heading: Boolean = false, val ai: Boolean = false)
internal data class PostedMacro(val name: String, val grams: Double?, val partial: Boolean) {
    val amount = grams?.let { "${it.wholeNumber()} g" + if (partial) "+" else "" } ?: "–"
    val spoken = if (grams == null) "$name not stated" else "$name ${grams.wholeNumber()} grams" + if (partial) ", partial total" else ""
}

internal enum class FoodStyle(val label: String) {
    CITRUS("Citrus"), TIFFIN("Tiffin"), RIBBONS("Ribbons"), RECEIPT("Receipt")
}

internal fun NutritionDay.posted(): PostedDay? {
    if (entries.isEmpty()) return null
    val meals = Meal.entries.mapNotNull { meal ->
        val foods = this.meal(meal).map { entry ->
            val food = entry.serving
            PostedFood(food.name, food.nutrients.kcal, food.kind == FoodKind.AI)
        }
        if (foods.isEmpty()) null else PostedMeal(meal.label, foods)
    }
    val macros = listOf(Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT, Nutrient.FIBRE).map { nutrient ->
        val grams = if (totals.missing(nutrient)) null else totals[nutrient]
        PostedMacro(nutrient.label, grams, grams != null && totals.unknownIn(nutrient) > 0)
    }
    // A picture may be opened much later. Its date must still make sense then.
    return PostedDay(date.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)), totals.kcal.wholeNumber(), meals, macros)
}
