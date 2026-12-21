package org.openfactor.app

import java.security.MessageDigest
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the exact originals in a storage-recovery export (`original-<digest>.json` snapshots plus
 * `history/<digest>.json` archives) back into restorable app data. Originals are never rewritten by
 * the export, so internal `storageHistory` references are resolved here, against verified archives.
 */
object StorageRecoverySnapshot {
    private val digestPattern = Regex("[0-9a-f]{64}")

    fun isDigest(value: String): Boolean = value.matches(digestPattern)

    /** Every archive an internal snapshot refers to: the workout history and one file per month of food. */
    class References(json: JSONObject) {
        val history: String? = if (json.has("storageHistory")) digestOf(json.getString("storageHistory")) else null
        val food: Map<YearMonth, String> = if (!json.has("storageFood")) emptyMap() else json.getJSONObject("storageFood").let { months ->
            months.keys().asSequence().associate { YearMonth.parse(it) to digestOf(months.getString(it)) }.toSortedMap()
        }
        val all: Set<String> get() = food.values.toSet() + listOfNotNull(history)

        private fun digestOf(value: String) = value.also { require(isDigest(it)) { "Invalid storage archive identity" } }
    }

    /** Decodes one original. [archive] returns an archive's bytes by digest, or null when absent. */
    fun decode(raw: String, archive: (String) -> ByteArray?): AppData {
        val json = JSONObject(raw)
        DataCodec.requireSupportedVersion(json)
        val references = References(json)
        return DataCodec.decode(json, references.history?.let { history(it, archive) },
            references.food.takeIf { it.isNotEmpty() }?.values?.flatMap { food(it, archive) })
    }

    /** Settings and every record that can still be read. Only for when no complete snapshot is left. */
    fun decodeAvailable(raw: String, archive: (String) -> ByteArray?): AppData {
        val json = JSONObject(raw)
        val references = References(json)
        fun <T> readable(read: () -> List<T>): List<T> = try { read() } catch (_: Exception) { emptyList() }
        return DataCodec.decode(json, references.history?.let { readable { history(it, archive) } },
            references.food.takeIf { it.isNotEmpty() }?.values?.flatMap { readable { food(it, archive) } })
    }

    private fun history(key: String, archive: (String) -> ByteArray?) = DataCodec.decodeHistory(verified(key, archive))
    private fun food(key: String, archive: (String) -> ByteArray?) = NutritionCodec.decodeEntries(JSONArray(verified(key, archive)))

    private fun verified(key: String, archive: (String) -> ByteArray?): String {
        val bytes = requireNotNull(archive(key)) { "A saved archive is missing" }
        require(digest(bytes) == key) { "A saved archive is damaged" }
        return bytes.toString(Charsets.UTF_8)
    }

    /**
     * The most recent complete original: an original whose history is missing or damaged is never
     * restored as an empty history. Recency is the latest workout or food logged, then the longer history.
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
        nutrition.entries.maxOfOrNull { it.loggedAt } ?: Long.MIN_VALUE,
    )

    fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
