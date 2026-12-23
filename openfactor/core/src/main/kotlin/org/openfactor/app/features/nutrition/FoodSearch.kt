package org.openfactor.app

import java.text.Normalizer

/** Groups of words that mean the same food: aloo, potato, batata, आलू. */
class FoodWords(text: String) {
    private val groups = HashMap<String, MutableSet<String>>()

    init {
        for (line in text.lineSequence()) {
            val words = foodWords(line)
            for (word in words) groups.getOrPut(word) { HashSet() } += words
        }
    }

    fun sameAs(word: String): Set<String> = groups[word].orEmpty()

    /** One word for the other: the same spelling, sound or meaning. */
    fun same(a: String, b: String): Boolean = a == b || b in sameAs(a) || a.length > 2 && b.length > 2 && foodSound(a) == foodSound(b)
}

/**
 * Offline search over names, other names, Hindi and brands. Every query word must match something. In order:
 * the word itself, a word that means the same, the start of a word, a spelling that sounds the same, one or
 * two wrong letters. Plain everyday foods and foods this person eats come first.
 */
class FoodSearchIndex(foods: List<Food>, private val words: FoodWords) {
    private class Document(val food: Food, val name: List<String>, val all: Set<String>, val fullNames: Set<String>)
    private class Hit(val document: Int, val weight: Int)

    private val documents = foods.map { food ->
        val name = foodWords(food.name)
        val others = (food.aliases.split(',') + food.hindi.split(',', '/', '(') + if ('(' in food.name) listOf(food.name.substringBefore('(')) else emptyList())
            .filter { it.isNotBlank() }.map(::foodWords)
        val fullNames = others.mapTo(HashSet(others.size)) { it.asked().joinToString(" ") }
        // Two words people run together: gulabjamun, vadapav.
        Document(food, name, name.toSet() + name.zipWithNext { a, b -> a + b } + others.flatten() + foodWords(food.brand), fullNames)
    }
    private val postings = HashMap<String, MutableList<Hit>>()
    private val sounds = HashMap<String, MutableSet<String>>()

    init {
        documents.forEachIndexed { index, document ->
            for (word in document.all) {
                val at = document.name.indexOf(word)
                postings.getOrPut(word) { ArrayList(2) } += Hit(index, if (at == 0) 120 else if (at > 0) 104 else 96)
            }
        }
        for (word in postings.keys) sounds.getOrPut(foodSound(word)) { HashSet(2) } += word
    }

    private val vocabulary = postings.keys.toTypedArray().also { it.sort() }
    private val soundVocabulary = sounds.keys.toTypedArray().also { it.sort() }

    fun search(query: String, familiar: Map<String, Int> = emptyMap(), limit: Int = 40): List<Food> {
        val wanted = foodWords(query.take(100)).asked().take(8).ifEmpty { return emptyList() }
        val scores = wanted.map(::matches)
        val shared = scores.minBy { it.size }.keys.filter { document -> scores.all { document in it } }
        return shared.map { index -> documents[index] to scores.sumOf { it.getValue(index) } + quality(documents[index], wanted, familiar) }
            .sortedWith(compareByDescending<Pair<Document, Int>> { it.second }.thenBy { it.first.food.name.length }.thenBy { it.first.food.id })
            .take(limit).map { it.first.food }
    }

    /** The best score of one typed word against each document. */
    private fun matches(word: String): Map<Int, Int> {
        val found = HashMap<Int, Int>()
        fun add(term: String, percent: Int) = postings[term]?.forEach { hit ->
            found.merge(hit.document, hit.weight * percent / 100, ::maxOf)
        }
        add(word, 100)
        words.sameAs(word).forEach { add(it, if (it == word) 100 else 92) }
        vocabulary.startingWith(word) { term ->
            add(term, 78)
            if (word.length >= 3) words.sameAs(term).forEach { add(it, 62) }
        }
        val sound = foodSound(word)
        if (sound.length >= 2) {
            sounds[sound]?.forEach { term -> add(term, 84); words.sameAs(term).forEach { add(it, 74) } }
            if (word.length >= 3) soundVocabulary.startingWith(sound) { key -> sounds.getValue(key).forEach { add(it, 58) } }
        }
        // Only a word that matched nothing is read as a slip: fuzzy hits would otherwise bury good ones.
        if (found.isEmpty() && word.length >= 4) {
            val allowed = if (word.length >= 7) 2 else 1
            for (term in vocabulary) if (withinEdits(word, term, allowed)) {
                add(term, 48)
                words.sameAs(term).forEach { add(it, 44) }
            }
        }
        return found
    }

    private fun quality(document: Document, wanted: List<String>, familiar: Map<String, Int>): Int {
        val food = document.food
        var score = food.prominence * 9 / 20 - (document.name.size - wanted.size).coerceIn(0, 6) * 5
        // A food that goes by exactly these words comes before one that only contains them: muri, khar, baati.
        if (document.name == wanted || wanted.joinToString(" ") in document.fullNames) score += 60
        // Someone logging a meal means the cooked food, unless they say otherwise. Fruit and nuts are eaten as they are.
        if (food.state == "raw" && food.category !in eatenRaw) score += if (wanted.none { it in rawWords }) -34 else 24
        if (food.mine) score += 45
        familiar[food.id]?.let { score += 90 + 4 * it.coerceAtMost(15) }
        return score
    }

    private inline fun Array<String>.startingWith(prefix: String, use: (String) -> Unit) {
        var index = binarySearch(prefix).let { if (it < 0) -it - 1 else it }
        while (index < size && this[index].startsWith(prefix)) use(this[index++])
    }

    private companion object {
        fun List<String>.asked() = filterNot { it in fillers }.distinct()

        val fillers = setOf("ki", "ka", "ke", "with", "and", "aur", "wali", "wala", "of", "nu", "no", "ni", "na", "की", "का", "के", "और", "નું", "નો", "ની", "ના", "અને")
        val eatenRaw = setOf("Fruit", "Dry fruit & nuts", "Dairy")
        val rawWords = setOf("raw", "uncooked", "kaccha", "kacha", "dry", "flour", "कच्चा", "कच्ची")
    }
}

private val separators = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private val latinMarks = Regex("[\\u0300-\\u036f]")

/** Lower case words without accents; Hindi keeps its vowel signs and loses only the dot under a letter. */
internal fun foodWords(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(latinMarks, "").replace("\u093c", "")
    return separators.split(plain).filter(String::isNotEmpty).map { word ->
        if (word.length > 3 && word.endsWith("s") && !word.endsWith("ss") && word[0] < '\u0250') word.dropLast(1) else word
    }
}

/** Indian names have no fixed Latin spelling: pakoda/pakora, aloo/aalu, chhole/chole, sabzi/sabji agree here. */
internal fun foodSound(word: String): String {
    if (word[0] >= '\u0250') return word
    val out = StringBuilder(word.length)
    var index = 0
    while (index < word.length) {
        val letter = word[index]
        val next = word.getOrNull(index + 1)
        val sound = when {
            letter == 'o' && next == 'o' -> { index++; 'u' }
            letter == 'e' && next == 'e' -> { index++; 'i' }
            letter == 'p' && next == 'h' -> { index++; 'f' }
            letter == 'c' && next == 'k' -> { index++; 'k' }
            letter == 'h' && index > 0 && word[index - 1] in "bcdghjkst" -> null
            letter == 'c' && next != 'h' -> 'k'
            letter == 'q' -> 'k'
            letter == 'w' -> 'v'
            letter == 'z' -> 'j'
            letter == 'd' && index > 1 -> 'r'
            letter == 'y' && index == word.length - 1 -> 'i'
            else -> letter
        }
        if (sound != null && (out.isEmpty() || out.last() != sound)) out.append(sound)
        index++
    }
    // A final short vowel is the first thing people drop or swap.
    if (out.length > 3 && out.last() in "aeiou") out.setLength(out.length - 1)
    return out.toString()
}

/** Damerau-Levenshtein within [allowed], with an early exit; the first letter must be right. */
internal fun withinEdits(a: String, b: String, allowed: Int): Boolean {
    if (a[0] != b[0] || kotlin.math.abs(a.length - b.length) > allowed) return false
    var older = IntArray(b.length + 1)
    var before = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        var best = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var value = minOf(before[j] + 1, row[j - 1] + 1, before[j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) value = minOf(value, older[j - 2] + 1)
            row[j] = value
            best = minOf(best, value)
        }
        if (best > allowed) return false
        older = before
        before = row
    }
    return before[b.length] <= allowed
}
