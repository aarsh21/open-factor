package org.openfactor.app

import java.text.Normalizer
import java.util.BitSet
import java.util.Locale

/** Search identities come from the catalog; a match never creates or substitutes an exercise. */
class ExerciseSearchIndex(exercises: List<Exercise>) {
    private data class Phrase(val text: String, val tokens: List<String>)
    private data class Document(val exercise: Exercise, val name: Phrase, val aliases: List<Phrase>, val metadata: Phrase, val combined: Phrase)
    // Browsing only needs names. Aliases, equipment and muscles are indexed once on a worker.
    private val names = exercises.distinctBy { it.id }.map { it to phrase(it.name) }
    private val documents by lazy { names.map { (exercise, name) ->
        Document(exercise, name, exercise.aliases.map(::phrase).distinct(),
            phrase((listOf(exercise.equipment) + exercise.equipmentOptions + exercise.muscles).joinToString(" ")),
            phrase((listOf(exercise.name, exercise.equipment) + exercise.aliases + exercise.equipmentOptions + exercise.muscles).joinToString(" ")))
    } }
    /** Which documents have a word. Typing asks this first, and only the few that could match are scored. */
    private val vocabulary by lazy {
        val found = HashMap<String, BitSet>()
        documents.forEachIndexed { index, document ->
            for (phrase in document.aliases + document.name + document.metadata + document.combined)
                for (token in phrase.tokens) found.getOrPut(token) { BitSet(documents.size) }.set(index)
        }
        found.entries.toList()
    }
    private val defaultOrder = names.sortedWith(
        compareByDescending<Pair<Exercise, Phrase>> { it.first.searchBoost }.thenBy { it.second.text }.thenBy { it.first.id },
    ).map { it.first }

    fun warmSearch() { vocabulary }

    /** Every document that [score] could give anything: each asked word is one of its words, begins one or nearly is one. */
    private fun candidates(q: Phrase): List<Document> {
        val all = BitSet(documents.size).apply { set(0, documents.size) }
        for (token in q.tokens.distinct()) {
            val some = BitSet(documents.size)
            for ((word, holders) in vocabulary) if (word.startsWith(token) || token.length >= 4 && oneEditApart(token, word)) some.or(holders)
            all.and(some)
        }
        val documents = documents
        return ArrayList<Document>(all.cardinality()).also { found ->
            var next = all.nextSetBit(0)
            while (next >= 0) { found += documents[next]; next = all.nextSetBit(next + 1) }
        }
    }

    fun search(query: String): List<Exercise> {
        if (query.length > 160) return emptyList()
        if (query.isEmpty()) return defaultOrder
        val q = phrase(query)
        if (q.tokens.size > 12) return emptyList()
        if (q.tokens.isEmpty() && query.isNotBlank()) return emptyList()
        if (q.tokens.isEmpty()) return defaultOrder
        return candidates(q).mapNotNull { doc ->
            val score = maxOf(
                score(q, doc.name, 10_000, 8_500, 7_800, 7_000, 4_500),
                doc.aliases.maxOfOrNull { score(q, it, 9_500, 8_000, 7_500, 6_700, 4_300) } ?: 0,
                // Equipment/muscle words help discovery, but never outrank an exercise-name match.
                score(q, doc.metadata, 3_600, 3_500, 3_400, 3_300, 2_100),
                score(q, doc.combined, 3_000, 2_900, 2_800, 2_700, 1_900),
            )
            if (score == 0) null else doc to score
        }.sortedWith(compareByDescending<Pair<Document, Int>> { it.second }
            .thenByDescending { it.first.exercise.searchBoost }
            .thenBy { it.first.name.text }.thenBy { it.first.exercise.id })
            .map { it.first.exercise }
    }

    private fun score(q: Phrase, target: Phrase, exact: Int, prefix: Int, contains: Int, tokens: Int, fuzzy: Int): Int {
        if (target.text.isEmpty()) return 0
        if (target.text == q.text) return exact
        val extra = (target.tokens.size - q.tokens.size).coerceAtLeast(0).coerceAtMost(24)
        if (target.text.startsWith(q.text)) return prefix - extra * 12
        if (q.tokens.size > target.tokens.size) return 0
        var start = target.text.indexOf(q.text)
        while (start >= 0) {
            val end = start + q.text.length
            if ((start == 0 || target.text[start - 1] == ' ') &&
                (end == target.text.length || target.text[end] == ' ')) return contains - extra * 12
            start = target.text.indexOf(q.text, start + 1)
        }
        // Asked of every exercise for every letter typed, so it looks without building anything.
        val used = BooleanArray(target.tokens.size)
        var fuzzyCount = 0
        for (token in q.tokens) {
            var index = target.tokens.unused(used) { it == token }
            if (index < 0 && token.length >= 2) index = target.tokens.unused(used) { it.startsWith(token) }
            if (index < 0 && fuzzy > 0 && fuzzyCount == 0 && token.length >= 4)
                index = target.tokens.unused(used) { oneEditApart(token, it) }.also { if (it >= 0) fuzzyCount++ }
            if (index < 0) return 0
            used[index] = true
        }
        return (if (fuzzyCount == 0) tokens else fuzzy) - extra * 12
    }

    private inline fun List<String>.unused(used: BooleanArray, matches: (String) -> Boolean): Int {
        for (i in indices) if (!used[i] && matches(this[i])) return i
        return -1
    }

    companion object {
        private val marks = Regex("\\p{M}+")
        private val separators = Regex("[^\\p{L}\\p{N}]+")
        private val compound = Regex("\\b(pull|push|chin|sit) ups?\\b")
        private val pullDown = Regex("\\bpull downs?\\b")
        private val deadLift = Regex("\\bdead lifts?\\b")
        private val abbreviations = mapOf(
            "db" to listOf("dumbbell"), "bb" to listOf("barbell"), "kb" to listOf("kettlebell"),
            "bw" to listOf("bodyweight"), "rdl" to listOf("romanian", "deadlift"),
            "ohp" to listOf("overhead", "press"), "bss" to listOf("bulgarian", "split", "squat"),
            "rdls" to listOf("romanian", "deadlift"), "incl" to listOf("incline"), "inc" to listOf("incline"),
            "decl" to listOf("decline"), "cgbp" to listOf("close", "grip", "bench", "press"),
            "benchpress" to listOf("bench", "press"), "legpress" to listOf("leg", "press"),
            "latpulldown" to listOf("lat", "pulldown"),
        )
        private val singular = mapOf(
            "dumbbells" to "dumbbell", "barbells" to "barbell", "kettlebells" to "kettlebell",
            "pushups" to "pushup", "pullups" to "pullup", "chinups" to "chinup", "situps" to "situp",
            "rows" to "row", "presses" to "press", "raises" to "raise", "curls" to "curl",
            "squats" to "squat", "lunges" to "lunge", "extensions" to "extension", "dips" to "dip",
            "deadlifts" to "deadlift", "flyes" to "fly", "flies" to "fly", "calves" to "calf",
            "pulldowns" to "pulldown", "pushdowns" to "pushdown",
            "biceps" to "bicep", "triceps" to "tricep", "lats" to "lat", "delts" to "delt",
        )

        private fun phrase(value: String): Phrase {
            val tokens = (if (value.all { it.code < 128 }) plainWords(value) else words(value))
                .flatMap { abbreviations[it] ?: listOf(it) }.map { singular[it] ?: it }
            return Phrase(tokens.joinToString(" "), tokens)
        }

        private fun words(value: String): List<String> {
            var text = marks.replace(Normalizer.normalize(value, Normalizer.Form.NFKD), "").lowercase(Locale.ROOT)
            text = separators.replace(text, " ").trim()
            if (" up" in text) text = compound.replace(text) { it.groupValues[1] + "up" }
            if ("pull down" in text) text = pullDown.replace(text, "pulldown")
            if ("dead lift" in text) text = deadLift.replace(text, "deadlift")
            return text.split(' ').filter(String::isNotEmpty)
        }

        /** The same as [words] for the catalog's own thousands of names, without a regular expression for each. */
        private fun plainWords(value: String): List<String> {
            val words = ArrayList<String>()
            var start = -1
            for (i in 0..value.length) {
                val inWord = i < value.length && value[i].let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
                if (inWord) { if (start < 0) start = i; continue }
                if (start < 0) continue
                val word = value.substring(start, i).lowercase(Locale.ROOT)
                start = -1
                val whole = when (words.lastOrNull()) {
                    "pull" -> when (word) { "up", "ups" -> "pullup"; "down", "downs" -> "pulldown"; else -> null }
                    "push", "chin", "sit" -> if (word == "up" || word == "ups") words.last() + "up" else null
                    "dead" -> if (word == "lift" || word == "lifts") "deadlift" else null
                    else -> null
                }
                if (whole != null) words[words.lastIndex] = whole else words += word
            }
            return words
        }

        fun normalizedTokens(value: String): List<String> = phrase(value).tokens

        /** Exactly one insertion, deletion, replacement or adjacent transposition; no broad fuzzy fallback. */
        fun oneEditApart(a: String, b: String): Boolean {
            if (b.length < 4 || kotlin.math.abs(a.length - b.length) > 1) return false
            if (a.length == b.length) {
                val first = a.indices.firstOrNull { a[it] != b[it] } ?: return false
                val next = first + 1
                if (a.regionMatches(next, b, next, a.length - next)) return true
                return next < a.length && a[first] == b[next] && a[next] == b[first] &&
                    a.regionMatches(next + 1, b, next + 1, a.length - next - 1)
            }
            val shorter = if (a.length < b.length) a else b
            val longer = if (a.length > b.length) a else b
            var offset = 0
            for (i in shorter.indices) {
                if (shorter[i] != longer[i + offset]) {
                    if (offset != 0 || shorter[i] != longer[i + 1]) return false
                    offset = 1
                }
            }
            return true
        }
    }
}

data class ExerciseCatalogCoverage(val exercises: Int, val customExercises: Int, val videoExercises: Int, val archivedExercises: Int)

fun exerciseCatalogCoverage(exercises: List<Exercise>): ExerciseCatalogCoverage {
    val unique = exercises.distinctBy { it.id }
    return ExerciseCatalogCoverage(unique.size, unique.count { it.custom },
        unique.count { it.clips.isNotEmpty() || !it.video.isNullOrBlank() }, unique.count { it.archived })
}
