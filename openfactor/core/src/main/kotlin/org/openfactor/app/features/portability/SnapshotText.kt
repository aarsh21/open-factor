package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * The text of a [DataCodec.document], written again and again as someone logs. Each part keeps its text until its value
 * is replaced, so ticking a set writes the workout and not two thousand weigh-ins and every food someone made.
 */
class SnapshotText {
    private class Written(val source: Any?, val text: String?)
    private val written = HashMap<String, Written>()

    /** [added] are further entries, for whoever keeps some of the records elsewhere. The same as `document(data)` with those, as text. */
    fun of(data: AppData, added: Map<String, Any> = emptyMap()): String = buildString {
        append('{')
        for (part in DataCodec.parts) {
            val source = part.source(data)
            val kept = written[part.key]?.takeIf { it.source === source }
                ?: Written(source, part.json(data)?.let(::text)).also { written[part.key] = it }
            kept.text?.let { entry(part.key, it) }
        }
        added.forEach { (key, value) -> entry(key, text(value)) }
        append('}')
    }

    private fun StringBuilder.entry(key: String, value: String) {
        if (length > 1) append(',')
        append('"').append(key).append("\":").append(value)
    }

    private fun text(value: Any): String = when (value) {
        is JSONObject, is JSONArray -> value.toString()
        is String -> JSONObject.quote(value)
        is Number -> JSONObject.numberToString(value)
        else -> value.toString()
    }
}
