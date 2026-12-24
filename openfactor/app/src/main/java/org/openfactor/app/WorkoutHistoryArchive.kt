package org.openfactor.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/**
 * Keep saved history out of the file synchronously rewritten for every logger edit: workouts in one
 * archive, food in one archive per month, so logging a chai rewrites this month and nothing else.
 */
internal class WorkoutHistoryArchive(context: Context, name: String) {
    private val directory = File(context.filesDir, "workout-history/${StorageRecoverySnapshot.digest(name.toByteArray(Charsets.UTF_8))}")
    private var cachedHistory: List<Workout>? = null
    private var cachedDigest: String? = null
    private var cachedEntries: List<FoodEntry>? = null
    private var cachedMonths: Map<YearMonth, Pair<List<FoodEntry>, String>> = emptyMap()
    private var lastPruned: Set<String>? = null
    // Identity caches: avoid re-parsing the snapshot just encoded, or an unchanged checkpoint, per save.
    private data class Snapshot(val raw: String, val keys: Set<String>)
    private var encoded: Snapshot? = null
    private var checkpointCache: Snapshot? = null

    fun read(digest: String): ByteArray? = File(directory, "$digest.json").takeIf { it.isFile }
        ?.let { file -> AtomicFile(file).openRead().use { it.readBytes() } }

    fun decode(raw: String): AppData {
        val data = StorageRecoverySnapshot.decode(raw, ::read)
        val references = StorageRecoverySnapshot.References(JSONObject(raw))
        cachedHistory = data.history
        cachedDigest = references.history
        cachedEntries = data.nutrition.entries
        cachedMonths = data.nutrition.entries.byMonth().mapNotNull { (month, entries) -> references.food[month]?.let { month to (entries to it) } }.toMap()
        return data
    }

    fun encode(data: AppData): String {
        val history = if (data.history.isEmpty()) null else historyKey(data.history)
        val food = foodKeys(data.nutrition.entries)
        val document = DataCodec.document(data.copy(history = emptyList(), nutrition = data.nutrition.copy(entries = emptyList())))
        if (history != null) document.put("storageHistory", history)
        if (food.isNotEmpty()) document.put("storageFood", JSONObject(food.mapKeys { it.key.toString() }))
        return document.toString().also { encoded = Snapshot(it, food.values.toSet() + listOfNotNull(history)) }
    }

    private fun historyKey(history: List<Workout>): String {
        cachedDigest?.takeIf { history === cachedHistory && stored(it) }?.let { return it }
        return write(DataCodec.encodeHistory(history)).also { cachedHistory = history; cachedDigest = it }
    }

    private fun foodKeys(entries: List<FoodEntry>): Map<YearMonth, String> {
        if (entries !== cachedEntries || cachedMonths.values.any { !stored(it.second) }) {
            cachedMonths = entries.byMonth().mapValues { (month, own) ->
                cachedMonths[month]?.takeIf { (saved, key) -> saved == own && stored(key) }
                    ?: (own to write(NutritionCodec.encodeEntries(own).toString()))
            }
            cachedEntries = entries
        }
        return cachedMonths.mapValues { it.value.second }
    }

    private fun stored(digest: String) = File(directory, "$digest.json").isFile

    /** Always rewrites when the records change: an existing archive may itself be damaged. */
    private fun write(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val hash = StorageRecoverySnapshot.digest(bytes)
        check(directory.isDirectory || directory.mkdirs()) { "Could not create workout history archive" }
        val atomic = AtomicFile(File(directory, "$hash.json"))
        // Even a failed snapshot commit can leave new files behind.
        lastPruned = null
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            atomic.finishWrite(output)
        } catch (failure: Exception) {
            atomic.failWrite(output)
            throw failure
        }
        return hash
    }

    /** Call only after the primary snapshot commits; the startup checkpoint remains recoverable. */
    fun prune(primary: String, checkpoint: String?, preserveOriginals: Boolean) {
        if (preserveOriginals) return
        val primaryKeys = encoded?.takeIf { it.raw === primary }?.keys ?: references(primary)
        val backup = checkpoint?.let { raw ->
            checkpointCache?.takeIf { it.raw === raw } ?: run {
                // Unknown references protect every file until the checkpoint can be read or replaced.
                val keys = runCatching { references(raw) }.getOrNull() ?: return
                Snapshot(raw, keys)
            }
        }
        checkpointCache = backup
        val keep = primaryKeys + backup?.keys.orEmpty()
        if (lastPruned == keep) return
        val files = directory.listFiles() ?: return
        val obsolete = files.filter { it.name.endsWith(".json") && it.name.removeSuffix(".json") !in keep }
        lastPruned = if (obsolete.all { it.delete() || !it.exists() }) keep else null
    }

    fun exportRecovery(zip: ZipOutputStream) {
        directory.listFiles()?.filter { it.name.matches(Regex("[0-9a-f]{64}\\.json")) }?.sortedBy { it.name }?.forEach { file ->
            zip.putNextEntry(ZipEntry("history/${file.name}"))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    private fun references(raw: String): Set<String> = StorageRecoverySnapshot.References(JSONObject(raw)).all
}
