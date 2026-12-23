package org.openfactor.app

import kotlin.math.abs
import kotlin.math.ln

/** One row of a meal being checked: what will be logged, and what else it could be. Nothing is logged from here by itself. */
data class MealItem(
    val id: String, val guess: MealGuess,
    /** Null only when neither the app nor the model has numbers for it: the person picks a food or removes it. */
    val serving: FoodServing?,
    /** Bundled or own foods it could be instead, best first, never the chosen one. */
    val options: List<String> = emptyList(),
    /** The model was not sure, or the food in the app is close rather than the same. A person's own choice clears it. */
    val doubtful: Boolean = false,
    /** Put there by the person, not found in the photo. */
    val added: Boolean = false,
)

/**
 * Finds what the model named among the foods this app can vouch for. The name decides; the model's own energy per 100 g
 * only helps to tell apart foods that share a name, such as raw and cooked rice.
 */
class MealMatcher(private val sources: List<(String, Map<String, Int>, Int) -> List<Food>>, private val words: FoodWords, private val familiar: Map<String, Int> = emptyMap()) {
    private class Match(val food: Food, val score: Double)

    fun item(id: String, guess: MealGuess, photo: Boolean, estimatedBy: String): MealItem {
        val matches = matches(guess)
        val best = matches.firstOrNull { disagreement(it.food, guess) < NAMESAKE }?.takeIf { it.score >= CLOSE }
        // What the model itself hesitated over comes before foods that only sound alike.
        val second = guess.others.mapNotNull { other -> matches(guess.copy(name = other, others = emptyList(), per100g = null)).firstOrNull()?.takeIf { it.score >= CLOSE } }
        val options = (second + matches).map { it.food.id }.distinct().filter { it != best?.food?.id }.take(4)
        if (best == null) return MealItem(id, guess, estimate(guess, estimatedBy), options, doubtful = !guess.sure || guess.per100g == null)
        val serving = best.food.portionOrNull(guess, photo)
        return MealItem(id, guess, serving, options, doubtful = serving == null || !guess.sure || best.score < SAME)
    }

    private fun matches(guess: MealGuess): List<Match> {
        val found = LinkedHashMap<String, Match>()
        fun weigh(name: String, trust: Double, foods: List<Food>) = foods.forEach { food ->
            // Of two equal names the everyday food comes first, and one this person eats before that.
            val score = trust * likeness(name, food) - disagreement(food, guess) + food.prominence.coerceAtMost(100) / 2_000.0 + if (food.id in familiar) .03 else .0
            if (score > (found[food.id]?.score ?: .3)) found[food.id] = Match(food, score)
        }
        fun look(name: String, trust: Double) {
            weigh(name, trust, sources.flatMap { it(name, familiar, 25) })
            if (found.values.any { it.score >= SAME }) return
            // "Spiced toor dal fry": the search wants every word, so words are let go one at a time.
            val parts = foodWords(name)
            if (parts.size > 1) weigh(name, trust, parts.indices.map { gone -> parts.filterIndexed { index, _ -> index != gone }.joinToString(" ") }
                .flatMap { rest -> sources.flatMap { it(rest, familiar, 15) } }.distinctBy { it.id })
        }
        look(guess.name, 1.0)
        // Another name counts for less: it was the model's second thought.
        guess.others.forEach { look(it, .62) }
        return found.values.sortedByDescending { it.score }
    }

    /** 1 for the same name in any spelling or language, less for every word only one of them has. */
    private fun likeness(name: String, food: Food): Double {
        val said = foodWords(name).filterNot { it in small }.ifEmpty { return 0.0 }
        // "Curd / dahi" is two whole names; in "Dal / mix paratha" only the longer half is one.
        val halves = food.name.substringBefore('(').substringBefore(',').split('/').map(::foodWords).let { all -> all.filter { half -> half.size == all.maxOf { it.size } } }
        // The main name with its detail ("Egg, boiled"), without it, and every other name the food goes by.
        return maxOf(compare(said, foodWords(food.brand + " " + food.name)), compare(said, foodWords(food.name)), halves.maxOf { compare(said, it) } - if (',' in food.name) .06 else .02,
            (food.aliases.split(',') + food.hindi.split(',', '/')).maxOf { compare(said, foodWords(it)) } - .03) -
            (if (food.state == "raw" && food.category !in asTheyAre && "raw" !in said) .15 else 0.0) -
            // A pack is only meant when its maker was named.
            when { food.category != "Packaged" -> 0.0; food.brand.isEmpty() -> .15; foodWords(food.brand).none { it in said } -> .25; else -> 0.0 }
    }

    private fun compare(said: List<String>, name: List<String>): Double {
        val wanted = name.filterNot { it in small }
        if (wanted.isEmpty()) return 0.0
        val joined = said.joinToString("") == wanted.joinToString("")
        if (joined) return 1.0
        val left = wanted.toMutableList()
        var shared = 0.0
        for (word in said) {
            val at = left.indexOfFirst { it == word || it in words.sameAs(word) || foodSound(it) == foodSound(word) || it in vegetable && word in vegetable }
            if (at >= 0) { shared += if (word in plain) .5 else 1.0; left.removeAt(at) }
        }
        fun weight(list: List<String>) = list.sumOf { if (it in plain) .5 else 1.0 }
        return 2 * shared / (weight(said) + weight(wanted))
    }

    /** Nothing up to a third apart, then steeply more: 130 and 365 kcal are not the same rice. */
    private fun disagreement(food: Food, guess: MealGuess): Double {
        val claimed = guess.per100g?.kcal ?: return 0.0
        if (abs(claimed - food.per100g.kcal) < 35) return 0.0
        val apart = abs(ln((food.per100g.kcal + 5) / (claimed + 5)))
        return ((apart - .3) * .8).coerceIn(0.0, .6)
    }

    private companion object {
        const val SAME = .8
        const val CLOSE = .7
        /** Nearly twice the energy, or half of it: the same word for another food. */
        const val NAMESAKE = .25
        val small = setOf("ki", "ka", "ke", "with", "and", "aur", "of", "no", "a", "the", "in", "style", "home", "homemade", "indian", "fresh")
        /** Words that say little about which food it is. */
        val plain = setOf("plain", "cooked", "steamed", "boiled", "curry", "sabzi", "sabji", "gravy", "masala", "dish", "white", "whole", "hot", "mixed", "mix", "piece", "sweet", "simple", "regular", "medium", "ripe",
            "raw", "fry", "fried", "stir", "roasted", "grilled", "slice", "sliced", "chopped", "wedge", "seed", "small", "large", "big")
        val vegetable = setOf("veg", "vegetable", "veggie")
        val asTheyAre = setOf("Fruit", "Dry fruit & nuts", "Dairy", "Vegetables")
    }
}

/** The food's own home measure where the model counted in one; otherwise the weight it gave. */
fun Food.portion(guess: MealGuess, photo: Boolean): FoodServing =
    requireNotNull(portionOrNull(guess, photo)) { "Check the portion size" }

fun Food.portionOrNull(guess: MealGuess, photo: Boolean): FoodServing? {
    fun portion(measure: FoodMeasure, count: Double) = FoodAmount(this, measure, count).takeIf { it.valid }?.serving()
    // A roti that was seen is small or large; a roti that was said is the usual one.
    val unit = if (guess.unit == "g" || guess.unit == "ml") null else measures.filter { it.isA(guess.unit) }.minByOrNull { if (photo) abs(it.grams * guess.amount - guess.grams) else 0.0 }
    val filled = guess.unit in fills
    return when {
        unit == null || unit.grams * guess.amount > MAX_FOOD_GRAMS -> portion(gramMeasure(byVolume), if (guess.grams < 20) guess.grams else Math.round(guess.grams / 5) * 5.0)
        // In words the count is what was said, whatever the model thinks it weighs.
        !photo -> portion(unit, guess.amount)
        // In a photo the size was seen: a fuller glass is a glass and a quarter, a much bigger piece is weighed.
        filled -> portion(unit, (Math.round(guess.grams / unit.grams * 4) / 4.0).coerceAtLeast(.25))
        unit.grams * guess.amount / guess.grams in .6..1.7 -> portion(unit, guess.amount)
        else -> portion(gramMeasure(byVolume), Math.round(guess.grams / 5).coerceAtLeast(1) * 5.0)
    }
}

private val fills = setOf("katori", "bowl", "plate", "glass", "cup", "tbsp", "tsp")
private val notPieces = setOf("katori", "bowl", "plate", "ladle", "glass", "cup", "mug", "tbsp", "tsp", "handful", "tumbler", "can", "bottle", "peg", "pinch", "g", "ml", "100", "10", "serving", "slice", "scoop", "pack", "sachet")

private fun FoodMeasure.isA(unit: String): Boolean {
    val words = label.split(' ')
    return when (unit) {
        "piece" -> words.none { it.trim('(', ')', ',') in notPieces }
        "cup" -> "cup" in words || "mug" in words
        "glass" -> "glass" in words || "tumbler" in words
        "plate" -> words[0] == "plate"
        else -> words[0] == unit
    }
}

/** The model's own numbers, for a food the app does not have. The name says what it is; [by] says who guessed. */
private fun estimate(guess: MealGuess, by: String): FoodServing? = guess.per100g?.let { numbers ->
    val counted = guess.unit != "g" && guess.unit != "ml"
    val volume = guess.unit == "ml"
    if (counted && guess.grams / guess.amount > MAX_FOOD_GRAMS) return null
    val measure = if (counted) FoodMeasure(guess.unit, guess.grams / guess.amount) else gramMeasure(volume)
    FoodServing(null, guess.name.replaceFirstChar(Char::uppercase), FoodKind.AI, by, numbers, guess.grams, measure, volume)
}

/** Weighs the same when it turns out to be another food: a katori of dal is still a katori when it was sambar. */
fun MealItem.choose(food: Food, photo: Boolean): MealItem = copy(serving = food.portionOrNull(guess, photo), doubtful = false,
    options = (listOfNotNull(serving?.foodId) + options).filter { it != food.id }.distinct().take(4))

/** Whether typed text reads as a meal rather than the name of one food. */
fun readsAsMeal(text: String): Boolean {
    val typed = text.trim()
    if (typed.length < 6 || Barcode.digits(typed) != null) return false
    val parts = typed.split(Regex("\\s+"))
    return parts.size >= 5 || parts.size >= 2 && (typed.any { it in ",+&\n;" } || parts.any { it.lowercase() in joining } || parts.dropLast(1).any { part -> part.all(Char::isDigit) || part.lowercase() in counts })
}

private val joining = setOf("and", "aur", "plus", "with", "और", "અને", "ane")
private val counts = setOf("one", "two", "three", "four", "five", "half", "ek", "do", "teen", "char", "aadha", "एक", "दो", "तीन", "½", "1½")
