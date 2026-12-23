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
    /** The person chose this food or its amount, so reading the photo again does not change it back. */
    val settled: Boolean = false,
) {
    /** What the row is called. Until a food is chosen it goes by the person's own words. */
    val name: String get() = serving?.name ?: guess.called
}

/** The person's words where they gave any, otherwise the model's. */
val MealGuess.called: String get() = said.ifEmpty { name }.replaceFirstChar(Char::uppercase)

/**
 * Finds what the model named among the foods this app can vouch for. The name decides; the model's own energy per 100 g
 * only helps to tell apart foods that share a name, such as raw and cooked rice.
 */
class MealMatcher(private val sources: List<(String, Map<String, Int>, Int) -> List<Food>>, private val words: FoodWords, private val familiar: Map<String, Int> = emptyMap()) {
    private class Match(val food: Food, val score: Double)

    /** The notes of one meal, ready to be asked about each of its foods. */
    fun remarks(words: String, always: List<String>) = MealRemarks(words, always, this.words, ::aloneFood) { all -> sources.any { find -> find(all.joinToString(" "), familiar, 10).any { goesBy(it, all) } } }

    /**
     * [remarks] is what the person wrote. A kind they named is only ever matched by a food that goes by all of their
     * words; when there is none, the everyday one does not stand in for it.
     */
    fun item(id: String, answer: MealGuess, photo: Boolean, estimatedBy: String, remarks: MealRemarks? = null): MealItem {
        val heard = remarks?.about(answer) ?: Remark()
        val echoed = foodWords("${answer.name} ${answer.said} ${answer.others.joinToString(" ")}")
        // "Party roti": is it a kind, or only a word? Unless a food goes by it, the answer kept it, or they set it against another, the food stays, to be looked at.
        return item(id, answer, photo, estimatedBy, heard, vague = false).takeIf { it.serving != null && it.serving.kind != FoodKind.AI || heard.firm || heard.wanted.all { it in echoed } }
            ?: item(id, answer, photo, estimatedBy, heard.unnamed(), vague = true)
    }

    private fun item(id: String, answer: MealGuess, photo: Boolean, estimatedBy: String, told: Remark, vague: Boolean): MealItem {
        val guess = answer.weighedAs(told)
        val (denied, matches) = matches(guess, told).partition { denies(told, it.food, guess.name) }
        val strange = told.wanted.filterNot { word -> foodWords(guess.name).any { same(it, word) } }
        // The answer went another way than the person's words. Those still hold, but someone should look.
        val strayed = strange.isNotEmpty()
        // It named the very food they said it was not, and nobody said what it was.
        val wrong = told.wanted.isEmpty() && told.not.any { guess.name.isThis(it) }
        // A pack is no stand-in for the everyday food they ruled out.
        val fit = matches.filter { (told.wanted.isEmpty() || isKind(it.food, told.wanted)) && disagreement(it.food, guess) < NAMESAKE && (denied.isEmpty() || !it.food.unnamedPack(told.wanted + foodWords(guess.name))) }
        fun near(match: Match) = match.score >= CLOSE && (!strayed || foodWords(guess.name).any { word -> goesBy(match.food, listOf(word)) })
        // A food with exactly their words comes before one that only means the same.
        val best = if (wrong) null else fit.firstOrNull { strayed && near(it) && names(it.food).any { name -> name.containsAll(told.wanted - flour) } } ?: fit.firstOrNull()?.takeIf(::near)
        // What the model itself hesitated over comes before foods that only sound alike.
        val second = guess.others.mapNotNull { other -> matches(guess.copy(name = other, others = emptyList(), per100g = null, said = "")).firstOrNull { !denies(told, it.food, guess.name) }?.takeIf { it.score >= CLOSE } }
        val said = matches.filter { strayed && it.food.state != "raw" && it.food.category != "Packaged" && goesBy(it.food, strange) }.take(1)
        val open = best == null && (wrong || strayed || puzzling(told.wanted) && (photo || !guess.sure))
        val made = if (best == null) madeWith(told.wanted, guess, photo) else null
        // Nothing goes by their words, so other kinds of the same thing are offered.
        val kin = if (!open && made == null) emptyList() else told.wanted.lastOrNull(::aloneFood)?.let { plain -> matches(guess.copy(name = plain, others = emptyList(), per100g = null)) }.orEmpty().filterNot { denies(told, it.food, guess.name) || it.food.category == "Packaged" }
        // While the food is still to be chosen, one that only sounds like it ("chilli" for "chilla") is no help.
        val alike = (kin + matches).let { all -> all.filter { match -> !open || told.wanted.isEmpty() || told.wanted.any { word -> names(match.food).any { name -> word in name || name.any { it in words.sameAs(word) } } } } }
        val options = (second + said + alike).map { it.food.id }.distinct().filter { it != best?.food?.id }.take(4)
        if (best == null) {
            if (made != null) return MealItem(id, guess, made, options, doubtful = true)
            return MealItem(id, guess, if (open) null else estimate(guess, estimatedBy), options, doubtful = open || puzzling(told.wanted) || denied.any { it.score >= CLOSE } || told.without.isNotEmpty() || guess.halfWeighed || told.unclear || vague || !guess.sure || guess.per100g == null)
        }
        val serving = best.food.portionOrNull(guess, photo)
        // "Wheat roti" is what a roti is anyway.
        val news = strayed && matches(guess.copy(said = "")).firstOrNull()?.food?.id != best.food.id
        return MealItem(id, guess, serving, options, doubtful = serving == null || !guess.sure || best.score < SAME || news || guess.halfWeighed || told.unclear || vague || best.food.keeps(told.without))
    }

    private fun MealGuess.weighedAs(told: Remark): MealGuess {
        val counted = unit != "g" && unit != "ml"
        val weight = told.total ?: told.each?.let { if (counted) it * amount else null }?.takeIf { it <= 3_000 }
        return copy(said = told.kind.take(60).trim(), each = told.each, total = told.total, grams = weight ?: grams, amount = if (counted) amount else weight ?: amount)
    }

    private fun same(a: String, b: String) = words.same(a, b) || a in vegetable && b in vegetable

    /** Its name, and one other name at a time, without what it says it is made without. */
    private fun names(food: Food): List<List<String>> {
        val main = has(food.brand + " " + food.name)
        return (food.aliases.split(',') + food.hindi.split(',', '/')).map { main + has(it) }
    }
    private fun has(text: String) = foodWords(text).let { all -> all.filterIndexed { at, word -> word !in lacking && all.getOrNull(at - 1) !in lacking && all.getOrNull(at + 1) != "free" } }
    private fun goesBy(food: Food, wanted: List<String>) = names(food).any { name -> wanted.all { word -> name.any { same(it, word) } } }

    /** "Jowar atta wali roti" is a jowar roti: a bread is always made of some flour. */
    private fun isKind(food: Food, wanted: List<String>) = goesBy(food, wanted) || food.category == "Breads" && wanted.filterNot { it in flour }.let { it.size < wanted.size && it.isNotEmpty() && goesBy(food, it) }

    /**
     * The app's own recipe with the flour they named, when it knows that maker's flour. Every word is then accounted for
     * by a food in the app, but nobody measured the dish, so it is always left to be checked.
     */
    private fun madeWith(wanted: List<String>, guess: MealGuess, photo: Boolean): FoodServing? {
        val plain = wanted.lastOrNull(::aloneFood) ?: return null
        val rest = wanted.filterNot { same(it, plain) }.ifEmpty { return null }
        val base = matches(guess.copy(name = plain, others = emptyList(), per100g = null)).firstOrNull { it.score >= SAME }?.food ?: return null
        val recipe = base.recipe ?: return null
        val usual = recipe.items.singleOrNull() ?: return null
        val bag = sources.flatMap { it(rest.joinToString(" "), familiar, 25) }.filter { pack -> pack.brand.isNotEmpty() && foodWords(pack.brand).any { it in rest } && goesBy(pack, rest) && foodWords(pack.name).any { it in flour } }
            .maxWithOrNull(compareBy<Food> { it.prominence }.thenBy { likeness(rest.joinToString(" "), it) }) ?: return null
        val numbers = FoodRecipe(listOf(usual.copy(foodId = bag.id, name = bag.name, per100g = bag.per100g)), recipe.cookedGrams).per100gOrNull() ?: return null
        return base.copy(name = guess.called, per100g = numbers, cite = "${bag.brand} ${bag.name.substringBefore(" (").substringBefore(", raw")}").portionOrNull(guess, photo)?.copy(foodId = null)
    }

    private fun denies(told: Remark, food: Food, called: String): Boolean = told.not.any { no ->
        when {
            no.words.all { word -> told.wanted.any { same(it, word) } } && told.wanted.isNotEmpty() && !no.ordinary -> false
            // "Not normal roti" leaves bajra roti alone.
            no.ordinary || no.leftOut -> food.name.isThis(no)
            // "Chicken, not mutton": a chicken curry stays one, even where another language's name for it says meat.
            else -> no.words.isNotEmpty() && goesBy(food, no.words) && (food.name.isThis(no) || !no.words.all(::aloneFood) || !has(food.name).containsAll(has(called)))
        }
    }
    private fun String.isThis(no: Denied) = if (!no.ordinary) no.words.isNotEmpty() && has(this).let { name -> no.words.all { word -> name.any { same(it, word) } } }
        else substringBefore('(').substringBefore(',').split('/').map(::foodWords).any { name -> name.size == no.words.size && no.words.all { word -> name.any { same(it, word) } } }

    /** A known food with a word beside it that no food here has: nobody can say what that changes. */
    private fun puzzling(wanted: List<String>): Boolean {
        val strange = strangers(wanted)
        return strange.isNotEmpty() && wanted.any { it !in strange && aloneFood(it) }
    }
    private fun strangers(wanted: List<String>) = wanted.filterNot { word -> words.sameAs(word).isNotEmpty() || sources.any { find -> find(word, familiar, 10).any { food -> names(food).any { name -> word in name } } } }
    private fun aloneFood(name: String) = sources.any { find -> find(name, familiar, 10).any { it.state != "raw" && it.category != "Packaged" && likeness(name, it) >= SAME } }
    /** A maker called "Yellows and Whites" is not named by "egg whites". */
    private fun Food.unnamedPack(said: List<String>) = category == "Packaged" && foodWords(brand).let { maker -> maker.filterNot { it in foodWords(name) }.ifEmpty { maker } }.none { it in said }
    /** It is usually made with what they left out. */
    private fun Food.keeps(without: Set<String>) = without.any { goesBy(this, listOf(it)) || addedFat != null && addedFatPer100g > 0 && same(it, addedFat.label) }

    private fun matches(guess: MealGuess, told: Remark = Remark()): List<Match> {
        val found = LinkedHashMap<String, Match>()
        fun weigh(name: String, trust: Double, foods: List<Food>) = foods.forEach { food ->
            // Of two equal names the everyday food comes first, and one this person eats before that.
            val score = trust * likeness(name, food) - disagreement(food, guess) + food.prominence.coerceAtMost(100) / 2_000.0 + if (food.id in familiar) .03 else .0
            if (score > (found[food.id]?.score ?: .3)) found[food.id] = Match(food, score)
        }
        fun look(name: String, trust: Double, further: Boolean = false) {
            weigh(name, trust, sources.flatMap { it(name, familiar, 25) })
            if (!further && found.values.any { it.score >= SAME }) return
            // "Spiced toor dal fry": the search wants every word, so words are let go one at a time.
            val parts = foodWords(name)
            if (parts.size > 1) weigh(name, trust, parts.indices.map { gone -> parts.filterIndexed { index, _ -> index != gone }.joinToString(" ") }
                .flatMap { rest -> sources.flatMap { it(rest, familiar, 15) } }.distinctBy { it.id })
        }
        if (told.wanted.any { word -> foodWords(guess.name).none { same(it, word) } }) look(told.wanted.joinToString(" "), 1.0)
        look(guess.name, 1.0)
        told.without.forEach { look("${guess.name} without $it", 1.0, further = true) }
        told.wanted.filterNot { word -> foodWords(guess.name).any { same(it, word) } }.takeIf { it.isNotEmpty() }?.let { look(it.joinToString(" "), .62) }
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
            when { food.category != "Packaged" -> 0.0; food.brand.isEmpty() -> .15; food.unnamedPack(said) -> .25; else -> 0.0 }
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
        val flour = setOf("atta", "aata", "flour", "आटा")
        val lacking = setOf("no", "without", "less", "बिना")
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
    // What the person weighed is neither rounded nor turned into the usual size.
    if (guess.each != null || guess.total != null) return (guess.ownMeasure(measures.find { it.isA(guess.unit) }) ?: gramMeasure(byVolume)).let { portion(it, guess.grams / it.grams) }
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

/** "roti (20 g)": the size the person gave, called what the food calls it. Null leaves plain grams. */
private fun MealGuess.ownMeasure(like: FoodMeasure?): FoodMeasure? {
    if (unit == "g" || unit == "ml") return null
    val one = each ?: grams / amount
    val name = like?.takeUnless { it.numbered }?.called?.substringBefore(" (") ?: unit
    return if (one <= MAX_FOOD_GRAMS) FoodMeasure("$name (${one.foodNumber(1)} g)", one) else null
}
/** What one weighs is known, but the answer has no count to go with it. */
private val MealGuess.halfWeighed: Boolean get() = each != null && total == null && (unit == "g" || unit == "ml")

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
    val measure = (if (guess.each != null || guess.total != null) guess.ownMeasure(null) else null) ?: if (counted) FoodMeasure(guess.unit, guess.grams / guess.amount) else gramMeasure(volume)
    FoodServing(null, guess.called, FoodKind.AI, by, numbers, guess.grams, measure, volume)
}

/** Weighs the same when it turns out to be another food: a katori of dal is still a katori when it was sambar. */
fun MealItem.choose(food: Food, photo: Boolean): MealItem = copy(serving = food.portionOrNull(guess, photo), doubtful = false, settled = true,
    options = (listOfNotNull(serving?.foodId) + options).filter { it != food.id }.distinct().take(4))

/** The person's own words with the model's numbers, for someone who would rather have an estimate than another food. */
fun MealItem.estimated(by: String): MealItem? = estimate(guess, by)?.let { copy(serving = it, doubtful = false, settled = true) }

/** Whether typed text reads as a meal rather than the name of one food. */
fun readsAsMeal(text: String): Boolean {
    val typed = text.trim()
    if (typed.length < 6 || Barcode.digits(typed) != null) return false
    val parts = typed.split(Regex("\\s+"))
    return parts.size >= 5 || parts.size >= 2 && (typed.any { it in ",+&\n;" } || parts.any { it.lowercase() in joining } || parts.dropLast(1).any { part -> part.all(Char::isDigit) || part.lowercase() in counts })
}

private val joining = setOf("and", "aur", "plus", "with", "और", "અને", "ane")
private val counts = setOf("one", "two", "three", "four", "five", "half", "ek", "do", "teen", "char", "aadha", "एक", "दो", "तीन", "½", "1½")
