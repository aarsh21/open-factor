package org.openfactor.app

import org.json.JSONObject

/**
 * Puts a streamed answer back together, line by line, for any of the four formats. A server that ignores the wish to
 * stream and sends one plain object is read as well.
 */
class AiStream(private val format: AiFormat) {
    private val event = StringBuilder()
    private val plain = StringBuilder()
    private enum class Framing { BODY, EVENTS, CLOSED }
    private enum class Result { READING, COMPLETE, TRUNCATED, FAILED }
    private var framing = Framing.BODY
    private var result = Result.READING
    val finished get() = result == Result.COMPLETE || result == Result.TRUNCATED
    val cut get() = result == Result.TRUNCATED

    private inline fun decode(read: () -> String): String {
        if (framing == Framing.CLOSED) return ""
        return try { read() } catch (error: AiException) {
            framing = Framing.CLOSED
            result = Result.FAILED
            throw error
        }
    }

    /** The words this line adds to the answer. */
    fun line(line: String): String = decode {
        when {
            finished -> ""
            line.startsWith("data:") -> {
                framing = Framing.EVENTS
                if (event.isNotEmpty()) event.append('\n')
                event.append(line, 5, line.length)
                ""
            }
            line.isEmpty() -> flush()
            framing == Framing.EVENTS || line.startsWith("event:") || line.startsWith(":") ||
                line.startsWith("id:") || line.startsWith("retry:") -> ""
            else -> { plain.append(line).append('\n'); "" }
        }
    }

    /** The buffered tail is consumed exactly once, even if EOF is reported twice. */
    fun end(): String = decode {
        val tail = if (framing == Framing.EVENTS || plain.isBlank()) flush() else whole(json(plain.toString()))
        framing = Framing.CLOSED
        tail
    }

    private fun flush(): String {
        val data = event.toString().trim()
        event.setLength(0)
        if (data.isEmpty()) return ""
        if (data == "[DONE]") { result = Result.COMPLETE; return "" }
        return part(json(data))
    }

    private fun json(text: String) = runCatching { JSONObject(text) }.getOrNull() ?: throw AiException(AiProblem.UNREADABLE)

    private fun part(data: JSONObject): String {
        data.failure()
        return when (format) {
            AiFormat.CHAT -> {
                val choice = data.optJSONArray("choices")?.optJSONObject(0) ?: return ""
                choice.string("finish_reason")?.let(::stopped)
                choice.optJSONObject("delta")?.let { it.string("content") ?: if (it.string("refusal") != null) refused() else null }
                    ?: choice.optJSONObject("message")?.string("content").orEmpty()
            }
            AiFormat.RESPONSES -> when (data.string("type")) {
                "response.output_text.delta" -> data.string("delta").orEmpty()
                "response.completed" -> { result = Result.COMPLETE; "" }
                "response.incomplete" -> { stopped(data.optJSONObject("response")?.optJSONObject("incomplete_details")?.string("reason") ?: "length"); "" }
                "response.refusal.delta", "response.refusal.done" -> refused()
                else -> ""
            }
            AiFormat.MESSAGES -> when (data.string("type")) {
                "content_block_delta" -> data.optJSONObject("delta")?.string("text").orEmpty()
                "message_delta" -> { data.optJSONObject("delta")?.string("stop_reason")?.let(::stopped); "" }
                "message_stop" -> { result = Result.COMPLETE; "" }
                else -> ""
            }
            AiFormat.GEMINI -> {
                if (data.optJSONObject("promptFeedback")?.string("blockReason") != null) refused()
                val candidate = data.optJSONArray("candidates")?.optJSONObject(0) ?: return ""
                val words = candidate.geminiWords()
                candidate.string("finishReason")?.let(::stopped)
                words
            }
        }
    }

    private fun whole(data: JSONObject): String {
        data.failure()
        result = Result.COMPLETE
        return when (format) {
            AiFormat.CHAT -> data.optJSONArray("choices")?.optJSONObject(0)?.let { choice ->
                choice.string("finish_reason")?.let(::stopped)
                choice.optJSONObject("message")?.string("content")
            }
            AiFormat.RESPONSES -> data.optJSONArray("output")?.let { output ->
                (0 until output.length()).mapNotNull { output.optJSONObject(it)?.optJSONArray("content") }
                    .flatMap { content -> (0 until content.length()).mapNotNull { content.optJSONObject(it)?.string("text") } }.joinToString("")
            }
            AiFormat.MESSAGES -> data.optJSONArray("content")?.let { content -> (0 until content.length()).mapNotNull { content.optJSONObject(it)?.string("text") }.joinToString("") }
            AiFormat.GEMINI -> data.optJSONArray("candidates")?.optJSONObject(0)?.geminiWords()
        } ?: throw AiException(AiProblem.UNREADABLE)
    }

    /** What the model thought on the way is not its answer. */
    private fun JSONObject.geminiWords(): String = optJSONObject("content")?.optJSONArray("parts")?.let { parts ->
        (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }.filterNot { it.optBoolean("thought") }.mapNotNull { it.string("text") }.joinToString("")
    }.orEmpty()

    private fun stopped(reason: String) = when (reason.lowercase()) {
        "length", "max_tokens", "max_output_tokens", "model_length" -> { result = Result.TRUNCATED }
        "content_filter", "refusal", "safety", "prohibited_content", "blocklist", "recitation", "spii", "image_safety" -> refused()
        "error" -> throw AiException(AiProblem.BUSY)
        else -> result = Result.COMPLETE
    }

    private fun refused(): Nothing = throw AiException(AiProblem.REFUSED)

    /** A failure can arrive after the first words, with a status of 200. */
    private fun JSONObject.failure() {
        val failed = string("type").let { it == "error" || it == "response.failed" }
        val error = optJSONObject("error") ?: optJSONObject("response")?.optJSONObject("error") ?: if (failed) this else return
        val status = error.optInt("code", error.optInt("status_code", 0)).takeIf { it in 400..599 } ?: when (error.string("type") ?: error.string("code")) {
            "rate_limit_error", "rate_limit_exceeded" -> 429
            "authentication_error" -> 401
            "billing_error" -> 402
            "invalid_request_error" -> 400
            else -> 503
        }
        throw AiException(aiProblem(status, error.toString(), photo = true))
    }

    private fun JSONObject.string(key: String): String? = (opt(key) as? String)?.takeIf(String::isNotEmpty)
}
