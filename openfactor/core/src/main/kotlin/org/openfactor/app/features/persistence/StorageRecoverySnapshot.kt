package org.openfactor.app

import java.security.MessageDigest
import java.time.DateTimeException
import java.time.YearMonth
import java.util.concurrent.Callable
import java.util.concurrent.ForkJoinPool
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

    /**
     * Every archive an internal snapshot refers to: the workout history and one file per month of food. A long history
     * is several archives in the order of the list, so finishing a workout rewrites only the newest. Versions that know
     * a single archive refuse the list as invalid; they never take it for an empty history.
     *
     * Each archive proves its own contents, and `storageHistoryChecksum` proves that none is missing from that list: one
     * that lost some would open as a shorter history, and the next save would remove the archives it no longer names.
     * [damaged] is for what is left when no snapshot is complete: whatever is still named, each archive once.
     */
    class References(json: JSONObject, damaged: Boolean = false) {
        private val named: (String) -> Boolean = { key -> isDigest(key).also { require(it || damaged) { "Invalid storage archive identity" } } }
        val history: List<String>? = json.opt("storageHistory")?.let { value ->
            (if (value is JSONArray) List(value.length()) { value.get(it).toString() } else listOf(value.toString())).filter(named)
                .let { if (damaged) it.distinct() else it }
        }
        val food: Map<YearMonth, String> = if (!json.has("storageFood")) emptyMap() else json.optJSONObject("storageFood").let { months ->
            require(months != null || damaged) { "The list of saved months is damaged" }
            months?.keys()?.asSequence().orEmpty().filter { !damaged || month(it) != null }.associate { YearMonth.parse(it) to months!!.get(it).toString() }
                .filterValues(named).toSortedMap()
        }
        val all: Set<String> get() = food.values.toSet() + history.orEmpty()

        /** Whether the workouts are all named. Versions up to 0.22.1 name one archive and write no checksum. */
        val wholeHistory: Boolean = history?.isEmpty() != true &&
            json.opt("storageHistoryChecksum") == if (json.opt("storageHistory") is JSONArray) checksum(history.orEmpty()) else null

        init {
            // Without records the key is left out.
            require(damaged || wholeHistory && (food.isNotEmpty() || !json.has("storageFood"))) { "The list of saved archives is damaged" }
        }
    }

    /** One digest over the archives of a divided history, in their order. */
    fun checksum(history: List<String>): String = digest(history.joinToString("\n").toByteArray())

    /** What a snapshot holds, and which of its records came from which archive. */
    class Contents(val data: AppData, val history: List<Pair<String, List<Workout>>>, val food: Map<YearMonth, Pair<String, List<FoodEntry>>>)

    /** Decodes one original. [archive] returns an archive's bytes by digest, or null when absent; several threads ask at once. */
    fun decode(raw: String, archive: (String) -> ByteArray?): AppData = read(raw, archive = archive).data

    /** [copy] is asked for an archive of workouts that is missing or damaged. */
    fun read(raw: String, copy: (String) -> ByteArray? = { null }, archive: (String) -> ByteArray?): Contents {
        val json = JSONObject(raw)
        DataCodec.requireSupportedVersion(json)
        val references = References(json)
        // Years of records are read on every start, so all of the phone's cores share them. Workouts go first: a history
        // still kept in one file takes as long as every month of food together.
        val cores = ForkJoinPool.commonPool()
        val workouts = references.history.orEmpty().map { key -> key to cores.submit(Callable { history(key, copy, archive) }) }
        val months = references.food.entries.map { (month, key) -> month to (key to cores.submit(Callable { food(key, archive) })) }
        try {
            val others = DataCodec.decode(json, references.history?.let { emptyList() }, references.food.takeIf { it.isNotEmpty() }?.let { emptyList() })
            val history = workouts.map { (key, reading) -> key to reading.join() }
            val food = months.associate { (month, reading) -> month to (reading.first to reading.second.join()) }
            val entries = if (food.isEmpty()) others.nutrition.entries else NutritionCodec.distinct(food.values.flatMap { it.second })
            return Contents(others.copy(history = if (references.history == null) others.history else history.flatMap { it.second },
                nutrition = others.nutrition.copy(entries = entries)), history, food)
        } finally {
            // One damaged archive leaves nobody reading the others while the caller already repairs them.
            (workouts.map { it.second } + months.map { it.second.second }).forEach { it.quietlyJoin() }
        }
    }

    /**
     * The settings and every record that can still be read, for when the newer snapshot is not complete. The older one
     * fills in only where an archive of the newer one is lost: with the workouts, or that month of food, as it knows them.
     * A damaged snapshot that is left with no workouts or no food at all has lost them too, whatever its lists say. A
     * workout that was still going in the older one is the last trace of one whose saved form is lost. None comes twice.
     */
    fun salvage(newer: String?, older: String?, copy: (String) -> ByteArray? = { null }, archive: (String) -> ByteArray?): AppData? {
        val left = listOfNotNull(newer, older).mapNotNull { try { Remains(JSONObject(it), copy, archive) } catch (_: Exception) { null } }
        val first = left.firstOrNull() ?: return null
        val second = left.getOrNull(1) ?: return first.data
        val known = first.data.history.mapTo(HashSet()) { it.id }
        val active = first.data.active
        val lost = first.lostWorkouts || known.isEmpty()
        val eaten = first.data.nutrition.entries.mapTo(HashSet()) { it.id }
        val workouts = second.data.history.filter { lost && it.id !in known && it.id != active?.id }
        val entries = second.data.nutrition.entries.filter { (eaten.isEmpty() || first.lost(YearMonth.from(it.date))) && it.id !in eaten }
        return first.data.copy(
            active = active ?: second.data.active?.takeIf { going -> lost && going.id !in known && workouts.none { it.id == going.id } },
            history = when {
                workouts.isEmpty() -> first.data.history
                known.isEmpty() -> workouts
                else -> (first.data.history + workouts).sortedByDescending { it.startedAt }
            },
            nutrition = if (entries.isEmpty()) first.data.nutrition
                else first.data.nutrition.copy(entries = (first.data.nutrition.entries + entries).sortedBy { it.date }),
        )
    }

    private class Remains(json: JSONObject, copy: (String) -> ByteArray?, archive: (String) -> ByteArray?) {
        private val references = References(json, damaged = true)
        private val workouts = references.history?.map { readable { history(it, copy, archive) } }
        private val months = references.food.mapValues { readable { food(it.value, archive) } }
        private val named = json.optJSONObject("storageFood").let { list -> list?.keys()?.asSequence().orEmpty().map { month(it) to list!!.get(it).toString() }.toList() }
        /** Filed under something that is no month. The entries still say when they were eaten. */
        private val astray = named.filter { it.first == null }.map { (_, key) -> readable { food(key.also { require(isDigest(it)) }, archive) } }
        val lostWorkouts = !references.wholeHistory || workouts?.any { it == null } == true
        fun lost(month: YearMonth): Boolean = months[month] == null && (null in astray || named.any { it.first == month })
        val data = DataCodec.decode(json, workouts?.flatMap { it.orEmpty() }?.distinctBy { it.id },
            if (json.has("storageFood")) (months.values + astray).flatMap { it.orEmpty() }.distinctBy { it.id }.sortedBy { it.date } else null)

        private fun <T> readable(read: () -> List<T>): List<T>? = try { read() } catch (_: Exception) { null }
    }

    private fun month(text: String): YearMonth? = try { YearMonth.parse(text) } catch (_: DateTimeException) { null }

    private fun history(key: String, copy: (String) -> ByteArray?, archive: (String) -> ByteArray?): List<Workout> = DataCodec.decodeHistory(
        archive(key)?.takeIf { digest(it) == key } ?: copy(key)?.takeIf { digest(it) == key } ?: throw IllegalArgumentException("A saved archive is missing or damaged"))
    private fun food(key: String, archive: (String) -> ByteArray?): List<FoodEntry> = NutritionCodec.decodeEntries(verified(key, archive))

    private fun verified(key: String, archive: (String) -> ByteArray?): ByteArray {
        val bytes = requireNotNull(archive(key)) { "A saved archive is missing" }
        require(digest(bytes) == key) { "A saved archive is damaged" }
        return bytes
    }

    /**
     * The most recent complete original: an original whose history is missing or damaged is never
     * restored as an empty history. Recency is the latest workout or food logged, then the longer history.
     */
    fun choose(originals: List<String>, history: (String) -> ByteArray?): AppData = chooseWithPreferences(originals, history).first

    /** With it the preferences as they were written, which say which settings that version had. */
    fun chooseWithPreferences(originals: List<String>, history: (String) -> ByteArray?): Pair<AppData, JSONObject> {
        val readable = originals.mapNotNull { raw ->
            try { decode(raw, history) to raw } catch (_: Exception) { null }
        }
        require(readable.isNotEmpty()) { "The recovery export has no readable original with its complete workout history" }
        val (data, raw) = readable.maxWith(compareBy<Pair<AppData, String>> { it.first.latestActivity() }.thenBy { it.first.history.size })
        return data to (JSONObject(raw).optJSONObject("preferences") ?: JSONObject())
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

    fun digest(bytes: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        return String(CharArray(hash.size * 2) { HEX[hash[it / 2].toInt() shr (if (it % 2 == 0) 4 else 0) and 15] })
    }

    private const val HEX = "0123456789abcdef"
}
