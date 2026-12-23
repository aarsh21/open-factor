package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

/** Everything one request says: fixed instructions, the words and photos it is about, and the form of the answer. */
class AiQuestion(internal val instructions: String, internal val words: String, val photos: List<String>, internal val form: String, internal val schema: JSONObject)

/**
 * What one meal is asked about: a photo, words, or both. [always] is what the person wrote down about their own food.
 * Nothing else about them is ever part of a request.
 */
class MealQuestion(val words: String, val photo: String?, val always: List<String> = emptyList()) {
    init { require(words.isNotBlank() || photo != null) { "Nothing to read" } }
    fun asked() = AiQuestion(MEAL_INSTRUCTIONS, mealWords(this), listOfNotNull(photo), "meal", mealSchema())
}

/** Ready to send. Printing it shows the address only, so a key cannot reach a log by accident. */
class AiCall(val url: String, val headers: Map<String, String>, val body: String?) {
    override fun toString() = "AiCall($url)"
}

private const val AGENT = "OpenFactor"
/** Room for a feast and for a model that thinks first, and an upper bound on what one answer can cost. */
private const val MAX_ANSWER = 8_000

private fun AiConnection.headers(key: String): Map<String, String> = buildMap {
    put("User-Agent", AGENT)
    put("Accept", "application/json")
    when (provider.format) {
        AiFormat.MESSAGES -> { put("x-api-key", key); put("anthropic-version", "2026-10-21") }
        AiFormat.GEMINI -> put("x-goog-api-key", key)
        else -> put("Authorization", "Bearer $key")
    }
    if (provider == AiProvider.OPENROUTER) put("X-Title", "Open Factor")
}

/** Free of charge everywhere, so it is also how a key is checked. */
fun aiModelsCall(connection: AiConnection, key: String) = AiCall(connection.modelsUrl, connection.headers(key), null)

/** OpenRouter and OpenCode show their lists to anyone, so a key is checked against something only its owner can read. */
fun aiKeyCheck(connection: AiConnection, key: String): AiCall? = when (connection.provider) {
    AiProvider.OPENROUTER -> AiCall("https://openrouter.ai/api/v1/key", connection.headers(key), null)
    AiProvider.OPENCODE_GO -> AiCall("https://opencode.ai/inference/go/v1/usage", connection.headers(key), null)
    AiProvider.OPENCODE -> AiCall("https://opencode.ai/console/api/v1/models", connection.headers(key), null)
    else -> null
}

/** [session] names this one request, never the person or the phone. */
fun aiCall(connection: AiConnection, key: String, question: AiQuestion, session: String): AiCall {
    val headers = connection.headers(key) + mapOf("Content-Type" to "application/json", "Accept" to "text/event-stream") +
        if (connection.provider == AiProvider.OPENCODE || connection.provider == AiProvider.OPENCODE_GO) mapOf("x-opencode-session" to session) else emptyMap()
    val model = connection.model.id
    return when (connection.provider.format) {
        AiFormat.RESPONSES -> AiCall("${connection.base}/responses", headers, responses(connection.provider, model, question).toString())
        AiFormat.CHAT -> AiCall("${connection.base}/chat/completions", headers, chat(connection.provider, model, question).toString())
        AiFormat.MESSAGES -> AiCall("${connection.base}/messages", headers, messages(model, question).toString())
        AiFormat.GEMINI -> AiCall("${connection.base}/models/$model:streamGenerateContent?alt=sse", headers, gemini(question).toString())
    }
}

private fun responses(provider: AiProvider, model: String, ask: AiQuestion) = JSONObject()
    .put("model", model).put("instructions", ask.instructions)
    .put("input", list(JSONObject().put("role", "user").put("content", list(ask.photos.map { JSONObject().put("type", "input_image").put("image_url", "data:image/jpeg;base64,$it").put("detail", "high") } +
        JSONObject().put("type", "input_text").put("text", ask.words)))))
    .put("text", JSONObject().put("format", JSONObject().put("type", "json_schema").put("name", ask.form).put("strict", true).put("schema", ask.schema)))
    .put("reasoning", JSONObject().put("effort", "low").takeIf { provider == AiProvider.OPENAI })
    // Neither the photo nor the answer is kept for later calls.
    .put("store", false).put("max_output_tokens", MAX_ANSWER).put("stream", true)

private fun chat(provider: AiProvider, model: String, ask: AiQuestion) = JSONObject()
    .put("model", model)
    .put("messages", list(
        JSONObject().put("role", "system").put("content", ask.instructions),
        JSONObject().put("role", "user").put("content", if (ask.photos.isEmpty()) ask.words else list(
            ask.photos.map { JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$it")) } +
                JSONObject().put("type", "text").put("text", ask.words))),
    ))
    .put("response_format", when (provider.shape) {
        AiShape.SCHEMA -> JSONObject().put("type", "json_schema").put("json_schema", JSONObject().put("name", ask.form).put("strict", true).put("schema", ask.schema))
        AiShape.OBJECT -> JSONObject().put("type", "json_object")
        AiShape.NONE -> null
    })
    .put(if (provider == AiProvider.GROQ) "max_completion_tokens" else "max_tokens", MAX_ANSWER).put("stream", true)
    .apply {
        when (provider) {
            AiProvider.OPENROUTER -> put("reasoning", JSONObject().put("effort", "low"))
            AiProvider.DEEPSEEK -> put("thinking", JSONObject().put("type", "disabled"))
            AiProvider.GROQ -> if ("qwen" in model) put("reasoning_effort", "none")
            else -> Unit
        }
    }

private fun messages(model: String, ask: AiQuestion) = JSONObject()
    .put("model", model).put("max_tokens", MAX_ANSWER).put("system", ask.instructions)
    .put("messages", list(JSONObject().put("role", "user").put("content", list(ask.photos.map { JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", it)) } +
        JSONObject().put("type", "text").put("text", ask.words)))))
    .put("output_config", JSONObject().put("format", JSONObject().put("type", "json_schema").put("schema", ask.schema)))
    .put("stream", true)

private fun gemini(ask: AiQuestion) = JSONObject()
    .put("systemInstruction", JSONObject().put("parts", list(JSONObject().put("text", ask.instructions))))
    .put("contents", list(JSONObject().put("role", "user").put("parts", list(ask.photos.map { JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", it)) } +
        JSONObject().put("text", ask.words)))))
    .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("responseJsonSchema", ask.schema).put("maxOutputTokens", MAX_ANSWER))

private fun list(vararg items: JSONObject) = JSONArray(items.toList())
private fun list(items: List<JSONObject>) = JSONArray(items)
