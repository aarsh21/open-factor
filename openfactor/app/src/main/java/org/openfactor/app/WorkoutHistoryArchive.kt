package org.openfactor.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.nio.file.Files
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
internal class WorkoutHistoryArchive(context: Context, name: String, private val freeSpace: (File) -> Long = File::getUsableSpace) {
    private val directory = File(context.filesDir, "workout-history/${StorageRecoverySnapshot.digest(name.toByteArray(Charsets.UTF_8))}")
    /**
     * Nothing rewrites the files of past years any more, so each file of workouts is kept twice: what damages one leaves
     * the other. Android's AtomicFile already protects a file while it is written.
     */
    private val copies = File("${directory.path}-copies")
    @Volatile private var usedCopy = false
    private var uncopied: List<String> = emptyList()
    private var kept: Set<String> = emptySet()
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

    /**
     * A file that the phone cannot read is as good as missing. Before Android 11 a write that was cut short leaves only
     * the backup of the file, which AtomicFile puts back when asked to read: looking for the file first would miss it.
     */
    private fun bytes(folder: File, digest: String): ByteArray? =
        try { AtomicFile(File(folder, "$digest.json")).readFully() } catch (_: IOException) { null }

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
        keepHistory(data.history, stored)
        val food = foodKeys(data.nutrition.entries, stored)
        val raw = snapshot(data, food)
        // Only the snapshot and its checkpoint are still to be written, so the room they need is known.
        return if (protectHistory(data.history, ROOM_TO_SAVE + raw.length * ROOM_PER_CHARACTER)) raw else snapshot(data, food)
    }

    private fun snapshot(data: AppData, food: Map<YearMonth, String>): String {
        val history = cachedPieces.map { it.first }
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

    private fun keepHistory(history: List<Workout>, stored: Set<String>) {
        if (history !== cachedHistory || cachedPieces.any { !stored.holds(it.first) }) {
            // One big archive was written afresh with every change, which also repaired it. A piece that is kept has to
            // prove that it needs no repair: read on all cores, that is a fraction of writing years of workouts.
            val pieces = cachedPieces.parallelStream().filter { intact(directory, it.first) }.collect(Collectors.toList())
            val copied = pieces.parallelStream().map { it.first }.filter { intact(copies, it) }.collect(Collectors.toSet())
            cachedPieces = HistoryPieces.divide(history, pieces.map { it.second }).map { own ->
                pieces.firstOrNull { it.second === own } ?: (write(DataCodec.encodeHistory(own)) to own)
            }
            uncopied = cachedPieces.map { it.first } - copied
            // By name: a history that is divided again can arrive at the very files that the checkpoint names.
            kept = cachedPieces.map { it.first }.filterTo(HashSet()) { stored.holds(it) }
            cachedHistory = history
        }
    }

    /**
     * Copies what has none yet. A file that was there before is also what the startup checkpoint relies on. Where such a
     * file can have no copy, the whole history is written once more instead, as every version up to 0.22.1 did: then one
     * damaged file never costs both. Returns whether the files that hold the history are still the same.
     */
    private fun protectHistory(history: List<Workout>, reserved: Long): Boolean {
        val bare = uncopied.filterNot { keepCopy(it, reserved) }
        uncopied = emptyList()
        if (bare.none { it in kept }) return true
        // Too full for either: the workout is saved all the same, and the next change of the history tries again.
        val size = cachedPieces.sumOf { File(directory, "${it.first}.json").length() }
        if (freeSpace(directory) <= size + reserved) return true
        return try { cachedPieces = listOf(write(DataCodec.encodeHistory(history)) to history); false } catch (_: IOException) { true }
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

    /** A copy never takes the room that saving needs. */
    private fun keepCopy(digest: String, reserved: Long): Boolean {
        val bytes = bytes(directory, digest)?.takeIf { freeSpace(directory) > it.size + reserved } ?: return false
        return try { write(copies, "$digest.json", bytes); true } catch (_: IOException) { false } catch (_: IllegalStateException) { false }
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
        val obsolete = (files.asList() + copies.listFiles().orEmpty()).filter { ".json" in it.name && it.name.substringBefore(".json") !in keep }
        lastPruned = if (obsolete.all { it.delete() || !it.exists() }) keep else null
    }

    fun exportRecovery(zip: ZipOutputStream) {
        // An export that lacks a file must fail: once it succeeds, the originals and the files only they need are removed.
        val listed = listOf(directory, copies).associateWith(::digests)
        listed.values.flatten().distinct().sorted().forEach { digest ->
            // The one that can be restored, or else the damaged bytes as they are.
            val files = listed.filterValues { digest in it }.keys.map { bytes(it, digest) }
            val best = files.firstOrNull { it != null && StorageRecoverySnapshot.digest(it) == digest }
                ?: if (null in files) throw IOException("A saved archive cannot be read") else files.first()
            zip.putNextEntry(ZipEntry("history/$digest.json"))
            zip.write(best)
            zip.closeEntry()
        }
    }

    /** What a folder holds, as files or as the backups that a write leaves when it is cut short. */
    private fun digests(folder: File): Set<String> {
        val names = folder.list() ?: if (Files.notExists(folder.toPath())) return emptySet() else throw IOException("The saved archives cannot be listed")
        return names.filter { it.endsWith(".json") || it.endsWith(".json.bak") }.map { it.substringBefore(".json") }.filterTo(HashSet(), StorageRecoverySnapshot::isDigest)
    }

    private fun references(raw: String): Set<String> = StorageRecoverySnapshot.References(JSONObject(raw)).all
}

/**
 * What stays free for saving: Android writes the snapshot and its checkpoint each as a new file before it removes the
 * old one, with every quotation mark spelled out.
 */
private const val ROOM_TO_SAVE = 256L shl 10
private const val ROOM_PER_CHARACTER = 12L
