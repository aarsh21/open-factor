package org.openfactor.app

/** What the person typed, as the address the app would actually contact. Null when it is not one. */
internal fun syncServerAddress(input: String): String? {
    val text = input.trim().trimEnd('/')
    if (text.isEmpty() || text.any(Char::isWhitespace)) return null
    val address = if ("://" in text) text else "https://$text"
    return runCatching { normalizeSyncServer(address) }.getOrNull()
}

/** The part of an address people recognise: host, plus a port when it is not the default. */
internal fun syncServerName(server: String): String {
    val uri = runCatching { java.net.URI(syncServerAddress(server) ?: server) }.getOrNull()
    val host = uri?.host ?: return server
    return if (uri.port > 0) "$host:${uri.port}" else host
}

internal enum class SyncHealth { OFF, SYNCING, PROBLEM, REVIEW, PENDING, CURRENT }

internal val SyncUiState.health: SyncHealth
    get() = when {
        !connected -> SyncHealth.OFF
        busy -> SyncHealth.SYNCING
        error != null -> SyncHealth.PROBLEM
        conflicts.isNotEmpty() -> SyncHealth.REVIEW
        pending > 0 -> SyncHealth.PENDING
        else -> SyncHealth.CURRENT
    }

internal fun SyncUiState.headline(): String = when (health) {
    SyncHealth.OFF -> "Not connected"
    SyncHealth.SYNCING -> "Syncing…"
    SyncHealth.PROBLEM -> "Couldn’t sync"
    SyncHealth.REVIEW -> if (conflicts.size == 1) "1 workout to review" else "${conflicts.size} workouts to review"
    SyncHealth.PENDING -> if (pending == 1) "1 change waiting" else "$pending changes waiting"
    SyncHealth.CURRENT -> "Up to date"
}
