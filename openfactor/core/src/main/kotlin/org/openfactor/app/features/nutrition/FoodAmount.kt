package org.openfactor.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The amount being chosen for one food. Things you count move by one, and by a half below one; things you
 * fill (katori, glass, plate) move by a half, and by a quarter below a half; grams move by 5 or 10.
 * [fatChange] is teaspoons of oil, ghee or butter more or less than the recipe has.
 */
data class FoodAmount(val food: Food, val measure: FoodMeasure = food.defaultMeasure, val count: Double = 1.0, val fatChange: Double = 0.0) {
    val grams: Double get() = measure.grams * count
    val valid: Boolean get() = grams > 0 && grams <= MAX_FOOD_GRAMS &&
        food.per100g.scaledOrNull(grams / 100) != null &&
        (food.addedFat?.let { fatChange * it.teaspoonGrams in -500.0..500.0 } != false)

    /** Teaspoons of visible fat the recipe puts in this amount; zero when it is not known. */
    val recipeFat: Double get() = food.addedFat?.let { food.addedFatPer100g * grams / 100 / it.teaspoonGrams } ?: 0.0
    val fatSpoons: Double get() = (recipeFat + fatChange).coerceAtLeast(0.0)

    fun more(): FoodAmount = to(next(1)).takeIf { it.valid } ?: this
    fun less(): FoodAmount = to(next(-1))
    fun to(count: Double): FoodAmount = copy(count = count).keepingFat()

    /** The same weight said another way when it lands on a usual portion, otherwise one of the new measure. */
    fun measuredIn(other: FoodMeasure): FoodAmount {
        if (other == measure) return this
        val same = grams / other.grams
        val count = when {
            other.isPlainWeight -> floor(grams + .5).coerceAtLeast(1.0)
            same in .25..12.0 && abs(same * 4 - floor(same * 4 + .5)) < .01 -> same
            else -> 1.0
        }
        return copy(measure = other, count = count).keepingFat()
    }

    fun changeFat(spoons: Double): FoodAmount = copy(fatChange = fatChange + spoons).keepingFat()

    /** There is no less than no oil, and a tiny leftover means "as in the recipe". */
    private fun keepingFat(): FoodAmount {
        if (food.addedFat == null) return copy(fatChange = 0.0)
        val change = fatChange.coerceIn(-recipeFat, 40.0)
        return copy(fatChange = if (abs(change) < .05) 0.0 else change)
    }

    private fun next(direction: Int): Double {
        val step = when {
            measure.isPlainWeight -> if (count < 50 || count == 50.0 && direction < 0) 5.0 else 10.0
            measure.filled -> if (count < .5 || count == .5 && direction < 0) .25 else .5
            else -> if (count < 1 || count == 1.0 && direction < 0) .5 else 1.0
        }
        // From an odd amount (1.3) the first press lands on the nearest step in that direction.
        val steps = count / step
        val target = if (direction > 0) floor(steps + .001) + 1 else ceil(steps - .001) - 1
        return if (target < 1) minOf(count, step) else target * step
    }

    fun serving(): FoodServing = food.serving(measure, count, food.addedFat?.let { fatChange * it.teaspoonGrams } ?: 0.0)
}

private val filledMeasures = setOf("katori", "bowl", "plate", "glass", "cup", "mug", "tumbler", "tbsp", "tsp", "ladle", "handful", "serving", "scoop", "can")
private val FoodMeasure.filled: Boolean get() = label.split(' ').any { it.trim('(', ')', ',') in filledMeasures }

/** What this person last had of it, or one of the food's usual measure. */
fun Food.usualAmount(last: FoodServing?): FoodAmount {
    val measure = last?.measure ?: return FoodAmount(this)
    if (last.byVolume != byVolume) return FoodAmount(this)
    val change = addedFat?.let { last.extraFat / it.teaspoonGrams } ?: 0.0
    // Never carry over the gram weight of a measure whose own weight has since been corrected.
    val current = if (measure.isPlainWeight) measure else measures.find { it.called == measure.called } ?: measure
    return FoodAmount(this, current, last.count, change).to(last.count).takeIf { it.valid } ?: FoodAmount(this)
}

/**
 * What an entry is edited as: its own frozen numbers, with today's measures and recipe fat of the food when it
 * still exists. A quick add has no amount to edit.
 */
fun FoodServing.editable(current: Food?): FoodAmount? {
    val eaten = measure ?: return null
    val measures = (listOf(eaten).filterNot { it.isPlainWeight } + current?.measures.orEmpty()).distinctBy { it.label }
    val food = (current ?: Food(foodId ?: "entry", name, per100g, kind = kind, cite = cite))
        .copy(name = name, per100g = per100g, measures = measures, byVolume = byVolume, kind = kind, cite = cite)
        // A dish worked out for one meal stands in no list, so what it was worked out with is said beside it.
        .let { if (foodId == null && kind == FoodKind.RECIPE && cite.isNotEmpty()) it.copy(note = "Worked out with $cite.") else it }
        .let { if (fat != null && it.addedFat == null) it.copy(addedFat = fat, addedFatPer100g = 0.0) else it }
    return FoodAmount(food, eaten, count, fat?.let { extraFat / it.teaspoonGrams } ?: 0.0)
}

/** One press on the amount keypad: digits, '.' and '<' to delete. At most two decimals, never "00". */
fun typeAmount(text: String, key: Char): String = when {
    key == '<' -> text.dropLast(1)
    key == '.' -> if ('.' in text) text else text.ifEmpty { "0" } + "."
    text == "0" -> "$key"
    '.' in text && text.substringAfter('.').length >= 2 || text.length >= 5 -> text
    else -> text + key
}

private val countNouns = setOf("piece", "slice", "egg", "bowl", "plate", "cup", "mug", "ladle", "can", "scoop", "roll", "tumbler", "peg", "square",
    "biscuit", "date", "fillet", "serving", "thigh", "cob", "sprig", "kebab", "roti", "paratha", "phulka", "bhakri", "naan", "kulcha", "puri", "idli",
    "dosa", "vada", "samosa", "ladoo", "papad", "momo", "chilla", "uttapam", "tikki", "thepla", "cutlet", "handful", "fruit", "bottle", "packet", "cookie",
    "tray", "pack", "jar", "tub", "stick", "bar", "wrap", "burger", "portion", "tablet", "capsule", "cube", "sachet", "pouch", "box")

private val oneOf = Regex("^(?:1|one|an?)\\s+(?=\\D)", RegexOption.IGNORE_CASE)

/** What one of the measure is called. People type "1 tray" as readily as "tray", and both are a tray. */
val FoodMeasure.called: String get() = label.trim().replace(oneOf, "").ifEmpty { label }

/** "100 g" and "10 cashews" bring a number of their own, so how many of them needs a sign between the two. */
val FoodMeasure.numbered: Boolean get() = !isPlainWeight && called.first().let { it.isDigit() || it in "¼½¾" }

/** "2 rotis", "1 tray", "100 g", "2 × 100 g": never two numbers side by side. */
fun FoodMeasure.amount(count: Double): String = when {
    !numbered -> "${count.portionNumber()} ${spoken(count)}"
    count.portionNumber() == "1" -> called
    else -> "${count.portionNumber()} × $called"
}

/** "katori" stays as it is said; "2 rotis", "3 slices", "2 glasses (200 ml)". */
fun FoodMeasure.spoken(count: Double): String {
    if (label.lowercase() in setOf("g", "ml") && !isPlainWeight) return if (count > 1) "servings" else "serving"
    if (count <= 1.0 || numbered) return called
    val words = called.split(' ').toMutableList()
    val end = words.indexOfFirst { it.startsWith("(") }.let { if (it < 0) words.size else it }
    val at = (end - 1 downTo 0).firstOrNull { words[it] in countNouns || words[it] == "glass" || words[it] == "sandwich" || words[it] == "half" } ?: return called
    words[at] = when (words[at]) {
        "glass" -> "glasses"
        "sandwich" -> "sandwiches"
        "half" -> "halves"
        "fruit" -> "fruit"
        "pouch" -> "pouches"
        "box" -> "boxes"
        else -> words[at] + "s"
    }
    return words.joinToString(" ")
}
