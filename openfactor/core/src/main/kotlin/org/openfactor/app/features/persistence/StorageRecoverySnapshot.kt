package org.openfactor.app

import java.security.MessageDigest
import org.json.JSONObject

/**
 * Reads the exact originals in a storage-recovery export (`original-<digest>.json` snapshots plus
 * `history/<digest>.json` archives) back into restorable app data. Originals are never rewritten by
 * the export, so internal `storageHistory` references are resolved here, against verified archives.
 */
object StorageRecoverySnapshot {
    private val digestPattern = Regex("[0-9a-f]{64}")

    fun isDigest(value: String): Boolean = value.matches(digestPattern)

    /** Decodes one original. [history] returns an archive's bytes by digest, or null when absent. */
    fun decode(raw: String, history: (String) -> ByteArray?): AppData {
        val json = JSONObject(raw)
        DataCodec.requireSupportedVersion(json)
        if (!json.has("storageHistory")) return DataCodec.decode(json)
        val key = json.getString("storageHistory")
        require(isDigest(key)) { "Invalid workout history archive identity" }
        val bytes = requireNotNull(history(key)) { "The workout history archive is missing" }
        require(digest(bytes) == key) { "The workout history archive is damaged" }
        return DataCodec.decode(json, DataCodec.decodeHistory(bytes.toString(Charsets.UTF_8)))
    }

    /**
     * The most recent complete original: an original whose history is missing or damaged is never
     * restored as an empty history. Recency is the latest workout activity, then the longer history.
     */
    fun choose(originals: List<String>, history: (String) -> ByteArray?): AppData {
        val readable = originals.mapNotNull { raw ->
            try { decode(raw, history) } catch (_: Exception) { null }
        }
        require(readable.isNotEmpty()) { "The recovery export has no readable original with its complete workout history" }
        return readable.maxWith(compareBy<AppData> { it.latestActivity() }.thenBy { it.history.size })
    }

    /**
     * Recovery exports made before photos were included, or whose photos were later removed, cannot
     * restore every original photo: drop unavailable references, and records left without a photo,
     * instead of blocking the training history restore.
     */
    fun withAvailablePhotos(data: AppData, available: (String) -> Boolean): AppData = data.copy(
        progressPhotos = data.progressPhotos.mapNotNull { record ->
            record.copy(photos = record.photos.filterValues(available)).takeIf { it.photos.isNotEmpty() }
        },
    )

    private fun AppData.latestActivity(): Long = maxOf(
        history.maxOfOrNull { it.finishedAt ?: it.startedAt } ?: Long.MIN_VALUE,
        active?.startedAt ?: Long.MIN_VALUE,
    )

    fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
