package org.openfactor.app

import kotlin.math.abs

/** What the person wrote about one food of a meal. Nothing here is guessed: every word and number is theirs. */
class Remark internal constructor(
    /** Their own words for which kind it is, such as "jowar atta wali roti". Empty when they did not say. */
    val kind: String = "",
    /** The words a food has to go by to be that kind. */
    internal val wanted: List<String> = emptyList(),
    internal val not: List<Denied> = emptyList(),
    /** What one of them weighs. */
    val each: Double? = null,
    /** What all of it weighs. */
    val total: Double? = null,
    /** A weight was given that can be read two ways, or one the answer gives without it standing in the note. */
    val unclear: Boolean = false,
    /** Cooking fat they left out of this very food. */
    internal val without: Set<String> = emptySet(),
)

/** Something it was not. [ordinary] is "not normal roti": the everyday one is wrong, while other rotis are not. */
internal class Denied(val words: List<String>, val ordinary: Boolean, /** "No onion": it was only left out of something. */ val leftOut: Boolean)

/**
 * Reads the note beside a photo on the phone, so what someone said about their food holds even when the answer forgot
 * it. It looks for a kind ("not normal roti, jowar atta wali roti", "the paneer is tofu") and a weight ("20 g each").
 * What it does not understand it leaves alone.
 */
class MealRemarks(words: String, always: List<String>, private val lexicon: FoodWords, /** Whether this is a food people eat by itself. */ private val alone: (String) -> Boolean = { false }) {
    /** What was said about this meal comes before what is true of every meal. */
    private val scopes = listOf(listOf(words), foodNotes(always)).filter { notes -> notes.any(String::isNotBlank) }.map { notes -> Scope(notes) }

    /** [guess] as it was answered, with what the answer says the person wrote. That is only believed if they did write it. */
    fun about(guess: MealGuess): Remark {
        if (scopes.isEmpty()) return Remark()
        val not = scopes.flatMap { it.denied }
        val today = scopes.first().denied
        val kind = scopes.withIndex().firstNotNullOfOrNull { (index, scope) ->
            // "It is not millet today" wins over a remembered "my rotis are millet".
            scope.kind(guess)?.takeUnless { found -> index > 0 && today.any { no -> !no.ordinary && has(found.second, no.words) } }
        }
        val claimed = guess.each?.takeIf { each -> scopes.any { scope -> scope.numbers.any { abs(it - each) < .01 } } }
        val weight = scopes.firstNotNullOfOrNull { it.weight(guess, kind?.second.orEmpty()) }
        return Remark(kind?.first.orEmpty(), kind?.second.orEmpty(), not,
            each = weight?.takeIf { it.of == Weighed.EACH }?.grams ?: claimed, total = weight?.takeIf { claimed == null && it.of == Weighed.ALL }?.grams,
            unclear = claimed == null && (guess.each != null && weight == null || weight?.of == Weighed.EITHER), without = scopes.flatMap { it.without(guess) }.toSet())
    }

    private fun same(a: String, b: String) = lexicon.same(a, b)
    private fun has(all: List<String>, some: List<String>) = some.all { word -> all.any { same(it, word) } }

    private enum class Weighed { EACH, ALL, EITHER }
    private class Weight(val grams: Double, val of: Weighed, val run: Run)
    private class Token(val text: String, val from: Int, val to: Int, val clause: Int) {
        val number = text.toDoubleOrNull() ?: spokenNumbers[text.lowercase()]
        val word = foodWords(text).firstOrNull().orEmpty()
    }
    /** Words that stand together and name something: "jowar atta wali roti". */
    private inner class Run(val first: Int, val last: Int, val clause: Int, all: List<String>, val text: String, /** The word that says it was not this, if there is one. */ val by: String?) {
        val no get() = by != null
        val words = all.filterNot { it in linking || it in everyday || it in noise || it in soft }.ifEmpty { all.filter { it in soft } }
        val ordinary = all.any { it in everyday }
        /** It only points at a food named elsewhere: "each roti", "the roti is …". */
        var pointing = false
    }

    private inner class Scope(notes: List<String>) {
        private val notes = notes.map(::Note)
        val denied = this.notes.flatMap { it.runs }.filter { it.no }.map { Denied(it.words, it.ordinary, it.by !in contrasting + "instead") }
        val numbers = this.notes.flatMap { note -> note.numbers }

        fun kind(guess: MealGuess): Pair<String, List<String>>? {
            val name = named(guess.name).ifEmpty { return null }
            val runs = notes.flatMap { it.runs }.filterNot { it.no }
            // "The paneer is tofu", whatever the photo looked like.
            notes.flatMap { it.equal }.find { (what, _) -> about(what, name) }?.let { (what, kind) ->
                return if (has(name, kind.words)) "" to name else if (has(kind.words, what.words)) kind.text to kind.words else "${what.text} (${kind.text})" to kind.words + what.words
            }
            // They named exactly this one as well, so what else they said is about another.
            runs.find { !it.pointing && has(name, it.words) && has(it.words, name) }?.let { return it.text to it.words }
            notes.flatMap { it.instead }.find { (no, kind) -> about(no, name) || about(kind, name) }?.let { (_, kind) -> return kind.text to kind.words }
            if (runs.any { !it.pointing && has(name, it.words) }) return null
            val said = named(guess.said)
            val meant = runs.find { about(it, name) } ?: runs.find { said.isNotEmpty() && has(it.words, said) } ?: return null
            // "Idli sambar" is two foods, not a kind of sambar.
            if (has(meant.words, name) && alone(meant.words.filterNot { word -> name.any { same(it, word) } }.joinToString(" "))) return null
            return meant.text to meant.words
        }

        fun weight(guess: MealGuess, kind: List<String>): Weight? {
            val name = named(guess.name)
            fun close(run: Run) = run.words.count { word -> (name + kind).any { same(it, word) } } * 3 - run.words.size
            val mine = notes.flatMap { it.weights }.filter { about(it.run, name) || kind.isNotEmpty() && about(it.run, kind) }
            val best = mine.maxOfOrNull { close(it.run) } ?: return null
            val said = mine.filter { close(it.run) == best }
            return if (said.map { it.grams to it.of }.distinct().size == 1) said[0] else Weight(said[0].grams, Weighed.EITHER, said[0].run)
        }

        /** "Dal, no ghee": left out of the dal, not of everything. */
        fun without(guess: MealGuess): Set<String> = notes.flatMap { note ->
            val name = named(guess.name)
            note.runs.filterIndexed { at, run -> run.no && (note.runs.getOrNull(at - 1)?.let { about(it, name) } == true || note.runs.getOrNull(at + 1)?.let { it.clause == run.clause && about(it, name) } == true) }
        }.flatMap { it.words }.filterNot { word -> named(guess.name).any { same(it, word) } }.toSet()
    }

    /** The same food, a kind of it, or it is a kind of that. "Butter naan" is not about "paneer butter masala". */
    private fun about(run: Run, name: List<String>) = run.words.isNotEmpty() && name.isNotEmpty() && (has(name, run.words) || has(run.words, name) || same(run.words.last(), name.last()))
    private fun named(text: String) = foodWords(text).filterNot { it in linking || it in everyday || it in noise || it in soft || it in quiet || it.toDoubleOrNull() != null }

    private inner class Note(text: String) {
        val runs = ArrayList<Run>()
        val equal = ArrayList<Pair<Run, Run>>()
        val instead = ArrayList<Pair<Run, Run>>()
        val weights = ArrayList<Weight>()
        private val tokens = ArrayList<Token>()
        val numbers: List<Double> get() = tokens.mapIndexedNotNull { at, token -> token.number?.let { it * if (tokens.getOrNull(at + 1)?.word == "kg") 1000 else 1 } }

        init {
            var clause = 0
            pieces.findAll(text).forEach { piece ->
                val word = piece.value.lowercase()
                if (word in breaks) clause++ else if (piece.value[0].isLetterOrDigit()) tokens += Token(piece.value, piece.range.first, piece.range.last + 1, clause)
            }
            readRuns(text)
            readKinds()
            readWeights(text)
        }

        private fun isFood(at: Int) = tokens[at].let { it.number == null && it.word.isNotEmpty() && it.word !in quiet && it.word !in linking && it.word !in negating && it.word !in negatingAfter && it.word !in units }

        private fun readRuns(text: String) {
            var no: String? = null
            var at = 0
            while (at < tokens.size) {
                val token = tokens[at]
                if (at > 0 && tokens[at - 1].clause != token.clause) no = null
                if (!isFood(at)) {
                    if (token.word in negating && tokens.getOrNull(at + 1)?.word !in hedges) no = token.word
                    // "Normal roti nahi": said after it.
                    if (token.word in negatingAfter) if (runs.lastOrNull()?.let { it.last == at - 1 && it.clause == token.clause } == true) runs.removeAt(runs.lastIndex).let { runs += Run(it.first, it.last, it.clause, it.all(), it.text, token.word) } else no = token.word
                    at++
                    continue
                }
                var last = at
                var next = at + 1
                while (next < tokens.size && tokens[next].clause == token.clause && (isFood(next) || tokens[next].word in linking || gujaratiNo(next))) { if (isFood(next)) last = next; next++ }
                val run = Run(at, last, token.clause, (at..last).map { tokens[it].word }, text.substring(tokens[at].from, tokens[last].to), no)
                // Only a size or a taste names nothing.
                if (run.words.isNotEmpty()) runs += run
                no = null
                at = last + 1
            }
        }

        private fun Run.all() = (first..last).map { tokens[it].word }
        /** "Bajra no rotlo" is a rotlo of bajra; "roti no ghee" is one without. */
        private fun gujaratiNo(at: Int) = tokens[at].word == "no" && tokens.getOrNull(at + 1)?.word?.endsWith("o") == true
        private fun between(a: Run, b: Run) = (a.last + 1 until b.first).map { tokens[it].word }

        private fun readKinds() {
            var before: Run? = null
            runs.zipWithNext { a, b ->
                val words = between(a, b)
                val linked = words.any { it in being } && words.none { it in placing } && (a.clause == b.clause || b.clause - a.clause == 1 && words.any { it in standing } && "with" !in words)
                when {
                    a.no && !b.no && b.clause - a.clause <= 1 && (linked || shares(a, b) || a.by in contrasting && (a.clause != b.clause || a.by in negatingAfter)) -> {
                        instead += a to b
                        // "The roti is not wheat, it is jowar."
                        before?.let { it.pointing = true; equal += it to b }
                    }
                    !a.no && b.no && (shares(a, b) || !linked && b.by in contrasting + "instead") -> instead += b to a
                    !a.no && !b.no && linked -> { a.pointing = true; equal += a to b }
                }
                before = a.takeIf { !a.no && b.no && linked }
            }
        }
        private fun shares(a: Run, b: Run) = a.words.any { word -> b.words.any { same(it, word) } }

        private fun readWeights(text: String) = tokens.forEachIndexed { at, token ->
            val unit = tokens.getOrNull(at + 1)?.takeIf { it.clause == token.clause }?.word
            if (token.number == null || unit !in weighing) return@forEachIndexed
            if (tokens.getOrNull(at - 1)?.word in negating) return@forEachIndexed
            // "20-25 g" and "20 to 25 g" are taken in the middle.
            val low = tokens.getOrNull(at - 1)?.takeIf { it.number != null && dash.matches(text.substring(it.to, token.from)) } ?: tokens.getOrNull(at - 2)?.takeIf { it.number != null && tokens[at - 1].word == "to" }
            val grams = ((low?.number?.let { (it + token.number) / 2 } ?: token.number) * if (unit == "kg" || unit == "kgs") 1000 else 1).takeIf { it in 1.0..3_000.0 } ?: return@forEachIndexed
            val clause = tokens.filter { it.clause == token.clause }
            val here = runs.filter { !it.no && it.clause == token.clause }
            val run = here.minByOrNull { if (it.last < at) at - it.last else it.first - at } ?: runs.lastOrNull { !it.no && it.last < at } ?: return@forEachIndexed
            val count = tokens.take(run.first).takeLastWhile { it.clause == run.clause }.lastOrNull { it.word !in counting }?.number
            val times = low == null && tokens.getOrNull(at - 1)?.let { it.number != null && it.clause == token.clause || it.word == "x" } == true
            val of = when {
                clause.any { it.word in altogether } -> Weighed.ALL
                times || clause.any { it.word in apiece } || count == 1.0 -> Weighed.EACH
                (count ?: 1.0) > 1 -> Weighed.EITHER
                else -> Weighed.ALL
            }
            if (of == Weighed.EACH && run.words.size == 1) run.pointing = true
            weights += Weight(grams, of, run)
        }
    }

    private companion object {
        fun words(list: String) = list.split(' ').toHashSet()
        val pieces = Regex("\\d+(?:\\.\\d+)?|[\\p{L}\\p{M}]+|[^\\s\\p{L}\\p{M}\\d]|\\n")
        val breaks = words(". , ; : ! ? ( ) & + — and aur plus but or lekin par magar ane और लेकिन અને પણ") + "\n"
        val dash = Regex("\\s*[-–—]\\s*")
        val spokenNumbers = mapOf("one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "ten" to 10.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "fifty" to 50.0,
            "sixty" to 60.0, "hundred" to 100.0, "ek" to 1.0, "do" to 2.0, "teen" to 3.0, "char" to 4.0, "bees" to 20.0, "tees" to 30.0, "pachas" to 50.0, "sau" to 100.0)
        val negating = words("not no without isn aren wasn weren don didn doesn never bina instead बिना")
        val negatingAfter = words("nahi nahin nhi nathi नहीं નથી")
        val contrasting: Set<String?> = words("not isn aren wasn weren nahi nahin nhi नहीं નથી")
        /** "Not sure" and "not much" do not say what it is not. */
        val hedges = words("sure much many too very all enough only just certain idea lot")
        val linking = words("wali wala wale vali vala vale ki ka ke di da de ni nu की का के वाली वाला વાળી")
        val everyday = words("normal plain regular ordinary usual simple standard basic typical common sada saada")
        val noise = words("small big large medium tiny thin thick huge little homemade home fresh hot cold warm leftover tasty delicious good nice same extra more less some other whole half full quarter soft crispy spicy salty light heavy healthy choti chhoti badi bada")
        val soft = words("dish curry sabzi sabji gravy item food meal")
        val being = words("is are was were made using hai hain he che equal मतलब है હતી છે")
        /** Where or for whom, not what. */
        val placing = words("for on in at to by from")
        val apiece = words("each every per apiece average averaged averaging avg har one ek હર हर")
        val altogether = words("total altogether together overall kul")
        val counting = words("piece pc slice of")
        val standing = words("it its they thi these that those")
        val weighing = words("g gm gms gram grm kg kgs ml ग्राम")
        val units = weighing + words("piece pc slice katori bowl plate glass cup tbsp tsp spoon mg kcal calorie cal protein carb x")
        /** Small words around a food that are never part of its name. */
        val quiet = being + placing + words("i m am im ive ve my me we our you your the a an this that these those it its they them there here s t re be been so just actually please only each every per apiece about around approx approximately roughly average averaged averaging " +
            "avg weigh weighing weighed weight total altogether together overall today tonight yesterday always usually alway every everyday instead than rather then also with of as eat eating ate eaten had have having has took taking take drank drink drinking used use cook cooked " +
            "make making added add put contain contains containing instead mean means know think picture photo image which who what where when while because after before if like want wife husband son daughter mother friend finished finish left did do does doe can could will would should " +
            "mera meri mere main maine mai mein kha khaya khayi khaye khate khati khana raha rahi rahe hu hoon hun ho tha thi the se bana bani bane banaya banayi hua hui aaj ye yeh woh wo hamesha har sirf bas ek kul me maru mari મેં મારી मैं मेरी")
    }
}
