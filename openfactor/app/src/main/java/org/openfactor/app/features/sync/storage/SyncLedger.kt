package org.openfactor.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * The current archive pointer and its outbox share ONE SQLite commit. The large, immutable,
 * checksummed history files are still written first, just as for standalone installs. A crash
 * before commit can only orphan a new archive; the last committed pointer remains valid.
 * SQL NULL means no change. JSON "null" is an explicit deletion.
 */
internal class SyncLedger(context: Context, name: String) : SQLiteOpenHelper(context, "$name-sync.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE state (singleton INTEGER PRIMARY KEY CHECK(singleton=1), snapshot TEXT NOT NULL, session TEXT, cursor INTEGER NOT NULL DEFAULT 0, synced INTEGER)")
        db.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY NOT NULL, version INTEGER NOT NULL DEFAULT 0, dirty TEXT, flight TEXT, conflict TEXT, oversized INTEGER NOT NULL DEFAULT 0, cleared TEXT, whole TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion == 1) db.execSQL("ALTER TABLE records ADD COLUMN oversized INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE records ADD COLUMN cleared TEXT")
            // The body of a flight that had to leave something out for an older server.
            db.execSQL("ALTER TABLE records ADD COLUMN whole TEXT")
        }
    }

    private inline fun <T> transaction(action: SQLiteDatabase.() -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            db.action().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    fun snapshot(): String? = try {
        readableDatabase.compileStatement("SELECT snapshot FROM state").use { it.simpleQueryForString() }
    } catch (_: android.database.sqlite.SQLiteDoneException) {
        // Missing SQLite state on a migrated install must take the recoverable checkpoint path.
        null
    }

    private fun SQLiteDatabase.matches(session: String): Boolean =
        rawQuery("SELECT 1 FROM state WHERE session=?", arrayOf(session)).use { it.moveToFirst() }

    fun connected(session: String): Boolean = readableDatabase.matches(session)

    fun attach(raw: String, session: String, history: List<Workout>, names: Map<String, String>) = transaction {
        execSQL("DELETE FROM records")
        execSQL("INSERT OR REPLACE INTO state(singleton,snapshot,session) VALUES(1,?,?)", arrayOf(raw, session))
        queue(emptyList(), history, names)
    }

    fun detach() = transaction { clearSession() }

    private fun SQLiteDatabase.clearSession() {
        execSQL("UPDATE state SET session=NULL,cursor=0,synced=NULL")
        execSQL("DELETE FROM records")
    }

    private fun SQLiteDatabase.queue(before: List<Workout>, after: List<Workout>, names: Map<String, String>) {
        if (before === after) return
        val old = before.associateByTo(mutableMapOf()) { it.id }
        require(old.size == before.size && after.map { it.id }.toSet().size == after.size)
        fun enqueue(id: String, body: String, cleared: Set<SetKey> = emptySet()) {
            execSQL("INSERT OR IGNORE INTO records(id) VALUES(?)", arrayOf(id))
            execSQL("UPDATE records SET dirty=?,oversized=0,cleared=? WHERE id=?", arrayOf(body, cleared.stored(), id))
        }
        after.forEach { workout ->
            val previous = old.remove(workout.id)
            if (workout.finishedAt != null && previous != workout) {
                val payload = DataCodec.workoutDocument(workout)
                val entries = payload.getJSONArray("exercises")
                workout.exercises.forEachIndexed { i, entry ->
                    val name = entry.exerciseName ?: names[entry.exerciseId]
                    if (name != null) entries.getJSONObject(i).put("exerciseName", name)
                }
                val cleared = workout.withoutPartials() intersect (cleared(workout.id) + previous?.withPartials().orEmpty())
                payload.sayWherePartialsWereRemoved(cleared)
                enqueue(workout.id, payload.toString(), cleared)
            }
        }
        old.values.filter { it.finishedAt != null }.forEach { enqueue(it.id, "null") }
    }

    private fun SQLiteDatabase.cleared(id: String): Set<SetKey> = rawQuery("SELECT cleared FROM records WHERE id=?", arrayOf(id)).use { row ->
        if (!row.moveToFirst() || row.isNull(0)) emptySet() else JSONArray(row.getString(0)).let { keys ->
            (0 until keys.length()).mapTo(HashSet()) { at -> keys.getJSONArray(at).let { SetKey(it.getString(0), it.getString(1)) } }
        }
    }

    /** What is taken out now that the server's [body] is known too. What is waiting to go up is newer and has the last word. */
    private fun SQLiteDatabase.heard(id: String, body: String): Set<SetKey> {
        val known = clearedBy(body, cleared(id))
        return waiting(id)?.let { clearedBy(it, known) } ?: known
    }

    private fun SQLiteDatabase.waiting(id: String): String? =
        rawQuery("SELECT dirty FROM records WHERE id=?", arrayOf(id)).use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }

    // Only the synchronous commands writer consuming this page sees the download marker.
    private sealed interface Source {
        data class Remote(val page: SyncPage) : Source
        data object Restore : Source
    }

    // The saver may also flush a deferred local edit on another thread.
    private val installing = ThreadLocal<Source>()
    val applyingReplacement: Boolean get() = installing.get() != null

    fun install(page: SyncPage, commit: () -> Unit) = install(Source.Remote(page), commit)
    fun restore(commit: () -> Unit) = install(Source.Restore, commit)

    private fun install(source: Source, commit: () -> Unit) {
        check(installing.get() == null)
        installing.set(source)
        try { commit() } finally { installing.remove() }
    }

    fun save(raw: String, before: List<Workout>, data: AppData, names: () -> Map<String, String>) = transaction {
        val source = installing.get()
        if (source == Source.Restore) {
            // The restored snapshot must never enter the previous account's outbox.
            clearSession()
        } else if (source is Source.Remote) {
            val page = source.page
            check(matches(page.session))
            if (page.fromCursor != null) check(cursor(page.session) == page.fromCursor)
            page.changes.forEach { change ->
                execSQL("INSERT OR IGNORE INTO records(id) VALUES(?)", arrayOf(change.id))
                when (change.decision) {
                    Decision.ACCEPT -> execSQL("UPDATE records SET version=?,dirty=NULL,flight=NULL,conflict=NULL,oversized=0,cleared=? WHERE id=?",
                        arrayOf<Any?>(change.version, clearedBy(change.body, cleared(change.id)).stored(), change.id))
                    Decision.KEEP -> {
                        // The version without partial reps was chosen over the one with them, so it has to say that there are none.
                        waiting(change.id)?.let { mine -> execSQL("UPDATE records SET dirty=? WHERE id=?", arrayOf(sayingWhatIsNotThere(mine, change.body), change.id)) }
                        execSQL("UPDATE records SET version=?,conflict=NULL,cleared=? WHERE id=?",
                        arrayOf<Any?>(change.version, heard(change.id, change.body).stored(), change.id))
                    }
                    Decision.REVIEW -> execSQL("UPDATE records SET version=?,conflict=? WHERE id=?", arrayOf<Any>(change.version, change.body, change.id))
                }
            }
            if (page.cursor != null) execSQL("UPDATE state SET cursor=?", arrayOf(page.cursor))
        } else if (before !== data.history && rawQuery("SELECT 1 FROM state WHERE session IS NOT NULL", null).use { it.moveToFirst() }) {
            queue(before, data.history, names())
        }
        execSQL("INSERT OR IGNORE INTO state(singleton,snapshot) VALUES(1,?)", arrayOf(raw))
        execSQL("UPDATE state SET snapshot=?", arrayOf(raw))
    }

    /** Freeze the exact operation before putting bytes on the network; concurrent edits use dirty. */
    fun batch(session: String, partialReps: Boolean = true): JSONArray = transaction {
        check(matches(session))
        val result = JSONArray()
        var bytes = 0
        // Bound dirty bodies before loading them into a CursorWindow. Never discard an existing
        // flight on size alone: the server may have accepted it before a lost response.
        execSQL("UPDATE records SET oversized=1 WHERE flight IS NULL AND oversized=0 AND length(CAST(dirty AS BLOB)) > 262144")
        rawQuery("SELECT id,version,flight,CASE WHEN flight IS NULL THEN dirty END FROM records " +
            "WHERE conflict IS NULL AND oversized=0 AND (flight IS NOT NULL OR dirty IS NOT NULL) ORDER BY rowid LIMIT 16", null).use { rows ->
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                val operation = if (!rows.isNull(2)) JSONObject(rows.getString(2)) else {
                    val body = rows.getString(3)
                    JSONObject().put("opId", newId()).put("id", id).put("baseVersion", rows.getLong(1))
                        .put("workout", if (body == "null") JSONObject.NULL else JSONObject(body).also { workout ->
                            // A retry has to say the same thing, even when the server learned about partial reps in between.
                            if (!partialReps) workout.syncedSets().forEach { it.remove("partialReps") }
                        })
                }
                val encoded = operation.toString()
                bytes += encoded.toByteArray().size
                if (bytes > 900_000 && result.length() > 0) break
                if (rows.isNull(2)) execSQL("UPDATE records SET dirty=NULL,flight=?,whole=? WHERE id=?", arrayOf(encoded, rows.getString(3).takeIf { !partialReps && it != "null" }, id))
                result.put(operation)
            }
        }
        result
    }

    /** Only a definitive refusal of this single operation permits retiring its flight. */
    fun rejectedSize(session: String, operation: JSONObject) = transaction {
        check(matches(session))
        execSQL("UPDATE records SET oversized=(dirty IS NULL),dirty=coalesce(dirty,whole,?),flight=NULL,whole=NULL WHERE id=? AND flight=?",
            arrayOf(operation.get("workout").toString(), operation.getString("id"), operation.toString()))
    }

    fun uploadState(session: String): UploadState = when {
        !connected(session) -> UploadState.DETACHED
        readableDatabase.rawQuery("SELECT 1 FROM records WHERE conflict IS NULL AND oversized=0 AND (flight IS NOT NULL OR dirty IS NOT NULL) LIMIT 1", null)
            .use { it.moveToFirst() } -> UploadState.PENDING
        else -> UploadState.IDLE
    }

    fun oversized(): Boolean = readableDatabase.rawQuery("SELECT 1 FROM records WHERE oversized=1 LIMIT 1", null).use { it.moveToFirst() }

    fun acknowledge(session: String, batch: JSONArray, results: JSONArray) = transaction {
        check(matches(session) && batch.length() == results.length())
        repeat(batch.length()) { i ->
            val op = batch.getJSONObject(i)
            val result = results.getJSONObject(i)
            val id = op.getString("id")
            val version = result.getLong("version")
            check(op.getString("opId") == result.getString("opId") && version > 0)
            // A retried response can arrive after a newer edit has already taken flight.
            // Validate ownership before either accepting the upload or creating a conflict.
            // What is compared is all of it, not only what an older server was told.
            val attempted = rawQuery("SELECT whole FROM records WHERE id=? AND flight=?", arrayOf(id, op.toString()))
                .use { if (!it.moveToFirst()) return@repeat else it.getString(0) } ?: op.get("workout").toString()
            when (result.getString("status")) {
                "ok" -> execSQL("UPDATE records SET version=?,flight=NULL,whole=NULL WHERE id=?", arrayOf(version, id))
                "conflict" -> {
                    val remote = result.get("workout").toString()
                    val sent = decodeSyncedWorkout(attempted, id)
                    if (decodeSyncedWorkout(remote, id) == sent) {
                        execSQL("UPDATE records SET version=?,flight=NULL,whole=NULL,cleared=? WHERE id=?", arrayOf<Any?>(version, heard(id, remote).stored(), id))
                    } else if (decodeSyncedWorkout(remote, id, sent) == sent) {
                        // It only lacks partial reps that its sender did not know of. They go up on top of it.
                        execSQL("UPDATE records SET version=?,flight=NULL,dirty=coalesce(dirty,?),whole=NULL WHERE id=?", arrayOf<Any>(version, attempted, id))
                    } else {
                        execSQL("UPDATE records SET version=?,flight=NULL,dirty=coalesce(dirty,?),whole=NULL,conflict=? WHERE id=?", arrayOf<Any>(version, attempted, remote, id))
                    }
                }
                else -> error("Unrecognized sync result")
            }
        }
    }

    /** Nothing to install for our own echoed uploads. Do not rewrite the snapshot on these pages. */
    fun advanceUnchanged(page: SyncPage) = transaction {
        check(page.changes.isEmpty() && matches(page.session))
        check(page.fromCursor == cursor(page.session))
        execSQL("UPDATE state SET cursor=?", arrayOf(checkNotNull(page.cursor)))
    }

    fun cursor(session: String): Long = readableDatabase.rawQuery("SELECT cursor FROM state WHERE session=?", arrayOf(session)).use {
        check(it.moveToFirst()); it.getLong(0)
    }

    fun lastSync(): Long? = readableDatabase.rawQuery("SELECT synced FROM state", null).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }

    fun markSynced(session: String) = writableDatabase.execSQL("UPDATE state SET synced=? WHERE session=?", arrayOf<Any>(System.currentTimeMillis(), session))

    fun pending(): Int = readableDatabase.compileStatement("SELECT count(*) FROM records WHERE dirty IS NOT NULL OR flight IS NOT NULL").use { it.simpleQueryForLong().toInt() }

    fun conflicts(): List<SyncConflict> = readableDatabase.rawQuery("SELECT id,dirty,conflict FROM records WHERE conflict IS NOT NULL ORDER BY rowid LIMIT 32", null).use {
        buildList {
            while (it.moveToNext()) {
                val id = it.getString(0)
                add(SyncConflict(id, decodeSyncedWorkout(it.getString(1), id), decodeSyncedWorkout(it.getString(2), id)))
            }
        }
    }

    fun resolve(session: String, conflict: SyncConflict, keep: Boolean): SyncPage {
        val id = conflict.id
        val change = readableDatabase.rawQuery("SELECT version,dirty,conflict FROM records WHERE id=? AND conflict IS NOT NULL", arrayOf(id)).use {
            check(it.moveToFirst() && decodeSyncedWorkout(it.getString(1), id) == conflict.local && decodeSyncedWorkout(it.getString(2), id) == conflict.remote)
            RecordChange(id, it.getLong(0), it.getString(2), if (keep) Decision.KEEP else Decision.ACCEPT)
        }
        return SyncPage(session, listOf(change), null)
    }

    fun page(session: String, json: JSONObject, requested: Long = cursor(session)): SyncPage {
        val rows = json.getJSONArray("changes")
        val cursor = json.getLong("cursor")
        val previous = cursor(session)
        check(previous == requested)
        require(cursor >= previous && (rows.length() == 0 || cursor > previous))
        val changes = buildList {
            repeat(rows.length()) { i ->
                val change = rows.getJSONObject(i)
                val id = change.getString("id")
                val version = change.getLong("version")
                val body = change.get("workout").toString()
                require(version > 0)
                readableDatabase.rawQuery("SELECT version,dirty,flight FROM records WHERE id=?", arrayOf(id)).use { old ->
                    val exists = old.moveToFirst()
                    if (exists && version <= old.getLong(0)) return@use
                    check(!exists || old.isNull(2))
                    val localDirty = exists && !old.isNull(1)
                    val local = if (localDirty) decodeSyncedWorkout(old.getString(1), id) else null
                    add(RecordChange(id, version, body, when {
                        !localDirty || local == decodeSyncedWorkout(body, id) -> Decision.ACCEPT
                        // Its sender did not know of the partial reps here, which still have to go up.
                        local == decodeSyncedWorkout(body, id, local) -> Decision.KEEP
                        else -> Decision.REVIEW
                    }))
                }
            }
        }
        return SyncPage(session, changes, cursor, previous)
    }
}

internal enum class Decision { ACCEPT, KEEP, REVIEW }
internal data class RecordChange(val id: String, val version: Long, val body: String, val decision: Decision)
internal data class SyncPage(val session: String, val changes: List<RecordChange>, val cursor: Long?, val fromCursor: Long? = null) {
    fun merged(data: AppData): List<Workout> {
        val accepted = changes.filter { it.decision == Decision.ACCEPT }
        if (accepted.isEmpty()) return data.history
        val history = data.history.associateByTo(linkedMapOf()) { it.id }
        accepted.forEach {
            require(it.id != data.active?.id && it.id != data.pastWorkoutEdit?.original?.id)
            val workout = decodeSyncedWorkout(it.body, it.id, history[it.id])
            if (workout == null) history.remove(it.id) else history[it.id] = workout
        }
        return history.values.sortedByDescending { it.startedAt }
    }
}

/** With [known], what this phone has of the same workout, partial reps that the sender had never heard of are kept. */
internal fun decodeSyncedWorkout(body: String, id: String, known: Workout? = null): Workout? {
    if (body == "null") return null
    val workout = DataCodec.decodeHistory("[$body]").single().also { require(it.finishedAt != null && it.id == id) }
    // A set's id is its own only within its exercise.
    val partials = known?.exercises.orEmpty().associate { entry -> entry.id to entry.sets.filter { it.partialReps != null }.associateBy { it.id } }
    if (partials.values.all { it.isEmpty() }) return workout
    val silent = JSONObject(body).syncedEntries().associate { entry ->
        entry.getString("id") to entry.syncedSets().filterNot { it.has("partialReps") }.mapTo(HashSet()) { it.getString("id") }
    }
    return workout.copy(exercises = workout.exercises.map { entry ->
        entry.copy(sets = entry.sets.map { set ->
            // Other reps are another set: its partials went with the old count.
            partials[entry.id]?.get(set.id)?.takeIf { set.id in silent[entry.id].orEmpty() && it.reps == set.reps }?.let { set.copy(partialReps = it.partialReps) } ?: set
        })
    })
}

private fun JSONObject.syncedEntries(): List<JSONObject> = getJSONArray("exercises").let { entries -> List(entries.length(), entries::getJSONObject) }

/** Of a workout, or of one exercise in it. */
internal fun JSONObject.syncedSets(): List<JSONObject> =
    if (has("exercises")) syncedEntries().flatMap { it.syncedSets() } else getJSONArray("sets").let { sets -> List(sets.length(), sets::getJSONObject) }

/** A set's id is its own only within its exercise. */
internal data class SetKey(val entry: String, val set: String)

private fun Set<SetKey>.stored(): String? = if (isEmpty()) null else JSONArray(map { JSONArray().put(it.entry).put(it.set) }).toString()

private fun Workout.keys(which: (LoggedSet) -> Boolean): Set<SetKey> = exercises.flatMapTo(HashSet()) { entry -> entry.sets.filter(which).map { SetKey(entry.id, it.id) } }
private fun Workout.withPartials() = keys { it.partialReps != null }
private fun Workout.withoutPartials() = keys { it.partialReps == null }

/**
 * An empty field says that somebody took the partial reps out, and every phone does the same. A field that is left out says
 * nothing: this phone may only have seen the workout through an older server, and must not take out what it never knew of.
 */
private fun JSONObject.sayWherePartialsWereRemoved(cleared: Set<SetKey>) = syncedEntries().forEach { entry ->
    entry.syncedSets().forEach { if (SetKey(entry.getString("id"), it.getString("id")) in cleared) it.put("partialReps", JSONObject.NULL) }
}

/** What is known to be taken out once [body] has been accepted, by its sender or by anybody [before]. */
private fun clearedBy(body: String, before: Set<SetKey>): Set<SetKey> = if (body == "null") emptySet() else JSONObject(body).syncedEntries().flatMapTo(HashSet()) { entry ->
    entry.syncedSets().filter { it.isNull("partialReps") }.map { SetKey(entry.getString("id"), it.getString("id")) to it.has("partialReps") }
        .filter { (key, said) -> said || key in before }.map { it.first }
}

/** [mine] with an empty field for every set that [theirs] counts partial reps of and it says nothing about. */
private fun sayingWhatIsNotThere(mine: String, theirs: String): String {
    if (mine == "null" || theirs == "null") return mine
    fun JSONObject.sets() = syncedEntries().flatMap { entry -> entry.syncedSets().map { SetKey(entry.getString("id"), it.getString("id")) to it } }
    val counted = JSONObject(theirs).sets().filterNot { it.second.isNull("partialReps") }.mapTo(HashSet()) { it.first }
    return JSONObject(mine).also { body -> body.sets().forEach { (key, set) -> if (key in counted && !set.has("partialReps")) set.put("partialReps", JSONObject.NULL) } }.toString()
}

internal enum class UploadState { DETACHED, IDLE, PENDING }
