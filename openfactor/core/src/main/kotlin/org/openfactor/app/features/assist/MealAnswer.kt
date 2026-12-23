package org.openfactor.app

import org.json.JSONObject

/** One food as the model named it, after every value was checked. Its numbers are a claim, not a fact. */
data class MealGuess(
    val name: String, val others: List<String>, val amount: Double, val unit: String, val grams: Double,
    /** Null when the numbers were missing or impossible. */
    val per100g: Nutrients?, val sure: Boolean,
    /** What the person called it, when they said which kind it is. Never the model's words. */
    val said: String = "",
    /** What one of them weighs, or all of it, when the person said so. It wins over the app's own measures. */
    val each: Double? = null, val total: Double? = null,
)

/** Reads the foods while the answer is still arriving, so each can be shown as soon as it is complete. */
class MealAnswer {
    private val list = AiList("foods")
    /** The list was closed: nothing is missing from it. */
    val complete: Boolean get() = list.complete
    var count = 0
        private set

    /** The foods completed by these words. */
    fun add(words: String): List<MealGuess> = list.add(words).mapNotNull { food -> if (count < MAX_FOODS) food.guess()?.also { count++ } else null }

    private companion object { const val MAX_FOODS = 30 }
}

private fun JSONObject.guess(): MealGuess? {
    val name = foodName(opt("name")) ?: return null
    fun number(key: String) = (opt(key) as? Number)?.toDouble()?.takeIf(Double::isFinite)
    val grams = number("grams")?.takeIf { it in 1.0..3_000.0 }
    val amount = number("amount")?.takeIf { it > 0 && it <= 3_000 }
    val unit = (opt("unit") as? String)?.lowercase()?.takeIf { it in mealUnits } ?: "g"
    if (grams == null && amount == null) return null
    val counted = unit != "g" && unit != "ml"
    val each = number("each")?.takeIf { it in 1.0..3_000.0 }
    val weight = grams ?: if (counted && each != null) (each * amount!!).takeIf { it <= 3_000 } ?: return null else if (unit == "g" || unit == "ml") amount!! else return null
    val values = listOf("kcal", "protein", "carbs", "fat").map(::number)
    val numbers = if (values.any { it == null || it < 0 } || values[0]!! > 902 || values.drop(1).sumOf { it!! } > 105) null
        else Nutrients.of(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
    val others = optJSONArray("others")?.let { list -> (0 until list.length()).mapNotNull { foodName(list.opt(it)) } }.orEmpty()
    return MealGuess(name, others.filterNot { it.equals(name, true) }.distinct().take(3), if (counted) (amount ?: 1.0).coerceAtMost(50.0) else weight,
        // Too little energy for its own protein, carbs and fat is impossible. Too much can be alcohol, so it is only doubted.
        unit, weight, numbers?.takeUnless { it.energyLooksWrong() && it.kcal < 4 * it.protein + 4 * it.carbs + 9 * it.fat },
        sure = opt("sure") == true && numbers?.energyLooksWrong() != true, said = foodName(opt("said")).orEmpty(), each = each)
}

/** A name is shown and searched for, nothing more: no line breaks, no hidden marks, no addresses. */
internal fun foodName(value: Any?): String? = (value as? String)
    ?.filterNot { it.isISOControl() && it != '\n' || Character.getType(it) == Character.FORMAT.toInt() }?.split(blanks)?.joinToString(" ")?.trim()?.take(60)?.trim()
    ?.takeIf { it.any(Char::isLetter) && "://" !in it }

private val blanks = Regex("\\s+")
