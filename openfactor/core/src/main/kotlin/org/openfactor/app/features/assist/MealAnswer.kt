package org.openfactor.app

import org.json.JSONObject

/** One food as the model named it, after every value was checked. Its numbers are a claim, not a fact. */
data class MealGuess(
    val name: String, val others: List<String>, val amount: Double, val unit: String, val grams: Double,
    /** Null when the numbers were missing or impossible. */
    val per100g: Nutrients?, val sure: Boolean,
)

/**
 * Reads the answer while it is still arriving, so each food can be shown as soon as it is complete. The text is data
 * from outside: one thing is looked for, a list of foods, and everything else is dropped.
 */
class MealAnswer {
    private val text = StringBuilder()
    private var at = 0
    private var inside = false
    /** The list was closed: nothing is missing from it. */
    var complete = false
        private set
    var count = 0
        private set

    /** The foods completed by these words. */
    fun add(words: String): List<MealGuess> {
        if (complete || words.isEmpty()) return emptyList()
        if (text.length + words.length > MAX_LENGTH) throw AiException(AiProblem.UNREADABLE)
        text.append(words)
        if (!inside) {
            val start = opening() ?: return emptyList()
            inside = true
            at = start
        }
        val found = ArrayList<MealGuess>()
        while (true) {
            while (at < text.length && (text[at].isWhitespace() || text[at] == ',')) at++
            if (at >= text.length) break
            if (text[at] == ']') { complete = true; break }
            if (text[at] != '{') throw AiException(AiProblem.UNREADABLE)
            val end = objectEnd(at) ?: break
            val food = runCatching { JSONObject(text.substring(at, end)) }.getOrNull() ?: throw AiException(AiProblem.UNREADABLE)
            at = end
            if (count < MAX_FOODS) food.guess()?.let { found += it; count++ }
        }
        return found
    }

    /** Past any thinking out loud, to the first item of "foods". */
    private fun opening(): Int? {
        val from = if (text.trimStart().startsWith("<think>")) text.indexOf("</think>").also { if (it < 0) return null } else 0
        return foods.find(text, from)?.let { it.range.last + 1 }
    }

    private fun objectEnd(start: Int): Int? {
        var depth = 0
        var quoted = false
        var index = start
        while (index < text.length) {
            val letter = text[index]
            if (quoted) { if (letter == '\\') index++ else if (letter == '"') quoted = false }
            else when (letter) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> if (--depth == 0) return index + 1
            }
            index++
        }
        return null
    }

    private companion object {
        const val MAX_LENGTH = 60_000
        const val MAX_FOODS = 30
        val foods = Regex("\"foods\"\\s*:\\s*\\[")
    }
}

private fun JSONObject.guess(): MealGuess? {
    val name = foodName(opt("name")) ?: return null
    fun number(key: String) = (opt(key) as? Number)?.toDouble()?.takeIf(Double::isFinite)
    val grams = number("grams")?.takeIf { it in 1.0..3_000.0 }
    val amount = number("amount")?.takeIf { it > 0 && it <= 3_000 }
    val unit = (opt("unit") as? String)?.lowercase()?.takeIf { it in mealUnits } ?: "g"
    if (grams == null && amount == null) return null
    val weight = grams ?: if (unit == "g" || unit == "ml") amount!! else return null
    val values = listOf("kcal", "protein", "carbs", "fat").map(::number)
    val numbers = if (values.any { it == null || it < 0 } || values[0]!! > 902 || values.drop(1).sumOf { it!! } > 105) null
        else Nutrients.of(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
    val others = optJSONArray("others")?.let { list -> (0 until list.length()).mapNotNull { foodName(list.opt(it)) } }.orEmpty()
    val counted = unit != "g" && unit != "ml"
    return MealGuess(name, others.filterNot { it.equals(name, true) }.distinct().take(3), if (counted) (amount ?: 1.0).coerceAtMost(50.0) else weight,
        // Too little energy for its own protein, carbs and fat is impossible. Too much can be alcohol, so it is only doubted.
        unit, weight, numbers?.takeUnless { it.energyLooksWrong() && it.kcal < 4 * it.protein + 4 * it.carbs + 9 * it.fat },
        sure = opt("sure") == true && numbers?.energyLooksWrong() != true)
}

/** A name is shown and searched for, nothing more: no line breaks, no hidden marks, no addresses. */
private fun foodName(value: Any?): String? = (value as? String)
    ?.filterNot { it.isISOControl() && it != '\n' || Character.getType(it) == Character.FORMAT.toInt() }?.split(blanks)?.joinToString(" ")?.trim()?.take(60)?.trim()
    ?.takeIf { it.any(Char::isLetter) && "://" !in it }

private val blanks = Regex("\\s+")
