package org.openfactor.app

/**
 * Reads JSON straight from its bytes, one value after another, without first building an object for all of it.
 * Years of training are tens of megabytes of objects that way, and they are read on every start.
 *
 * It accepts only plain, well-formed JSON of the expected types and throws [Unexpected] at anything else, so whoever
 * uses it can hand the same bytes to the ordinary decoder, which knows about older files and explains what is wrong.
 */
internal class JsonBytes(private val bytes: ByteArray, from: Int = 0, private val until: Int = bytes.size) {
    /** Not an error to report: the ordinary decoder has the last word. */
    object Unexpected : RuntimeException("Not plain JSON of the expected shape", null, false, false) {
        private fun readResolve(): Any = Unexpected
    }

    private var at = from
    /** Ids, names and keys repeat thousands of times. Each is kept once. */
    private val seen = arrayOfNulls<String>(SEEN)

    private fun unexpected(): Nothing = throw Unexpected

    private fun peek(): Int {
        while (at < until) {
            val c = bytes[at].toInt()
            if (c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code) return c
            at++
        }
        unexpected()
    }

    private fun take(c: Char) { if (peek() != c.code) unexpected(); at++ }

    private fun word(text: String): Boolean {
        if (at + text.length > until) return false
        for (i in text.indices) if (bytes[at + i].toInt() != text[i].code) return false
        at += text.length
        return true
    }

    fun nothing(): Boolean = peek() == 'n'.code && (word("null") || unexpected())

    fun boolean(): Boolean = when (peek()) {
        't'.code -> if (word("true")) true else unexpected()
        'f'.code -> if (word("false")) false else unexpected()
        else -> unexpected()
    }

    /** Calls [field] with each key; it must read or [skip] the value. */
    inline fun fields(field: (String) -> Unit) {
        open('{')
        if (closes('}')) return
        do {
            val key = string()
            colon()
            field(key)
        } while (more('}'))
    }

    inline fun <T> list(item: () -> T): List<T> {
        open('[')
        if (closes(']')) return emptyList()
        val items = ArrayList<T>()
        do items.add(item()) while (more(']'))
        return items
    }

    /** The records of a slice made by [slices]: a list without its brackets. */
    inline fun <T> rest(item: () -> T): List<T> {
        val items = ArrayList<T>()
        do items.add(item()) while (moreOrEnd())
        return items
    }

    @PublishedApi internal fun moreOrEnd(): Boolean {
        while (at < until) {
            val c = bytes[at++].toInt()
            if (c == ','.code) return true
            if (c !in SPACES) unexpected()
        }
        return false
    }

    @PublishedApi internal fun open(c: Char) = take(c)
    @PublishedApi internal fun colon() = take(':')
    @PublishedApi internal fun closes(c: Char): Boolean = (peek() == c.code).also { if (it) at++ }
    @PublishedApi internal fun more(c: Char): Boolean = when (peek()) {
        ','.code -> { at++; true }
        c.code -> { at++; false }
        else -> unexpected()
    }

    /** Nothing but space may follow the one value a file holds. */
    fun end() {
        while (at < until) if (bytes[at++].toInt() !in SPACES) unexpected()
    }

    fun strings(): List<String> = list { string() }

    fun string(): String {
        take('"')
        val start = at
        var hash = 0
        var plain = true
        while (true) {
            if (at >= until) unexpected()
            val c = bytes[at].toInt()
            if (c == '"'.code) break
            if (c == '\\'.code) return escaped(start)
            if (c in 0..31) unexpected()
            if (c < 0) plain = false
            hash = hash * 31 + c
            at++
        }
        val length = at++ - start
        if (length == 0) return ""
        if (!plain) return String(bytes, start, length, Charsets.UTF_8)
        if (length > LONGEST_KEPT) return String(bytes, start, length, Charsets.ISO_8859_1)
        val slot = (hash xor (hash ushr 15)) and (SEEN - 1)
        seen[slot]?.let { if (it.isAt(start, length)) return it }
        return String(bytes, start, length, Charsets.ISO_8859_1).also { seen[slot] = it }
    }

    private fun String.isAt(start: Int, size: Int): Boolean {
        if (length != size) return false
        for (i in 0 until size) if (this[i].code != bytes[start + i].toInt()) return false
        return true
    }

    private fun escaped(start: Int): String {
        val out = java.io.ByteArrayOutputStream(at - start + 32)
        out.write(bytes, start, at - start)
        while (true) {
            if (at >= until) unexpected()
            val c = bytes[at++].toInt()
            if (c == '"'.code) return out.toString("UTF-8")
            if (c in 0..31) unexpected()
            if (c != '\\'.code) { out.write(c); continue }
            if (at >= until) unexpected()
            when (bytes[at++].toInt().toChar()) {
                '"' -> out.write('"'.code)
                '\\' -> out.write('\\'.code)
                '/' -> out.write('/'.code)
                'b' -> out.write('\b'.code)
                'f' -> out.write(12)
                'n' -> out.write('\n'.code)
                'r' -> out.write('\r'.code)
                't' -> out.write('\t'.code)
                'u' -> {
                    val first = unit()
                    // Half a pair on its own cannot be kept in UTF-8; the ordinary decoder keeps it.
                    if (first.isLowSurrogate()) unexpected()
                    val text = if (!first.isHighSurrogate()) first.toString() else {
                        if (!word("\\u")) unexpected()
                        val second = unit()
                        if (!second.isLowSurrogate()) unexpected()
                        String(charArrayOf(first, second))
                    }
                    out.write(text.toByteArray(Charsets.UTF_8))
                }
                else -> unexpected()
            }
        }
    }

    private fun unit(): Char {
        if (at + 4 > until) unexpected()
        var value = 0
        repeat(4) {
            val digit = Character.digit(bytes[at++].toInt().toChar(), 16)
            if (digit < 0) unexpected()
            value = value * 16 + digit
        }
        return value.toChar()
    }

    fun long(): Long {
        val start = startNumber()
        val negative = bytes[start].toInt() == '-'.code
        var i = if (negative) start + 1 else start
        // Anything that does not surely fit, or has a fraction, is for the ordinary decoder.
        if (at - i !in 1..18 || at - i > 1 && bytes[i].toInt() == '0'.code) unexpected()
        var value = 0L
        while (i < at) {
            val digit = bytes[i++] - '0'.code
            if (digit !in 0..9) unexpected()
            value = value * 10 + digit
        }
        if (negative && value == 0L) unexpected()
        return if (negative) -value else value
    }

    fun int(): Int = long().let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else unexpected() }

    /** Exact: up to fifteen digits and a small power of ten both fit a double, so one division rounds once. */
    fun double(): Double {
        val start = startNumber()
        val negative = bytes[start].toInt() == '-'.code
        val first = if (negative) start + 1 else start
        var value = 0L
        var digits = 0
        var fraction = -1
        for (i in first until at) {
            val c = bytes[i].toInt()
            if (c == '.'.code && fraction < 0 && digits > 0) { fraction = 0; continue }
            if (c !in '0'.code..'9'.code || digits == 15) return slowDouble(start)
            value = value * 10 + (c - '0'.code)
            digits++
            if (fraction >= 0) fraction++
        }
        if (digits == 0 || fraction == 0 || digits - maxOf(fraction, 0) > 1 && bytes[first].toInt() == '0'.code) unexpected()
        if (negative && value == 0L) unexpected()
        val size = if (fraction > 0) value / TENS[fraction] else value.toDouble()
        return if (negative) -size else size
    }

    private fun slowDouble(start: Int): Double {
        var i = if (bytes[start].toInt() == '-'.code) start + 1 else start
        fun digits(): Int { val from = i; while (i < at && bytes[i].toInt() in '0'.code..'9'.code) i++; return i - from }
        val whole = i
        val size = digits()
        if (size == 0 || size > 1 && bytes[whole].toInt() == '0'.code) unexpected()
        if (i < at && bytes[i].toInt() == '.'.code) { i++; if (digits() == 0) unexpected() }
        if (i < at && (bytes[i].toInt() or 32) == 'e'.code) {
            i++
            if (i < at && (bytes[i].toInt() == '-'.code || bytes[i].toInt() == '+'.code)) i++
            if (digits() == 0) unexpected()
        }
        if (i != at) unexpected()
        return String(bytes, start, at - start, Charsets.ISO_8859_1).toDouble().also { if (!it.isFinite()) unexpected() }
    }

    private fun startNumber(): Int {
        peek()
        val start = at
        while (at < until) {
            val c = bytes[at].toInt()
            if (c !in '0'.code..'9'.code && c != '-'.code && c != '+'.code && c != '.'.code && c != 'e'.code && c != 'E'.code) break
            at++
        }
        if (start == at) unexpected()
        return start
    }

    fun skip() {
        when (peek()) {
            '{'.code -> fields { skip() }
            '['.code -> list { skip() }
            '"'.code -> string()
            't'.code, 'f'.code -> boolean()
            'n'.code -> nothing()
            else -> double()
        }
    }

    companion object {
        /**
         * Divides the list that is all of [bytes] into about [count] runs of whole records, so that several threads can
         * read a long one. Null when it is not such a list. Only commas between the records count, never one inside.
         */
        fun slices(bytes: ByteArray, count: Int): List<IntRange>? {
            var first = 0
            while (first < bytes.size && bytes[first].toInt() in SPACES) first++
            var last = bytes.size - 1
            while (last > first && bytes[last].toInt() in SPACES) last--
            if (first >= last || bytes[first].toInt() != '['.code || bytes[last].toInt() != ']'.code) return null
            val slices = ArrayList<IntRange>(count)
            val size = (last - first) / count + 1
            var start = first + 1
            var at = start
            var depth = 0
            while (at < last) {
                val c = bytes[at++].toInt()
                if (c == '"'.code) {
                    while (at < last && bytes[at].toInt() != '"'.code) at += if (bytes[at].toInt() == '\\'.code) 2 else 1
                    at++
                } else if (c == '{'.code || c == '['.code) depth++
                else if (c == '}'.code || c == ']'.code) { if (--depth < 0) return null }
                else if (c == ','.code && depth == 0 && at - start > size) { slices += start until at - 1; start = at }
            }
            if (depth != 0 || at != last) return null
            return slices.apply { add(start until last) }
        }

        private const val SEEN = 4096
        private const val LONGEST_KEPT = 96
        private val SPACES = setOf(' '.code, '\n'.code, '\r'.code, '\t'.code)
        private val TENS = DoubleArray(16).also { tens -> tens[0] = 1.0; for (i in 1 until tens.size) tens[i] = tens[i - 1] * 10 }
    }
}
