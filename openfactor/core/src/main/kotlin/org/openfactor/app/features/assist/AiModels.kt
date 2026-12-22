package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

/** A provider's live list, down to the models that can read a photo and answer in words. Newest first where it says so. */
fun aiModels(provider: AiProvider, body: String): List<AiModel> {
    val text = body.trim()
    val list = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).let { root ->
        root.optJSONArray("data") ?: root.optJSONArray("models") ?: throw IllegalArgumentException("Not a model list")
    }
    return (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { model ->
        val id = (model.text("id") ?: model.text("name")).orEmpty().removePrefix("models/")
        if (id.length !in 1..200 || id.any { it.isWhitespace() || it.isISOControl() } || !model.readsPhotos(provider, id)) null
        else AiModel(id, aiModelName(model.text("display_name") ?: model.text("displayName") ?: model.text("name").takeIf { model.has("id") } ?: id))
    }.distinctBy { it.id }.take(1_000)
}

/** The one already chosen when a key is connected: a known good model, else the closest relative of one, else the first. */
fun aiDefaultModel(provider: AiProvider, models: List<AiModel>): AiModel? =
    provider.favourites.firstNotNullOfOrNull { wanted -> models.find { it.id == wanted } }
        ?: provider.favourites.firstNotNullOfOrNull { wanted -> models.find { wanted.lowercase() in it.id.lowercase() } }
        ?: models.firstOrNull()

private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.trim()?.ifEmpty { null }

/** "OpenAI: GPT-6 Luna" and "models/gemini-helium" are read as the model's own name. */
private fun aiModelName(name: String) = name.removePrefix("models/").substringAfterLast('/').substringAfter(": ").filterNot(Char::isISOControl).trim().take(60)

private fun JSONArray?.mentions(part: String) = this != null && (0 until length()).any { part in optString(it) }

/** Asked of the list where it says; otherwise of the provider's documentation. Not known to read photos means not offered. */
private fun JSONObject.readsPhotos(provider: AiProvider, id: String): Boolean = when (provider) {
    AiProvider.OPENROUTER -> optJSONObject("architecture").let { it != null && it.optJSONArray("input_modalities").mentions("image") && it.optJSONArray("output_modalities").onlyText() } &&
        optJSONArray("supported_parameters").mentions("structured_outputs") && ":batch" !in id && !id.startsWith("openrouter/")
    AiProvider.OPENCODE, AiProvider.OPENCODE_GO -> optString("type", "chat") == "chat" && !id.endsWith("-free") &&
        optJSONObject("modalities").let { it != null && it.optJSONArray("input").mentions("image") && it.optJSONArray("output").onlyText() } &&
        optJSONObject("capabilities")?.optBoolean("structured_output") == true
    AiProvider.XAI -> optJSONArray("input_modalities").mentions("image") && optJSONArray("output_modalities").let { it == null || it.onlyText() }
    AiProvider.ANTHROPIC -> optJSONObject("capabilities").let { it != null && it.supports("image_input") && it.supports("structured_outputs") } && optString("lifecycle") != "retired"
    AiProvider.MISTRAL -> optJSONObject("capabilities").let { it != null && it.optBoolean("vision") && it.optBoolean("completion_chat") } && !optBoolean("archived")
    AiProvider.GEMINI -> optJSONArray("supportedGenerationMethods").mentions("generateContent") && id.startsWith("gemini-") && geminiOther.none { it in id }
    AiProvider.OPENAI -> openAiSees.matches(id)
    AiProvider.DEEPSEEK -> "flash" in id
    AiProvider.GROQ -> id == "qwen/qwen3.8-27b" || id == "meta-models/muse-spark-open"
    AiProvider.TOGETHER -> togetherSees.any { id.startsWith(it, ignoreCase = true) }
    AiProvider.FIREWORKS -> optBoolean("supports_image_input") || fireworksSees.any { it in id }
    AiProvider.CUSTOM -> true
}

private fun JSONArray?.onlyText() = this != null && length() == 1 && optString(0) == "text"
private fun JSONObject.supports(name: String) = optJSONObject(name)?.optBoolean("supported") == true

private val geminiOther = listOf("image", "tts", "audio", "live", "embedding", "omni", "banana", "robotics", "computer", "decision", "customtools", "transcri", "translate")
/** OpenAI's list gives only names. All its current general models read images; dated copies and special versions are left out. */
private val openAiSees = Regex("gpt-([5-9]|\\d\\d)(\\.\\d+)?(-(luna|terra|sol|astra|mini|nano))?")
private val togetherSees = listOf("Qwen/Qwen3.5-9B", "moonshotai/Kimi-K3", "nvidia/NVIDIA-Nemotron-3.5-Super-VL", "stepfun-ai/Step-5", "tencent/Hy4")
private val fireworksSees = listOf("/kimi-k3p1-pro", "/deepseek-v4p1-flash", "/qwen3p7-plus", "/step-3p7-flash", "/gemma-4-31b-it")
