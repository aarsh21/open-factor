package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

/** Everything that can go wrong, by what the person can do about it. */
enum class AiProblem {
    /** The provider does not accept the key. */
    KEY,
    /** No credit, a spending limit, or a plan that does not cover this. */
    CREDIT,
    LIMIT, MODEL,
    /** This model does not take pictures. */
    BLIND,
    BUSY, OFFLINE, SLOW,
    /** The provider declined to answer. */
    REFUSED,
    /** An answer that is not a list of foods. */
    UNREADABLE,
    /** The phone no longer holds the key: restored from another phone, or its key store was reset. */
    LOST_KEY,
    /** Closed before the answer came. Nothing is sent again without being asked. */
    STOPPED,
}

class AiException(val problem: AiProblem) : Exception(problem.name)

/**
 * Reads an error by its status and its machine-readable code. The provider's own sentence is only searched, never shown
 * or kept: some of them repeat part of the key.
 */
fun aiProblem(status: Int, body: String, photo: Boolean): AiProblem {
    val error = aiErrorObject(body)
    val codes = listOf("code", "type", "status", "reason", "name").mapNotNull { error?.opt(it) as? String }.joinToString(" ").lowercase()
    val words = (error?.optString("message").orEmpty().ifEmpty { body.take(2_000) } + " " + error?.optJSONArray("details")?.toString().orEmpty().take(2_000)).lowercase()
    fun code(vararg parts: String) = parts.any { it in codes }
    fun says(vararg parts: String) = parts.any { it in words }
    return when {
        status == 402 || code("insufficient_quota", "credit_balance", "spend_limit", "usage_limit_exceeded", "insufficient_balance", "billing", "spend_cap") -> AiProblem.CREDIT
        status == 401 || code("api_key_invalid", "invalid_api_key", "authentication") || says("api_key_invalid", "api key not valid", "invalid api key", "incorrect api key", "api key expired") -> AiProblem.KEY
        status == 429 && says("insufficient balance", "credit balance", "spend limit", "spend cap", "billing details") -> AiProblem.CREDIT
        status == 429 -> AiProblem.LIMIT
        status == 403 && (code("entitlement") || says("subscri", "billing", "credit", "payment")) -> AiProblem.CREDIT
        status == 403 -> if (code("moderation", "content_policy")) AiProblem.REFUSED else if (says("model")) AiProblem.MODEL else AiProblem.KEY
        code("model_not_found", "model_not_available", "model_decommissioned") || status == 404 || status == 410 -> AiProblem.MODEL
        photo && status in setOf(400, 415, 422) && says("image", "vision", "multimodal", "modalit") -> AiProblem.BLIND
        status == 400 && says("credit balance", "spend limit", "usage limit") -> AiProblem.CREDIT
        status == 400 && says("model") && says("not exist", "not found", "unknown", "not a valid", "invalid model", "deprecated", "decommissioned", "retired") -> AiProblem.MODEL
        code("content_policy", "content_filter", "safety") -> AiProblem.REFUSED
        status == 408 || status == 504 -> AiProblem.SLOW
        status >= 500 -> AiProblem.BUSY
        else -> AiProblem.UNREADABLE
    }
}

private fun aiErrorObject(body: String): JSONObject? = runCatching {
    val text = body.trim()
    // Gemini wraps a streamed error in a list.
    val root = if (text.startsWith("[")) JSONArray(text).getJSONObject(0) else JSONObject(text)
    root.optJSONObject("error") ?: root
}.getOrNull()
