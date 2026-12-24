package org.openfactor.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.time.YearMonth
import java.util.stream.Collectors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keep saved history out of the file synchronously rewritten for every logger edit: workouts in archives of a few weeks
 * each, food in one archive per month, so logging a chai rewrites this month and nothing else.
 */
internal class WorkoutHistoryArchive(context: Context, name: String) {
    private val directory = File(context.filesDir, "workout-history/${StorageRecoverySnapshot.digest(name.toByteArray(Charsets.UTF_8))}")
    /**
     * Nothing rewrites the files of past years any more, so each file of workouts is kept twice: what damages one leaves
     * the other. Android's AtomicFile already protects a file while it is written.
     */
    private val copies = File("${directory.path}-copies")
    @Volatile private var usedCopy = false
    private var uncopied: List<String> = emptyList()
    // What is on disk. Records are only ever listed here with the archive that holds exactly them.
    private var cachedHistory: List<Workout>? = null
    private var cachedPieces: List<Pair<String, List<Workout>>> = emptyList()
    private var cachedEntries: List<FoodEntry>? = null
    private var cachedMonths: Map<YearMonth, Pair<String, List<FoodEntry>>> = emptyMap()
    private var lastPruned: Set<String>? = null
    // Identity caches: avoid re-parsing the snapshot just encoded, or an unchanged checkpoint, per save.
    private data class Snapshot(val raw: String, val keys: Set<String>)
    private var encoded: Snapshot? = null
    private var opened: Snapshot? = null
    private var checkpointCache: Snapshot? = null
    private val text = SnapshotText()
    private var withoutEntries = NutritionLog()

    /** A file that the phone cannot read is as good as missing. */
    private fun bytes(folder: File, digest: String): ByteArray? = File(folder, "$digest.json").takeIf { it.isFile }
        ?.let { try { AtomicFile(it).readFully() } catch (_: IOException) { null } }

    fun read(digest: String): ByteArray? = bytes(directory, digest)
    fun copy(digest: String): ByteArray? { usedCopy = true; return bytes(copies, digest) }

    fun decode(raw: String): AppData {
        usedCopy = false
        val contents = StorageRecoverySnapshot.read(raw, ::copy, ::read)
        val data = contents.data
        cachedPieces = contents.history
        cachedMonths = contents.food
        opened = Snapshot(raw, (contents.history.map { it.first } + contents.food.values.map { it.first }).toSet())
        // Records kept in the snapshot itself are in no archive yet, and one that was read from its copy needs repair: the
        // next save has to write them.
        cachedHistory = data.history.takeIf { !usedCopy }?.takeIf { contents.history.sumOf { piece -> piece.second.size } == it.size }
        cachedEntries = data.nutrition.entries.takeIf { contents.food.values.sumOf { month -> month.second.size } == it.size }
        return data
    }

    fun encode(data: AppData): String {
        // Another store may have pruned since. One look at the folder answers for every archive.
        val stored = directory.list().orEmpty().toHashSet()
        val history = historyKeys(data.history, stored)
        val food = foodKeys(data.nutrition.entries, stored)
        // After everything that has to be written, and before the snapshot makes the files count.
        uncopied.forEach(::keepCopy)
        uncopied = emptyList()
        val archives = LinkedHashMap<String, Any>()
        // A history that fits one archive is written the way every version reads it.
        if (history.isNotEmpty()) archives["storageHistory"] = history.singleOrNull() ?: JSONArray(history)
        if (history.size > 1) archives["storageHistoryChecksum"] = StorageRecoverySnapshot.checksum(history)
        if (food.isNotEmpty()) archives["storageFood"] = JSONObject(food.mapKeys { it.key.toString() })
        return text.of(data.withoutRecords(), archives).also { encoded = Snapshot(it, food.values.toSet() + history) }
    }

    /** From now on no file on disk counts as holding its records: the next [encode] writes them all again. */
    fun forget() {
        cachedHistory = null
        cachedPieces = emptyList()
        cachedEntries = null
        cachedMonths = emptyMap()
    }

    /** Writes nothing. Whoever calls it after opening spares the first logged set the text of everything else there is. */
    fun prepare(data: AppData) { text.of(data.withoutRecords()) }

    private fun AppData.withoutRecords(): AppData {
        if (nutrition.foods !== withoutEntries.foods || nutrition.meals !== withoutEntries.meals || nutrition.goals !== withoutEntries.goals)
            withoutEntries = nutrition.copy(entries = emptyList())
        return copy(history = emptyList(), nutrition = withoutEntries)
    }

    private fun historyKeys(history: List<Workout>, stored: Set<String>): List<String> {
        if (history !== cachedHistory || cachedPieces.any { !stored.holds(it.first) }) {
            // One big archive was written afresh with every change, which also repaired it. A piece that is kept has to
            // prove that it needs no repair: read on all cores, that is a fraction of writing years of workouts.
            val pieces = cachedPieces.parallelStream().filter { intact(directory, it.first) }.collect(Collectors.toList())
            val copied = pieces.parallelStream().map { it.first }.filter { intact(copies, it) }.collect(Collectors.toSet())
            cachedPieces = HistoryPieces.divide(history, pieces.map { it.second }).map { own ->
                pieces.firstOrNull { it.second === own } ?: (write(DataCodec.encodeHistory(own)) to own)
            }
            uncopied = cachedPieces.map { it.first } - copied
            cachedHistory = history
        }
        return cachedPieces.map { it.first }
    }

    private fun foodKeys(entries: List<FoodEntry>, stored: Set<String>): Map<YearMonth, String> {
        if (entries !== cachedEntries || cachedMonths.values.any { !stored.holds(it.first) }) {
            cachedMonths = entries.byMonth().mapValues { (month, own) ->
                cachedMonths[month]?.takeIf { (key, saved) -> saved == own && stored.holds(key) }
                    ?: (write(NutritionCodec.encodeEntries(own).toString()) to own)
            }
            cachedEntries = entries
        }
        return cachedMonths.mapValues { it.value.first }
    }

    private fun intact(folder: File, digest: String): Boolean = bytes(folder, digest)?.let(StorageRecoverySnapshot::digest) == digest

    /** A copy never takes the room that saving needs. Without one the workout is saved all the same, and the next change of the history tries again. */
    private fun keepCopy(digest: String) {
        val bytes = bytes(directory, digest)?.takeIf { directory.usableSpace > it.size + ROOM_TO_SAVE } ?: return
        try { write(copies, "$digest.json", bytes) } catch (_: IOException) { } catch (_: IllegalStateException) { }
    }

    private fun Set<String>.holds(digest: String) = "$digest.json" in this

    /** Always rewrites when the records change: an existing archive may itself be damaged. */
    private fun write(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return StorageRecoverySnapshot.digest(bytes).also { write(directory, "$it.json", bytes) }
    }

    private fun write(folder: File, name: String, bytes: ByteArray) {
        check(folder.isDirectory || folder.mkdirs()) { "Could not create workout history archive" }
        val atomic = AtomicFile(File(folder, name))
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
    }

    /** Call only after the primary snapshot commits; the startup checkpoint remains recoverable. */
    fun prune(primary: String, checkpoint: String?, preserveOriginals: Boolean) {
        if (preserveOriginals) return
        val primaryKeys = encoded?.takeIf { it.raw === primary }?.keys ?: references(primary)
        val backup = checkpoint?.let { raw ->
            checkpointCache?.takeIf { it.raw === raw } ?: run {
                // Unknown references protect every file until the checkpoint can be read or replaced.
                val keys = opened?.takeIf { it.raw == raw }?.keys ?: runCatching { references(raw) }.getOrNull() ?: return
                Snapshot(raw, keys)
            }
        }
        checkpointCache = backup
        val keep = primaryKeys + backup?.keys.orEmpty()
        if (lastPruned == keep) return
        val files = directory.listFiles() ?: return
        val obsolete = (files.asList() + copies.listFiles().orEmpty()).filter { it.name.endsWith(".json") && it.name.removeSuffix(".json") !in keep }
        lastPruned = if (obsolete.all { it.delete() || !it.exists() }) keep else null
    }

    fun exportRecovery(zip: ZipOutputStream) {
        listOf(directory, copies).flatMap { it.list().orEmpty().toList() }.distinct().sorted().forEach { name ->
            val digest = name.removeSuffix(".json").takeIf(StorageRecoverySnapshot::isDigest) ?: return@forEach
            // The one that can be restored, or else the damaged bytes as they are. An export that lacks a file must fail: once
            // it succeeds, the originals and the files only they need are removed.
            val files = listOf(directory, copies).filter { File(it, name).isFile }.map { bytes(it, digest) }
            val best = files.firstOrNull { it != null && StorageRecoverySnapshot.digest(it) == digest }
                ?: if (null in files) throw IOException("A saved archive cannot be read") else files.firstOrNull() ?: return@forEach
            zip.putNextEntry(ZipEntry("history/$name"))
            zip.write(best)
            zip.closeEntry()
        }
    }

    private fun references(raw: String): Set<String> = StorageRecoverySnapshot.References(JSONObject(raw)).all
}

/** More than a snapshot and the food of a month take: 4 MB. */
private const val ROOM_TO_SAVE = 4L shl 20
