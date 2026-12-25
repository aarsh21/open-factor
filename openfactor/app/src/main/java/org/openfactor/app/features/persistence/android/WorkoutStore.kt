package org.openfactor.app

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/**
 * [restoredPreviousData]: the startup checkpoint replaced whatever newer data could not be read.
 * [historyUnavailable]: settings and other records loaded, but an archive of past workouts or of a month
 * of food could not be read, so those are missing until a backup or the recovery export is restored.
 */
data class StorageRecovery(
    val restoredPreviousData: Boolean,
    val originalCount: Int,
    val historyUnavailable: Boolean = false,
)

class WorkoutStore internal constructor(private val context: Context, private val preferencesName: String, freeSpace: (File) -> Long) {
    constructor(context: Context, preferencesName: String = "open_factor") : this(context, preferencesName, File::getUsableSpace)

    private val storageLock = storageLocks.computeIfAbsent("${context.filesDir.absolutePath}/$preferencesName") { Shared() }
    private inline fun <T> locked(block: () -> T): T = synchronized(storageLock, block)
    private val historyArchive = WorkoutHistoryArchive(context, preferencesName, freeSpace)
    private val prefs = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    // SharedPreferences rewrites its whole XML on commit: keep large checkpoints outside the hot file.
    private val recoveryPrefs = context.getSharedPreferences("${preferencesName}_recovery", Context.MODE_PRIVATE)
    // Originals whose preservation has not committed yet; save() commits them with the new data.
    internal val ledger by lazy { SyncLedger(context.applicationContext, preferencesName) }
    private enum class Authority { PREFERENCES, LEDGER }
    private val authority get() = if (prefs.getBoolean("sync_storage_v1", false)) Authority.LEDGER else Authority.PREFERENCES
    private fun primary(): String? = if (authority == Authority.LEDGER) ledger.snapshot() else prefs.getString("data", null)
    private var savedHistory: List<Workout>? = null
    private var replacing = false
    internal var catalogNames: () -> Map<String, String> = { emptyMap() }
    private fun names(data: AppData) = catalogNames() + data.customExercises.associate { it.id to it.name }
    private var unreadable: List<String> = emptyList()
    private enum class Fallback { CHECKPOINT, PARTIAL, EMPTY }
    private var fallback = Fallback.EMPTY

    private fun decode(raw: String?): AppData? = raw?.let {
        try { historyArchive.decode(it) } catch (_: Exception) { null }
    }

    /** The startup checkpoint is on disk before anyone sees what was read. */
    fun load(): AppData = locked {
        readSaved().also {
            savedHistory = it.history
            keepCheckpoint()
        }
    }

    private fun readSaved(): AppData {
        keepCheckpoint()
        val raw = primary()
        val decoded = decode(raw)
        val checkpoint = recoveryPrefs.getString("data_last_good", null)
        // Upgrades can already have a newly saved partial log and dismissed recovery originals.
        if (!recoveryPrefs.contains(SHARING_RECOVERY) && hasRecoveryPayloads())
            recoveryPrefs.edit().putString(SHARING_RECOVERY, newId()).commit()
        if (raw == null && checkpoint == null) return AppData()
        if (decoded != null) {
            unreadable = emptyList()
            storageLock.opened = raw.takeIf { it != checkpoint || storageLock.opened != null || recoveryPrefs.contains(BEFORE_RESTORE) }
            storageLock.restored = false
            return decoded
        }
        // Independent of the alert and the lifetime of the exported originals. Only a successful
        // replacement restore makes missing records authoritative for Health Connect again.
        val recoveryId = newId()
        // Never interpret a recovered (possibly partial) archive as a list of deletions.
        if (authority == Authority.LEDGER) ledger.detach()
        val previous = decode(checkpoint)
        // A damaged history archive must not empty the app, nor may a complete but older checkpoint hide what was saved
        // since: keep the newest readable settings and every readable record of both, and say what may be missing.
        fun salvage(newer: String?, older: String?) = StorageRecoverySnapshot.salvage(newer, older, historyArchive::copy, historyArchive::read)
        // A checkpoint from before a restore is another history. The two are never mixed: it takes over only when no
        // workout of the restored one can be read.
        val restored = if (recoveryPrefs.contains(BEFORE_RESTORE)) salvage(raw, null) else null
        val recovered = restored?.takeIf { it.history.isNotEmpty() || previous == null }
            ?: if (recoveryPrefs.contains(BEFORE_RESTORE)) previous ?: salvage(null, checkpoint) else salvage(raw, checkpoint) ?: previous
        fallback = when {
            recovered == null -> Fallback.EMPTY
            previous != null && recovered !== restored -> Fallback.CHECKPOINT
            else -> Fallback.PARTIAL
        }
        // Missing primary preferences are not a fresh install when a checkpoint still exists. Keep the
        // original, and a checkpoint that holds anything else than what is shown, before initialization can replace them.
        unreadable = listOfNotNull(raw ?: checkpoint, checkpoint?.takeIf { raw != null && it != raw && (previous == null || recovered != previous) })
        // If this commit fails, save() includes preservation in the same atomic commit as new data.
        if (preserveUnreadable(recoveryPrefs.edit().putString(SHARING_RECOVERY, recoveryId)).commit()) unreadable = emptyList()
        return recovered ?: AppData()
    }

    /**
     * Makes the snapshot this start read the startup checkpoint, which avoids duplicating the full history on each typed
     * digit. When a full phone refuses it, no archive is removed and the next save tries again.
     */
    private fun keepCheckpoint() {
        val opened = storageLock.opened ?: return
        fun written() = recoveryPrefs.edit().putString("data_last_good", opened).apply { if (!storageLock.restored) remove(BEFORE_RESTORE) }.commit()
        if (written() || historyArchive.makeRoom(refused = false) && written()) storageLock.opened = null
    }

    /**
     * Cheap, read-only lookup of the in-progress workout for broadcast receivers and other short-lived
     * callers. Parses only the primary snapshot's metadata (falling back to the startup checkpoint's
     * when the primary is missing or unreadable). Never reads the workout history archive, refreshes
     * the checkpoint, preserves originals or flags recovery: [load] remains the only repairing path.
     * Returns null when no readable snapshot has an active workout.
     */
    fun loadActive(): Workout? = locked {
        val snapshots = listOfNotNull(primary(), recoveryPrefs.getString("data_last_good", null))
        // Android asks at every restart and change of the clock, nearly always between workouts.
        if (snapshots.none { "\"active\"" in it }) return@locked null
        for (raw in snapshots) {
            try { return@locked DataCodec.decodeActive(raw) } catch (_: Exception) { }
        }
        null
    }

    private fun preserveUnreadable(editor: SharedPreferences.Editor): SharedPreferences.Editor {
        if (unreadable.isEmpty()) return editor
        unreadable.forEach { raw -> editor.putString("recovery_raw_${StorageRecoverySnapshot.digest(raw.toByteArray(Charsets.UTF_8))}", raw) }
        return editor.putBoolean("recovery_pending", true)
            .putBoolean("recovery_restored_previous", fallback == Fallback.CHECKPOINT)
            .putBoolean("recovery_history_unavailable", fallback == Fallback.PARTIAL)
    }

    /**
     * Opt-in migration. The standalone snapshot remains authoritative until the verified commit.
     * What the phone could not write is not mistaken for a server that could not be reached.
     */
    internal fun connect(session: String, data: AppData) = locked {
        try { fillLedger(session, data) } catch (full: IOException) { throw PersistenceWriteException(full) }
    }

    private fun fillLedger(session: String, data: AppData) {
        keepCheckpoint()
        check(!hasRecoveryPayloads() && recovery() == null)
        val raw = historyArchive.encode(data)
        check(WorkoutHistoryArchive(context, preferencesName).decode(raw) == data)
        val migrating = authority == Authority.PREFERENCES
        val previous = if (migrating) prefs.getString("data", null) else null
        ledger.attach(raw, session, data.history, names(data))
        try {
            check(ledger.snapshot() == raw)
            if (migrating) {
                storageLock.opened = raw
                storageLock.restored = false
                keepCheckpoint()
                check(storageLock.opened == null) { "Could not keep a checkpoint" }
                commitOrUndo(prefs.edit().putBoolean("sync_storage_v1", true).remove("data")) { remove("sync_storage_v1").putString("data", previous) }
            }
        } catch (failure: Exception) {
            if (migrating) runCatching { ledger.detach() }
            throw failure
        }
        savedHistory = data.history
    }

    /**
     * Android keeps a change in memory even when the phone could not write it. Left there, a refused restore would be what
     * the next reader opens, and saves would go where a restart does not look.
     */
    private fun commitOrUndo(change: SharedPreferences.Editor, undo: SharedPreferences.Editor.() -> SharedPreferences.Editor) {
        if (change.commit()) return
        prefs.edit().undo().commit()
        throw IOException("Could not save workout data")
    }

    /** The ledger is filled before the switch to it is on disk. Until then it only repeats what the preferences hold. */
    internal fun connected(session: String): Boolean = locked { authority == Authority.LEDGER && ledger.connected(session) }

    internal fun pauseSync() = locked { if (authority == Authority.LEDGER) ledger.detach() }

    /** The next save replaces everything, and must not lean on a file that was damaged after it was read. */
    internal fun beforeRestore() = locked {
        historyArchive.forget()
        replacing = true
    }

    /** For the quiet moment after opening: the first change is then saved as quickly as the ones after it. */
    fun prepare(data: AppData) = locked { historyArchive.prepare(data) }

    fun save(data: AppData) = locked {
        keepCheckpoint()
        val restoring = replacing
        replacing = false
        val raw = try { commit(data, protect = true) } catch (failure: Exception) {
            // Nothing that is only there for safety stands in the way of saving.
            val full = failure is IOException || failure is SQLiteFullException || failure is SQLiteDiskIOException
            if (!full || !historyArchive.makeRoom(refused = true)) throw failure
            commit(data, protect = false)
        }
        if (restoring) {
            storageLock.restored = true
            recoveryPrefs.edit().putBoolean(BEFORE_RESTORE, true).commit()
        }
        savedHistory = data.history
        unreadable = emptyList()
        if (storageLock.opened == null) historyArchive.prune(raw, recoveryPrefs.getString("data_last_good", null), hasRecoveryPayloads())
    }

    private fun commit(data: AppData, protect: Boolean): String {
        val raw = historyArchive.encode(data, recoveryPrefs.getString("data_last_good", null), protect)
        if (authority == Authority.LEDGER) {
            if (unreadable.isNotEmpty() && !preserveUnreadable(recoveryPrefs.edit()).commit()) throw IOException("Could not keep the originals")
            val before = savedHistory ?: checkNotNull(decode(primary())).history
            ledger.save(raw, before, data) { names(data) }
        } else {
            val before = prefs.getString("data", null)
            commitOrUndo(preserveUnreadable(prefs.edit()).putString("data", raw)) { putString("data", before) }
        }
        return raw
    }

    fun recovery(): StorageRecovery? = locked {
        val pending = when {
            prefs.getBoolean("recovery_pending", false) -> prefs
            recoveryPrefs.getBoolean("recovery_pending", false) -> recoveryPrefs
            else -> return null
        }
        return StorageRecovery(
            pending.getBoolean("recovery_restored_previous", false), recoveryPayloads().size,
            pending.getBoolean("recovery_history_unavailable", false),
        )
    }

    private fun recoveryPayloads(): Map<String, String> = (recoveryPrefs.all + prefs.all).entries
        .filter { it.key.startsWith("recovery_raw_") && it.value is String }
        .associate { it.key.removePrefix("recovery_raw_") to it.value as String }.toSortedMap()

    /**
     * Archive the exact original strings; damaged/newer JSON must not be decoded and rewritten.
     * [attachments] adds further entries (stored photos). Returns the digests written, which the
     * caller passes to [completeRecoveryExport] once the destination has been durably closed.
     */
    fun exportRecovery(output: OutputStream, attachments: (ZipOutputStream) -> Unit = {}): Set<String> = locked {
        val originals = recoveryPayloads()
        check(originals.isNotEmpty()) { "No original storage payload is available" }
        ZipOutputStream(output).use { zip ->
            originals.forEach { (digest, raw) ->
                zip.putNextEntry(ZipEntry("original-$digest.json"))
                zip.write(raw.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            historyArchive.exportRecovery(zip)
            attachments(zip)
        }
        originals.keys
    }

    /** Acknowledgment hides the notice, while original payloads stay available for later export. */
    fun dismissRecovery(): Boolean = locked {
        val primary = prefs.edit().putBoolean("recovery_pending", false).commit()
        val archive = recoveryPrefs.edit().putBoolean("recovery_pending", false).commit()
        return primary && archive
    }

    /**
     * Retire the originals in a recovery export the user now holds. Call only after the exported
     * document was written and closed successfully. Originals preserved since that export stay.
     */
    fun completeRecoveryExport(digests: Set<String>): Boolean = locked { retire(digests) }

    /** The user explicitly discarded every preserved original. */
    fun discardRecovery(): Boolean = locked { retire(recoveryPayloads().keys) }

    /** Remove payloads, then resume the history pruning that preservation had paused. */
    private fun retire(digests: Set<String>): Boolean {
        keepCheckpoint()
        fun SharedPreferences.Editor.retired(): SharedPreferences.Editor {
            digests.forEach { remove("recovery_raw_$it") }
            return this
        }
        val primary = prefs.edit().retired().commit()
        val archive = recoveryPrefs.edit().retired().commit()
        if (!primary || !archive || hasRecoveryPayloads()) return primary && archive
        val cleared = listOf(prefs, recoveryPrefs).all {
            it.edit().remove("recovery_pending").remove("recovery_restored_previous")
                .remove("recovery_history_unavailable").commit()
        }
        val current = primary()
        if (unreadable.isEmpty() && current != null && storageLock.opened == null) {
            // A primary that cannot even name its archive keeps every archive until it is replaced.
            try { historyArchive.prune(current, recoveryPrefs.getString("data_last_good", null), false) } catch (_: Exception) { }
        }
        return cleared
    }

    internal fun sharingRecovery(): String? = sharingRecovery(context, preferencesName)

    internal fun restoredForSharing() {
        if (recoveryPrefs.contains(SHARING_RECOVERY)) recoveryPrefs.edit().putString(SHARING_RECOVERY, "").commit()
    }

    fun hasRecoveryPayloads(): Boolean = locked { recoveryPayloads().isNotEmpty() }

    /** Null means cleanup is unsafe: unreadable recovery data may reference any original. */
    internal fun recoveryPhotoReferences(): Set<String>? = locked {
        keepCheckpoint()
        // The checkpoint on disk is still an older one, and nobody knows its photos.
        if (storageLock.opened != null || unreadable.isNotEmpty() || hasRecoveryPayloads()) return@locked null
        try {
            val checkpoint = recoveryPrefs.getString("data_last_good", null)
                ?: return@locked emptySet()
            val document = JSONObject(checkpoint)
            DataCodec.requireSupportedVersion(document)
            // Only decode photo metadata, not a potentially multi-year workout history.
            ProgressPhotoCodec.decode(document).flatMap { it.photos.values }.toSet()
        } catch (_: Exception) {
            // Preserve originals rather than guessing what a damaged/newer checkpoint needs.
            null
        }
    }

    internal companion object {
        private const val SHARING_RECOVERY = "sharing_recovery"
        /** There while the checkpoint is what the phone held before a backup was restored. */
        private const val BEFORE_RESTORE = "checkpoint_before_restore"
        internal fun usesLedger(context: Context, name: String = "open_factor"): Boolean =
            context.getSharedPreferences(name, Context.MODE_PRIVATE).getBoolean("sync_storage_v1", false)

        internal fun sharingRecovery(context: Context, name: String = "open_factor"): String? =
            context.getSharedPreferences("${name}_recovery", Context.MODE_PRIVATE).getString(SHARING_RECOVERY, null)?.ifEmpty { null }

        /**
         * Android parses a preferences file on a thread of its own from the first mention of it. Mentioned as the process
         * starts, the saved data is there by the time the first page asks for it.
         */
        internal fun startReading(context: Context, name: String = "open_factor") {
            context.getSharedPreferences(name, Context.MODE_PRIVATE)
            context.getSharedPreferences("${name}_recovery", Context.MODE_PRIVATE)
        }

        /**
         * What stores of the same data have in common. [opened] was read at this start and is not the checkpoint yet.
         * [restored]: a backup has replaced it since.
         */
        private class Shared {
            var opened: String? = null
            var restored = false
        }

        // A reader must finish before another store can prune the archive it just referenced.
        private val storageLocks = java.util.concurrent.ConcurrentHashMap<String, Shared>()
    }
}
