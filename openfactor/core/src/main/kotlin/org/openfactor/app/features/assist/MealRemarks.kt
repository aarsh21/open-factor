package org.openfactor.app

import kotlin.math.abs
import kotlin.math.ln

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
    /** They set this kind against another ("not normal roti, zorbo roti") or named its flour, so it is surely a kind. */
    internal val firm: Boolean = false,
) {
    /** Everything but the kind. */
    internal fun unnamed() = Remark(not = not, each = each, total = total, unclear = unclear, without = without)
}

/** Something it was not. [ordinary] is "not normal roti": the everyday one is wrong, while other rotis are not. */
internal class Denied(val words: List<String>, val ordinary: Boolean, /** "No onion": it was only left out of something. */ val leftOut: Boolean)

/**
 * Reads the note beside a photo on the phone, so what someone said about their food holds even when the answer forgot
 * it. It looks for a kind ("not normal roti, jowar atta wali roti", "the paneer is tofu") and a weight ("20 g each").
 * What it does not understand it leaves alone: a good answer made worse is no better than a note forgotten.
 */
class MealRemarks(
    words: String, always: List<String>, private val lexicon: FoodWords,
    /** Whether this is a food people eat by itself. */
    private val alone: (String) -> Boolean = { false },
    /** Whether a food goes by all of these words. */
    private val dish: (List<String>) -> Boolean = { false },
) {
    /** What was said about this meal comes before what is true of every meal. */
    private val scopes = listOf(listOf(words), foodNotes(always)).filter { notes -> notes.any(String::isNotBlank) }.map { notes -> Scope(notes) }

    /** [guess] as it was answered, with what the answer says the person wrote. That is only believed if they did write it. */
    fun about(guess: MealGuess): Remark {
        if (scopes.isEmpty()) return Remark()
        val not = scopes.flatMap { it.denied }
        val today = scopes.first().denied
        val kind = scopes.withIndex().firstNotNullOfOrNull { (index, scope) ->
            // "It is not millet today" wins over a remembered "my rotis are millet".
            scope.kind(guess)?.takeUnless { found -> index > 0 && today.any { no -> !no.ordinary && has(found.words, no.words) } }
        }
        val claimed = guess.each?.takeIf { each -> scopes.any { scope -> scope.numbers.any { abs(it - each) < .01 } } && abs(ln(each * guess.amount / guess.grams)) < ln(3.2) }
        val weight = scopes.firstNotNullOfOrNull { it.weight(guess, kind?.words.orEmpty()) }
        val told = weight != null && weight.of != Weighed.EITHER || claimed == null
        return Remark(kind?.text.orEmpty(), kind?.words.orEmpty(), not,
            each = if (told) weight?.takeIf { it.of == Weighed.EACH }?.grams else claimed, total = weight?.takeIf { told && it.of == Weighed.ALL }?.grams,
            unclear = told && (guess.each != null && weight == null || weight?.of == Weighed.EITHER || weight?.sure == false) || kind == null && scopes.any { it.several(guess) },
            without = scopes.flatMap { it.without(guess) }.toSet(), firm = kind?.firm == true)
    }

    private fun same(a: String, b: String) = lexicon.same(a, b)
    private fun has(all: List<String>, some: List<String>) = some.all { word -> all.any { same(it, word) } }

    /** [UNSAID] is settled by how many the answer counted; [EITHER] is not ours to say, so the number is not used. */
    private enum class Weighed { EACH, ALL, UNSAID, EITHER }
    private class Weight(val grams: Double, val of: Weighed, val run: Run, /** "A katori is 200 ml": what else is named beside it. */ val beside: Set<String> = emptySet(), val sure: Boolean = true) {
        fun read(of: Weighed, sure: Boolean = true) = Weight(grams, of, run, beside, sure)
    }
    private class Kind(val text: String, val words: List<String>, val firm: Boolean = false) {
        constructor(run: Run, firm: Boolean = false) : this(run.text, run.words, firm || run.words.any { it in flour })
    }
    private class Token(val text: String, val from: Int, val to: Int, val clause: Int, val number: Double? = text.toDoubleOrNull() ?: spokenNumbers[text.lowercase()]) {
        val word = foodWords(text).firstOrNull().orEmpty()
    }
    /** Words that stand together and name something: "jowar atta wali roti". */
    private class Run(val first: Int, val last: Int, val clause: Int, all: List<String>, val text: String, /** The word that says it was not this, if there is one. */ val by: String?) {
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

        fun kind(guess: MealGuess): Kind? {
            val name = named(guess.name).ifEmpty { return null }
            val runs = notes.flatMap { it.runs }.filterNot { it.no }
            // "The paneer is tofu", whatever the photo looked like. An answer that already says tofu is left as it is.
            notes.flatMap { it.equal }.find { (what, _) -> about(what, name) }?.let { (what, kind) ->
                return if (has(name, kind.words)) null else if (has(kind.words, what.words)) Kind(kind, alone(kind.words.joinToString(" "))) else Kind("${what.text} (${kind.text})", kind.words + what.words, alone(kind.words.joinToString(" ")))
            }
            // They named exactly this one as well, so what else they said is about another.
            runs.find { !it.pointing && has(name, it.words) && has(it.words, name) }?.let { return Kind(it) }
            notes.flatMap { it.instead }.find { (no, kind) -> about(no, name) || about(kind, name) || no.words.isNotEmpty() && same(no.words.last(), name.first()) }
                ?.let { (_, kind) -> return if (has(name, kind.words)) null else Kind(kind, firm = true) }
            if (runs.any { !it.pointing && has(name, it.words) }) return null
            return kinds(guess, runs).distinctBy { it.words.toSet() }.singleOrNull()?.let { Kind(it) }
        }

        /** "1 jowar roti and 2 wheat rotis": an answer of just "Roti" could be either. */
        fun several(guess: MealGuess): Boolean {
            val name = named(guess.name).ifEmpty { return false }
            val runs = notes.flatMap { it.runs }.filterNot { it.no }
            return runs.none { !it.pointing && has(name, it.words) } && kinds(guess, runs).distinctBy { it.words.toSet() }.size > 1
        }

        private fun kinds(guess: MealGuess, runs: List<Run>): List<Run> {
            val name = named(guess.name)
            val said = named(guess.said)
            return runs.filter { said.isNotEmpty() && has(it.words, said) }.ifEmpty { runs.filter { !it.pointing && about(it, name) && !together(it, name) } }
        }

        /** "Idli sambar chutney" is three foods without a comma, not a kind of any of them. */
        private fun together(run: Run, name: List<String>): Boolean {
            val others = run.words.filterNot { word -> name.any { same(it, word) } }
            fun foods(words: List<String>): Boolean = words.isEmpty() || (1..minOf(2, words.size)).any { size -> words.take(size).let { it.singleOrNull() in sides || alone(it.joinToString(" ")) } && foods(words.drop(size)) }
            // "Low fat paneer" and "almond milk coffee" say how it was made; so does "aloo paratha", if there is one.
            val made = others.any { it in telling } || others.all { it in topping } || run.words.last().let { it == "milk" && others.all { word -> word in plantMilk } || others.last() == "milk" && it in milky }
            return others.isNotEmpty() && !made && foods(others) && !(run.words.last() in filled && dish(run.words))
        }

        fun weight(guess: MealGuess, kind: List<String>): Weight? {
            val name = named(guess.name)
            fun close(run: Run) = run.words.count { word -> (name + kind).any { same(it, word) } } * 3 - run.words.size
            val mine = notes.flatMap { it.weights }.filter { about(it.run, name) || kind.isNotEmpty() && about(it.run, kind) }
            val best = mine.maxOfOrNull { close(it.run) } ?: return null
            val said = mine.filter { close(it.run) == best }
            if (said.map { it.grams to it.of }.distinct().size > 1) return said[0].read(Weighed.EITHER)
            // "100 g paneer" is what went into a paneer butter masala, or all of it.
            val whole = foodWords(guess.name).filterNot { it in cooked || it in telling || it in noise || it in everyday }
            val written = foodWords(said[0].run.text)
            if (said[0].run.words.all { it in ingredient } && whole.any { it !in written && it !in ingredient }) return said[0].read(Weighed.EITHER)
            return said[0].settled(guess).likely(guess, exact = has(written, whole))
        }

        /** "My rotis are 20 g" does not say each or all. Whichever comes near what the answer saw is meant. */
        private fun Weight.settled(guess: MealGuess): Weight {
            if (of != Weighed.UNSAID) return this
            if (guess.unit == "g" || guess.unit == "ml" || guess.amount == 1.0) return read(Weighed.ALL)
            if (guess.unit in beside) return read(Weighed.EACH)
            if (guess.amount < 1 || guess.unit != "piece" && guess.unit != "slice") return read(Weighed.ALL)
            val each = abs(ln(grams * guess.amount / guess.grams))
            val all = abs(ln(grams / guess.grams))
            return read(if (each < all) Weighed.EACH else Weighed.ALL, sure = minOf(each, all) < .3)
        }

        /**
         * A weight far from what the answer saw may be of the pot, the packet, the dry grain or the ghee. It is looked
         * at, and only used when it names this very food or one piece of it.
         */
        private fun Weight.likely(guess: MealGuess, exact: Boolean): Weight {
            if (of == Weighed.EITHER) return this
            val counted = guess.unit != "g" && guess.unit != "ml"
            val apart = abs(ln(grams * (if (of == Weighed.EACH && counted) guess.amount else 1.0) / guess.grams))
            return when {
                apart < ln(1.9) -> this
                (exact || of == Weighed.EACH) && apart < ln(3.2) -> read(of, sure = false)
                else -> read(Weighed.EITHER)
            }
        }

        /** "Dal, no ghee": left out of the dal, not of everything. */
        fun without(guess: MealGuess): Set<String> = notes.flatMap { note ->
            val name = named(guess.name)
            note.runs.filterIndexed { at, run -> run.no && run.by !in contrasting && (note.runs.getOrNull(at - 1)?.let { about(it, name) } == true || note.runs.getOrNull(at + 1)?.let { it.clause == run.clause && about(it, name) } == true) }
        }.flatMap { it.words }.filterNot { word -> named(guess.name).any { same(it, word) } }.toSet()
    }

    /** The same food, a kind of it, or it is a kind of that. "Butter naan" is not about "paneer butter masala". */
    private fun about(run: Run, name: List<String>) = run.words.isNotEmpty() && name.isNotEmpty() && (has(name, run.words) || has(run.words, name) || same(head(run.words), head(name)) && (run.words.last() !in manner || name.last() !in manner) || run.words.last() == "white" && has(name, run.words.dropLast(1)))
    /** "Dal tadka" and "moong dal" are both dal. */
    private fun head(words: List<String>) = words.lastOrNull { it !in manner } ?: words.last()
    private fun named(text: String) = foodWords(text).filterNot { it in linking || it in everyday || it in noise || it in soft || it in quiet || it.toDoubleOrNull() != null }

    private inner class Note(written: String) {
        /** Any script's digits, and "1,200" without its comma. */
        private val text = written.map { if (it.isDigit()) it.digitToInt().digitToChar() else it }.joinToString("").replace(thousands, "")
            .replace(fraction) { found -> found.groupValues[1].toDouble().div(found.groupValues[2].toDouble()).toString().take(5) }
            .replace(halfKilo, "0.5 kg").replace(sugarFree, "no sugar").replace(vulgar) { found -> found.groupValues[1].ifEmpty { "0" } + when (found.groupValues[2]) { "½" -> ".5"; "¼" -> ".25"; else -> ".75" } }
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
                if (word in breaks) clause++ else if (piece.value[0].isLetterOrDigit()) token(piece.value, piece.range, clause)
            }
            readRuns(text)
            readKinds()
            readWeights(text)
        }

        /** "One hundred fifty" and "do sau" are one number. */
        private fun token(word: String, at: IntRange, clause: Int) {
            val new = Token(word, at.first, at.last + 1, clause)
            val last = tokens.lastOrNull()?.takeIf { it.clause == clause && it.number != null && it.text[0].isLetter() && new.number != null && word[0].isLetter() }
            val sum = if (last == null) null else new.number!!.let { if (it == 100.0 && last.number!! < 20) last.number * it else if (last.number!! >= 100 && it < 100 || last.number >= 20 && it < 10) last.number + it else null }
            if (sum == null) tokens += new else tokens[tokens.lastIndex] = Token(last!!.text + " " + word, last.from, new.to, clause, sum)
        }

        private fun isFood(at: Int) = tokens[at].let { it.number == null && !gujaratiNo(at) && it.word.isNotEmpty() && it.word !in quiet && it.word !in linking && it.word !in negating && it.word !in negatingAfter && it.word !in units }

        private fun readRuns(text: String) {
            var no: String? = null
            var at = 0
            while (at < tokens.size) {
                val token = tokens[at]
                if (at > 0 && tokens[at - 1].clause != token.clause) no = null
                if (!isFood(at)) {
                    if (token.word in negating && !gujaratiNo(at) && tokens.getOrNull(if (tokens.getOrNull(at + 1)?.word == "t") at + 2 else at + 1)?.word !in hedges) no = token.word
                    // "Normal roti nahi" and "gehu ki nahi": said after it.
                    if (token.word in negatingAfter) if (runs.lastOrNull()?.let { run -> run.clause == token.clause && (run.last + 1 until at).all { tokens[it].word in linking } } == true) runs.removeAt(runs.lastIndex).let { runs += Run(it.first, it.last, it.clause, it.all(), it.text, token.word) } else no = token.word
                    at++
                    continue
                }
                var last = at
                var next = at + 1
                while (next < tokens.size && tokens[next].clause == token.clause && (isFood(next) || tokens[next].word in linking || gujaratiNo(next))) { if (isFood(next)) last = next; next++ }
                val all = (at..last).map { tokens[it].word }.let { all -> if (all.any { it in boiledLater }) all - "raw" else all }.let { all -> if ("oil" in all && all.any { it in telling || it == "less" }) all.filterNot { it == "oil" || it in telling } else all }.filterNot { it == "no" || it == "na" }
                // "Not spicy dal" and "no extra ghee" are still dal and ghee.
                if (all.any { it in noise } && all.none { it in everyday }) no = null
                val run = Run(at, last, token.clause, all, text.substring(tokens[at].from, tokens[last].to), no)
                // Only a size or a taste names nothing.
                val left = no in leftOut && last > at && token.word in ingredient && tokens[at + 1].word !in linking
                // "No sugar chai" is chai.
                if (left) { runs += Run(at, at, token.clause, listOf(token.word), token.text, no); no = null; at++; continue }
                if (run.words.isNotEmpty()) apart(at, last).let { parts -> runs += if (parts.size == 1) listOf(run) else parts.map { part ->
                    Run(part.first, part.last, token.clause, part.map { tokens[it].word }, text.substring(tokens[part.first].from, tokens[part.last].to), no) }.filter { it.words.isNotEmpty() } }
                no = null
                at = last + 1
            }
        }

        /** "Jowar roti dal" is two foods without a comma. "Dal paratha" and "dal tadka" are one. */
        private fun apart(first: Int, last: Int): List<IntRange> {
            var from = first
            val parts = ArrayList<IntRange>()
            for (at in first until last) {
                val word = tokens[at].word
                val next = tokens[at + 1].word
                val said = next in telling || tokens.getOrNull(last + 1)?.word in linking
                val one = next in linking || next in manner && next !in sides || word == "milk" && next in milky || said && (at + 1..last).none { tokens[it].word.let { word -> word in sides || word in filled } } || next in soft || next in topping || next in filled && word !in plated && dish((from..at + 1).map { tokens[it].word })
                if ((word in sides && !(word == "chana" && next == "dal") || word in filled) && !one) { parts += from..at; from = at + 1 }
            }
            return parts + listOf(from..last)
        }

        private fun Run.all() = (first..last).map { tokens[it].word }
        /** "Bajra no rotlo" is a rotlo of bajra; "roti no ghee" is one without. */
        private fun gujaratiNo(at: Int) = (tokens[at].word == "no" || tokens[at].word == "na") && tokens.getOrNull(at + 1)?.word?.let { it.startsWith("rotl") || it.startsWith("bhakh") } == true
        private fun between(a: Run, b: Run) = (a.last + 1 until b.first).map { tokens[it].word }

        private fun readKinds() {
            var before: Run? = null
            runs.zipWithNext { a, b ->
                val words = between(a, b)
                val linked = (a.last + 1 until b.first).none { tokens[it].number != null } && words.any { it in being } && words.none { it in placing } && (a.clause == b.clause || b.clause - a.clause == 1 && words.any { it in standing } && "with" !in words)
                when {
                    a.no && !b.no && b.clause - a.clause <= 1 && (linked || shares(a, b) || a.by in contrasting && words.none { it in eating } && (a.clause != b.clause || a.by in negatingAfter)) -> {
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

        private fun readWeights(text: String) {
            val at = tokens.indices.filter { tokens[it].number != null && follows(it)?.word in weighing }
            // "Roti 20 g dal 100 g": the food comes first, all the way through.
            val clauses = at.groupBy { tokens[it].clause }
            val foodFirst = clauses.filterValues { all -> before(all.first()) != null && after(all.last()) == null }.keys
            val weightFirst = clauses.filterValues { all -> before(all.first()) == null && all.all { after(it) != null } }.keys
            at.forEach { readWeight(it, clauses.getValue(tokens[it].clause), tokens[it].clause in foodFirst, tokens[it].clause in weightFirst, text) }
        }
        private fun follows(at: Int) = tokens.getOrNull(at + 1)?.takeIf { it.clause == tokens[at].clause }
        private fun before(at: Int) = runs.find { !it.no && it.last == at - 1 && it.clause == tokens[at].clause }
        /** What the weight stands right before: "5 g ghee", "20 g of dal", "20 g ki roti". */
        private fun after(at: Int) = runs.find { it.clause == tokens[at].clause && (it.first == at + 2 || it.first == at + 3 && tokens[at + 2].word.let { word -> word == "of" || word in linking || word in apiece }) }

        private fun readWeight(at: Int, others: List<Int>, foodFirst: Boolean, weightFirst: Boolean, text: String) {
            val token = tokens[at]
            val unit = tokens[at + 1].word
            val back = tokens.getOrNull(at - 1)
            // "100 g, no, 150 g" takes the first one back.
            if (back?.word in negating) { if (back?.word == "no" && weights.isNotEmpty()) weights += weights.removeAt(weights.lastIndex).read(Weighed.EITHER); return }
            // "130 calories per 100 g" is print on a label.
            if (back?.word == "per" || token.number == 100.0 && back?.number != null && text.substring(back.to, token.from).trim() == "/") return
            // "20-25 g" and "20 to 25 g" are taken in the middle.
            val low = tokens.getOrNull(at - 1)?.takeIf { it.number != null && dash.matches(text.substring(it.to, token.from)) } ?: tokens.getOrNull(at - 2)?.takeIf { it.number != null && tokens[at - 1].word == "to" }
            val grams = ((low?.number?.let { (it + token.number!!) / 2 } ?: token.number!!) * if (unit == "kg" || unit == "kgs" || unit == "kilo") 1000 else 1).takeIf { it in 1.0..3_000.0 } ?: return
            val clause = tokens.indices.filter { tokens[it].clause == token.clause }
            val next = after(at).takeIf { !foodFirst }
            // "30 g protein" is what is in it, not what it weighs.
            fun nutrient(there: Int) = tokens.getOrNull(there)?.takeIf { it.clause == token.clause }?.word in nutrients
            if (next == null && (nutrient(at + 2) || nutrient(at + 3) && tokens[at + 2].word == "of")) return
            // "Paneer 100 g, protein 18 g". But whey protein is a food.
            if (nutrient(at - 1) && isLabel(at - 1)) return
            val here = runs.filter { !it.no && it.clause == token.clause }
            if (next?.words?.all { it in flour } == true) return
            val run = next ?: (if (foodFirst) here.lastOrNull { it.last < at } else null) ?: here.minByOrNull { if (it.last < at) at - it.last else it.first - at } ?: runs.lastOrNull { !it.no && it.last < at } ?: return
            if (next != null) {
                val earlier = here.filter { it.last < at }
                // "Chicken curry with 100 g chicken" and "5 g sugar wali chai" weigh what went in.
                if (earlier.any { shares(it, next) } && (0 until at).any { tokens[it].clause == token.clause && tokens[it].word in having }) return
                if (next.words.size > 1 && next.words.first() in ingredient && tokens.getOrNull(next.first + 1)?.word in linking) return
                // "Rice 150 g dal" could be the weight of either.
                before(at)?.takeIf { !weightFirst && !next.words.all { word -> word in ingredient } }?.let { weights += Weight(grams, Weighed.EITHER, it); weights += Weight(grams, Weighed.EITHER, next); return }
            }
            /** Said of this weight, not of another one beside it. */
            fun here(words: Set<String>) = clause.any { word -> tokens[word].word in words && others.minByOrNull { abs(it - word) } == at }
            val count = tokens.take(run.first).takeLastWhile { it.clause == run.clause }.lastOrNull { it.word !in counting }?.number
            val times = low == null && tokens.getOrNull(at - 1)?.let { it.number != null && it.clause == token.clause || it.word == "x" } == true
            val of = when {
                // Cooked but not all eaten, or weighed before it was cooked: the number stands for something else.
                clause.any { tokens[it].word in uncooked || tokens[it].word == "before" && tokens.getOrNull(it + 1)?.word?.startsWith("cook") == true } || clause.any { tokens[it].word == "dry" } && run.words.any { it in boiledLater } -> Weighed.EITHER
                here(altogether) -> if (partly) Weighed.EITHER else Weighed.ALL
                times || here(apiece) || count == 1.0 -> Weighed.EACH
                (count ?: 1.0) > 1 || partly -> Weighed.EITHER
                else -> Weighed.UNSAID
            }
            if (of == Weighed.EACH && run.words.size == 1) run.pointing = true
            weights += Weight(grams, of, run, clause.filter { tokens[it].word in units && (tokens.getOrNull(it - 1)?.number ?: 1.0) == 1.0 }.map { tokens[it].word }.toSet())
        }
        private fun isLabel(at: Int) = tokens[at].word !in ingredient && runs.none { it.last == at - 1 && it.clause == tokens[at].clause }
        private val partly get() = tokens.any { it.word in leaving }
    }

    private companion object {
        fun words(list: String) = list.split(' ').toHashSet()
        val pieces = Regex("\\d+(?:\\.\\d+)?|[\\p{L}\\p{M}]+|[^\\s\\p{L}\\p{M}\\d]|\\n")
        val breaks = words(". , ; : ! ? ( ) & + — and aur plus but or lekin par magar ane और लेकिन અને પણ") + "\n"
        val thousands = Regex("(?<=\\d),(?=\\d{3}(?!\\d))")
        val fraction = Regex("(?<![\\d/.])([1-3])/([2348])(?![\\d/])")
        val halfKilo = Regex("(?i)\\b(half|aadha|adha)( a)? (kg|kilo)\\b")
        val sugarFree = Regex("(?i)\\bsugar[ -]?free\\b")
        val vulgar = Regex("(\\d*)\\s?([½¼¾])")
        val dash = Regex("\\s*[-–—/]\\s*")
        val spokenNumbers = mapOf("one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "ten" to 10.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "fifty" to 50.0,
            "sixty" to 60.0, "hundred" to 100.0, "ek" to 1.0, "do" to 2.0, "teen" to 3.0, "char" to 4.0, "bees" to 20.0, "tees" to 30.0, "pachas" to 50.0, "sau" to 100.0, "एक" to 1.0, "दो" to 2.0, "तीन" to 3.0, "चार" to 4.0, "એક" to 1.0, "બે" to 2.0, "ત્રણ" to 3.0, "ચાર" to 4.0)
        val negating = words("not no without isn aren wasn weren don didn doesn never bina instead बिना")
        val negatingAfter = words("nahi nahin nhi nathi नहीं નથી")
        val contrasting: Set<String?> = words("not isn aren wasn weren nahi nahin nhi नहीं નથી")
        val leftOut: Set<String?> = words("no without bina बिना")
        /** "Not sure" and "not much" do not say what it is not. */
        val hedges = words("sure much many too very all enough only just certain idea lot finish finished complete completed like love enjoy know think remember measure weigh count that so usually normally alway often")
        val linking = words("wali wala wale vali vala vale ki ka ke di da de ni nu की का के वाली वाला વાળી ની નો ના નું")
        val everyday = words("normal plain regular ordinary usual simple standard basic typical common sada saada")
        val noise = words("small big large medium tiny thin thick huge little homemade home fresh hot cold warm leftover tasty delicious good nice same extra more less some other whole half full quarter soft crispy spicy salty light heavy healthy choti chhoti badi bada uncooked kacha kachcha kaccha kacche kachche garam thanda thandi taza taaza yummy delish amazing awesome great best perfect okay ok bad burnt burned overcooked undercooked dry oily greasy bland salted juicy crunchy hard last first second party birthday round very too bit quite really super fluffy favourite favorite loved filling heavenly " +
            "breakfast lunch dinner snack morning evening afternoon night nashta subah shaam sham dopahar raat kal swiggy zomato ordered delivery outside bahar restaurant hotel dhaba canteen office mess tiffin ghar ghari haath hath mummy maa mom mum mother dadi nani wife bai गरम ठंडा घर")
        val soft = words("dish curry sabzi sabji gravy item food meal")
        val being = words("is are was were made using hai hain he che equal मतलब है હતી છે")
        /** Where or for whom, not what. */
        val placing = words("for on in at to by from")
        val apiece = words("each every per apiece average averaged averaging avg har one ek har हर દરેક")
        val altogether = words("total altogether together overall kul")
        val nutrients = words("protein carb carbohydrate fat fibre fiber sodium sugar kcal calorie cal")
        val leaving = words("half aadha adha aadhi adhi quarter left remaining wasted bacha bachi share shared split people person family")
        val uncooked = words("raw uncooked kacha kachcha kaccha kacche kachche")
        val boiledLater = words("rice chawal dal rajma chana chole oat pasta quinoa dalia chicken soya")
        val having = words("with contain containing added add put in had has using")
        val eating = words("khaya khayi khaye kha li liya liye piya pi")
        val flour = words("atta aata flour आटा")
        /** What a dish is made with, or has put on it. */
        val ingredient = words("sugar ghee butter oil tel makhan makkhan cheeni chini shakkar gur jaggery salt namak milk doodh cream malai honey paneer tofu chicken mutton fish prawn egg soya cheese")
        val cooked = words("boiled steamed grilled roasted fried cooked baked raw breast white")
        /** The same way of cooking does not make two foods the same. */
        val manner = words("fry fried masala tadka bhurji tikka korma roast kebab chutney handi do pyaza makhani")
        /** Words that only ever say which kind. */
        val telling = words("low high fat free toned skim skimmed zero sugarfree brown multigrain wheat gehu jowar bajra ragi nachni makai maize maida besan jau oat missi jeera lemon tamarind moong mung toor tur arhar masoor masur urad")
        /** Named after what is in them. */
        val filled = words("paratha parantha naan kulcha biryani pulao sandwich toast roll wrap omelette dosa uttapam pakora samosa cutlet pizza burger pasta soup shake smoothie juice halwa kheer bhakri")
        val topping = words("ghee butter makhan makkhan cheese malai cream")
        val plantMilk = words("soya soy almond oat coconut badam")
        val milky = words("coffee tea chai shake")
        /** Eaten with a bread, not baked into one. */
        val plated = words("idli chole rajma sambar kadhi chai tea coffee milk curd dahi")
        /** Often written one after the other. */
        val sides = words("chutney sambar raita salad achar pickle papad curd dahi dal rajma chole chana kadhi rice chawal roti rotli idli vada poha upma chai tea coffee milk khichdi")
        val counting = words("piece pc pcs slice of")
        val standing = words("it its they thi these that those")
        val weighing = words("g gm gms gram grm kg kgs kilo ml ग्राम ગ્રામ")
        val units = weighing + words("piece pc pcs slice katori bowl plate glass cup mug tbsp tsp spoon teaspoon tablespoon scoop packet pack packed sachet handful fistful serving portion helping litre liter ladle dozen mg kcal calorie cal protein carb carbohydrate fibre fiber x")
        /** Small words around a food that are never part of its name. */
        val quiet = being + placing + words("out i m am im ive ve my me we our you your the a an this that these those it its they them there here s t re be been so just actually please only each every per apiece about around approx approximately roughly average averaged averaging " +
            "avg weigh weighing weighed weight total altogether together overall today tonight yesterday always usually alway every everyday instead than rather then also with of as eat eating ate eaten had have having has took taking take drank drink drinking used use cook cooked " +
            "make making added add put contain contains containing instead mean means know think picture photo image which who what where when while because after before if like want wife husband son daughter mother friend finished finish left did do does doe can could will would should " +
            "mera meri mere main maine mai mein kha khaya khayi khaye khate khati khana raha rahi rahe hu hoon hun ho tha thi the se bana bani bane banaya banayi hua hui aaj ye yeh woh wo hamesha har हर દરેક both total sirf bas ek kul me maru mari મેં મારી मैं मेरी")
    }
}
