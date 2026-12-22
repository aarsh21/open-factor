package org.openfactor.app

import java.net.URI

/** The four ways of asking that every provider below understands one of. */
enum class AiFormat { RESPONSES, CHAT, MESSAGES, GEMINI }

/** How a provider is asked for an answer of a fixed shape. [NONE] relies on the words alone; the reply is checked just as strictly. */
enum class AiShape { SCHEMA, OBJECT, NONE }

/**
 * Everything that differs between providers, from their own documentation (checked 22 December 2026, see
 * docs/open-factor/AI-LOGGING.md). [company] is who receives what is sent. [favourites] are tried in order when a key
 * is connected, so nobody has to pick a model.
 */
enum class AiProvider(
    val label: String, val company: String, val keysPage: String, val format: AiFormat, internal val base: String,
    internal val favourites: List<String>, internal val shape: AiShape = AiShape.SCHEMA, internal val modelsUrl: String = "$base/models",
) {
    OPENAI("OpenAI", "OpenAI", "https://platform.openai.com/api-keys", AiFormat.RESPONSES, "https://api.openai.com/v1",
        listOf("gpt-6.1-terra", "terra", "gpt-6-luna", "luna")),
    ANTHROPIC("Claude", "Anthropic", "https://platform.claude.com/keys/api-keys", AiFormat.MESSAGES, "https://api.anthropic.com/v1",
        listOf("claude-sonnet-5-6", "sonnet", "haiku"), modelsUrl = "https://api.anthropic.com/v1/models?limit=1000"),
    GEMINI("Gemini", "Google", "https://aistudio.google.com/apikey", AiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta",
        listOf("gemini-helium", "gemini-flash-latest", "flash"), modelsUrl = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000"),
    OPENROUTER("OpenRouter", "OpenRouter", "https://openrouter.ai/settings/keys", AiFormat.CHAT, "https://openrouter.ai/api/v1",
        listOf("google/gemini-helium", "openai/gpt-6.1-terra", "~google/gemini-flash-latest", "gemini")),
    OPENCODE_GO("OpenCode Go", "OpenCode", "https://opencode.ai/auth", AiFormat.CHAT, "https://opencode.ai/inference/go/openai/v1",
        listOf("gpt-6-luna", "luna", "claude-haiku-5-5", "haiku", "deepseek-v4.1-flash"), modelsUrl = "https://opencode.ai/inference/go/v1/models"),
    OPENCODE("OpenCode", "OpenCode", "https://opencode.ai/auth", AiFormat.CHAT, "https://opencode.ai/inference/openai/v1",
        listOf("gemini-helium", "gpt-6-luna", "luna", "haiku"), modelsUrl = "https://opencode.ai/inference/v1/models"),
    XAI("Grok", "xAI", "https://console.x.ai/team/default/api-keys", AiFormat.RESPONSES, "https://api.grok.com/v1",
        listOf("grok-4.7", "grok-4"), modelsUrl = "https://api.grok.com/v1/language-models"),
    MISTRAL("Mistral", "Mistral", "https://console.mistral.ai/api-keys", AiFormat.CHAT, "https://api.mistral.ai/v1",
        listOf("mistral-small-latest", "small", "latest")),
    DEEPSEEK("DeepSeek", "DeepSeek", "https://platform.deepseek.com/api_keys", AiFormat.CHAT, "https://api.deepseek.com",
        listOf("deepseek-flash"), AiShape.OBJECT),
    GROQ("Groq", "Groq", "https://console.groq.com/keys", AiFormat.CHAT, "https://api.groq.com/openai/v1",
        listOf("qwen/qwen3.8-27b"), AiShape.OBJECT),
    TOGETHER("Together", "Together AI", "https://api.together.ai/settings/api-keys", AiFormat.CHAT, "https://api.together.xyz/v1",
        listOf("Qwen/Qwen3.5-9B", "Kimi")),
    FIREWORKS("Fireworks", "Fireworks AI", "https://app.fireworks.ai/settings/users/api-keys", AiFormat.CHAT, "https://api.fireworks.ai/inference/v1",
        listOf("accounts/fireworks/models/qwen3p7-plus", "qwen", "kimi")),
    /** Any server that speaks the same chat format, at an address the person types. */
    CUSTOM("Other server", "", "", AiFormat.CHAT, "", emptyList(), AiShape.NONE, "");

    companion object {
        fun named(name: String): AiProvider? = entries.find { it.name == name }
    }
}

/** [readsPhotos] is false once a server has said this model cannot. Models known to be blind are never offered at all. */
data class AiModel(val id: String, val name: String = id, val readsPhotos: Boolean = true)

/** What the app may know and show. The key itself is never part of it. */
data class AiConnection(val provider: AiProvider, val model: AiModel, val server: String = "") {
    init { require((provider == AiProvider.CUSTOM) == server.isNotEmpty()) { "Only another server has its own address" } }

    val base: String get() = server.ifEmpty { provider.base }
    val modelsUrl: String get() = if (server.isEmpty()) provider.modelsUrl else "$server/models"
    val label: String get() = if (server.isEmpty()) provider.label else URI(server).host
    /** Who receives photos and words, for the sentence that says so. */
    val company: String get() = provider.company.ifEmpty { label }
}

/** An address as people paste it: with or without https, a trailing slash or the last part of the path. Null when it cannot be used safely. */
fun aiServer(typed: String): String? {
    val text = typed.trim().let { if ("://" in it) it else "https://$it" }.trimEnd('/').removeSuffix("/chat/completions").trimEnd('/')
    if (text.length > 300 || text.any { it.isWhitespace() || it.isISOControl() }) return null
    val uri = runCatching { URI(text) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
    if (uri.port != -1 && uri.port !in 1..65_535) return null
    return "https://${uri.host.lowercase()}${if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"}${uri.rawPath.orEmpty()}"
}

/** A key as it is pasted. Headers carry it, so anything that could end a header line is refused rather than sent. */
fun aiKey(pasted: String): String? = pasted.trim().removePrefix("Bearer ").trim().trim('"', '\'')
    .takeIf { key -> key.length in 8..4_000 && key.all { it in '!'..'~' } }
