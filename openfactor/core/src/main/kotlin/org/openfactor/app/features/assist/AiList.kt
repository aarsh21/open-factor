package org.openfactor.app

import org.json.JSONObject

/**
 * One list inside an answer that is still arriving, handed over item by item. The text is data from outside: the list
 * called [name] is looked for, and everything else is dropped.
 */
internal class AiList(name: String, private val readHeader: Boolean = false) {
    private val text = StringBuilder()
    private val opening = Regex("\"$name\"\\s*:\\s*\\[")
    private var at = 0
    /** Where the answer itself starts, past any thinking out loud. */
    private var from = 0
    private enum class Phase { SEARCHING, ITEMS, CLOSED }
    private var phase = Phase.SEARCHING
    val complete get() = phase == Phase.CLOSED

    /** Fields before the list while streaming, then all fields once the enclosing object closes. */
    var header: JSONObject? = null
        private set

    /** The items completed by these words. */
    fun add(words: String): List<JSONObject> {
        if (words.isEmpty() || complete && !readHeader) return emptyList()
        if (text.length + words.length > MAX_LENGTH) throw AiException(AiProblem.UNREADABLE)
        text.append(words)
        if (phase == Phase.SEARCHING) {
            at = start() ?: return emptyList()
            phase = Phase.ITEMS
            val open = text.indexOf("{", from)
            header = if (readHeader && open in 0 until at) runCatching { JSONObject(text.substring(open, at) + "]}") }.getOrNull() else null
        }
        val found = ArrayList<JSONObject>()
        while (phase == Phase.ITEMS) {
            while (at < text.length && (text[at].isWhitespace() || text[at] == ',')) at++
            if (at >= text.length) break
            if (text[at] == ']') { phase = Phase.CLOSED; break }
            if (text[at] != '{') throw AiException(AiProblem.UNREADABLE)
            val end = objectEnd(at) ?: break
            found += runCatching { JSONObject(text.substring(at, end)) }.getOrNull() ?: throw AiException(AiProblem.UNREADABLE)
            at = end
        }
        if (readHeader && complete && '}' in words) {
            val open = text.indexOf("{", from)
            if (open >= 0) objectEnd(open)?.let { end ->
                header = runCatching { JSONObject(text.substring(open, end)) }.getOrNull()
            }
        }
        return found
    }

    private fun start(): Int? {
        from = if (text.trimStart().startsWith("<think>")) text.indexOf("</think>").also { if (it < 0) return null } else 0
        return opening.find(text, from)?.let { it.range.last + 1 }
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

    private companion object { const val MAX_LENGTH = 60_000 }
}
