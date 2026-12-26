package org.openfactor.app

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.*
import org.json.JSONArray
import org.json.JSONObject

/** Absolute paths of this process's staging directories and import temporaries still in use. */
internal val inFlight = mutableSetOf<String>()

internal fun File.isTemporaryImport() = name.startsWith("import-") && name.endsWith(".tmp")

internal class PhotoReadRetentions {
    val references = mutableMapOf<Any, Set<String>>()
    // Files that the last cleanup would have deleted except for an Undo or export reader.
    val deferred = mutableSetOf<String>()
}

class PreparedPhotoBackup
internal constructor(val data: AppData, private val staging: File, private val destination: File, selected: BackupContents? = null) :
    Closeable {
    internal val contents: BackupContents by lazy { selected ?: BackupContents.whole(data) }
    private enum class Stage { PREPARED, INSTALLED, CLOSED }
    private var stage = Stage.PREPARED

    @Synchronized fun install() {
        check(stage != Stage.CLOSED) { "Backup preparation expired; select the file again" }
        if (stage == Stage.INSTALLED) return
        data.photoReferences().forEach { reference ->
            val source = File(staging, reference)
            val target = File(destination, reference)
            if (source.isFile) check(source.renameTo(target)) { "Could not restore photo" }
            else require(target.isFile) { "Backup preparation expired; select the file again" }
        }
        stage = Stage.INSTALLED
    }

    @Synchronized override fun close() {
        if (stage == Stage.CLOSED) return
        stage = Stage.CLOSED
        staging.deleteRecursively()
        synchronized(inFlight) { inFlight -= staging.absolutePath }
    }
}

internal class BoundedBackupOutput(output: OutputStream) : FilterOutputStream(output) {
    private var written = 0L
    override fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)
    override fun write(value: Int) {
        require(written + 1 <= ProgressPhotoStore.MAX_BACKUP_BYTES) { "Backup exceeds the 1 GiB safety limit" }
        out.write(value)
        written++
    }
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        require(written + length <= ProgressPhotoStore.MAX_BACKUP_BYTES) { "Backup exceeds the 1 GiB safety limit" }
        out.write(bytes, offset, length)
        written += length
    }
}

/** What a record takes once it is read, as a share of the JSON it was read from. Only one record is JSON at a time. */
private const val RECORD_SHARE = 3

internal class BackupMetadataWriter(
    private val writer: JsonWriter,
    private val maxBudget: Int = ProgressPhotoStore.MAX_METADATA_BUDGET,
) {
    private var size = 64

    fun field(key: String, value: Any, depth: Int = 1) {
        size += key.length
        writer.name(key)
        value(value, depth)
    }

    /** The two lists that grow for years, written one record at a time. */
    fun <T> records(key: String, all: List<T>, depth: Int = 1, json: (T) -> JSONObject) {
        size += key.length
        node(depth)
        writer.name(key).beginArray()
        all.forEach { val before = size; value(json(it), depth + 1); size = before + (size - before) / RECORD_SHARE }
        writer.endArray()
    }

    fun food(key: String, log: NutritionLog) {
        size += key.length
        node(1)
        writer.name(key).beginObject()
        val rest = NutritionCodec.encode(log.copy(entries = emptyList()))
        rest.keys().forEach { name -> if (name == "entries") records(name, log.entries, 2, NutritionCodec::encodeEntry) else field(name, rest.get(name), 2) }
        writer.endObject()
    }

    private fun node(depth: Int) {
        require(depth < 64) { "Backup nesting is too deep" }
        size += 64
        require(size < maxBudget) { "Backup metadata is too large" }
    }

    private fun value(value: Any, depth: Int) {
        node(depth)
        when (value) {
            JSONObject.NULL -> writer.nullValue()
            is JSONObject -> {
                writer.beginObject()
                value.keys().forEach { field(it, value.get(it), depth + 1) }
                writer.endObject()
            }
            is JSONArray -> {
                writer.beginArray()
                repeat(value.length()) { value(value.get(it), depth + 1) }
                writer.endArray()
            }
            is String -> {
                size += value.length
                require(size < maxBudget) { "Backup metadata is too large" }
                writer.value(value)
            }
            is Number -> writer.value(value)
            is Boolean -> writer.value(value)
            else -> error("Invalid backup value")
        }
    }
}

internal class SelectedLists(val rest: JSONObject, val workouts: List<Workout>?, val food: List<FoodEntry>?, val names: Map<String, String>?)

internal class BackupMetadataReader(
    private val reader: JsonReader,
    private val maxBudget: Int = ProgressPhotoStore.MAX_METADATA_BUDGET,
) {
    private var size = 0

    fun field(key: String, depth: Int = 0): Any {
        size += key.length
        return value(depth)
    }

    /** A list of records, each decoded before the next is read, so years of them never stand in memory twice. */
    fun <T> records(depth: Int = 0, decode: (JSONObject) -> T): List<T> {
        val all = mutableListOf<T>()
        reader.beginArray()
        while (reader.hasNext()) {
            val before = size
            all += decode(value(depth + 1) as? JSONObject ?: throw IllegalArgumentException("Invalid backup record"))
            size = before + (size - before) / RECORD_SHARE
        }
        reader.endArray()
        return all
    }

    /** The food log without its entries, and those on their own. */
    fun food(): Pair<Any, List<FoodEntry>?> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) return value() to null
        var entries: List<FoodEntry>? = null
        val rest = JSONObject()
        val fields = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(fields.add(key)) { "Duplicate backup field" }
            if (key == "entries") entries = records(1, NutritionCodec::decodeEntry) else rest.put(key, field(key, 1))
        }
        reader.endObject()
        return rest to entries
    }

    /** The data of a selected file. Its lists that grow for years are read by the record, and are left empty in [SelectedLists.rest]. */
    fun selected(): SelectedLists {
        val rest = JSONObject()
        var workouts: List<Workout>? = null
        var food: List<FoodEntry>? = null
        var names: HashMap<String, String>? = null
        val fields = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(fields.add(key)) { "Duplicate backup field" }
            when (key) {
                ExportCategory.WORKOUT_LOG.key -> workouts = records(1, DataCodec::decodeWorkout)
                ExportCategory.FOOD_LOG.key -> food = records(1, ReadableFood::entry)
                ExportCategory.EXERCISES.key, ExportCategory.MUSCLE_GROUPS.key -> names(names ?: HashMap<String, String>().also { names = it })
                else -> { rest.put(key, field(key, 1)); continue }
            }
            rest.put(key, JSONArray())
        }
        reader.endObject()
        return SelectedLists(rest, workouts, food, names)
    }

    /** The same sets again, by exercise or by muscle. Only the names say something new, so only they are kept and counted. */
    private fun names(all: MutableMap<String, String>) {
        reader.beginArray()
        while (reader.hasNext()) {
            val before = size
            val (id, name) = BackupContents.named(value(2) as? JSONObject ?: throw IllegalArgumentException("Invalid backup record"))
            size = before + 1
            if (id != name && id !in all) { all[id] = name; size += 128 + id.length + name.length }
        }
        reader.endArray()
    }

    fun value(depth: Int = 0): Any {
        require(depth < 64) { "Backup nesting is too deep" }
        size += 64
        require(size < maxBudget) { "Backup metadata is too large" }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT ->
                JSONObject().apply {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(!has(key)) { "Duplicate backup field" }
                        put(key, field(key, depth + 1))
                    }
                    reader.endObject()
                }
            JsonToken.BEGIN_ARRAY ->
                JSONArray().apply {
                    reader.beginArray()
                    while (reader.hasNext()) put(value(depth + 1))
                    reader.endArray()
                }
            JsonToken.STRING ->
                reader.nextString().also {
                    size += it.length
                    require(size < maxBudget) { "Backup metadata is too large" }
                }
            JsonToken.NUMBER ->
                reader.nextString().let {
                    it.toLongOrNull() ?: it.toDouble().also { number -> require(number.isFinite()) }
                }
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> {
                reader.nextNull()
                JSONObject.NULL
            }
            else -> error("Invalid backup value")
        }
    }
}

/** Bounds untrusted JSON before JsonReader allocates an individual string. */
internal class BoundedJsonText(private val source: Reader) : Reader() {
    private var total = 0L
    private enum class Lexeme { OUTSIDE, STRING, ESCAPE }
    private var lexeme = Lexeme.OUTSIDE
    private var stringLength = 0
    private var tokenLength = 0

    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        val count = source.read(buffer, offset, length)
        if (count <= 0) return count
        total += count
        require(total <= ProgressPhotoStore.MAX_BACKUP_BYTES) { "Backup exceeds 1 GiB" }
        for (index in offset until offset + count) {
            val c = buffer[index]
            if (lexeme != Lexeme.OUTSIDE) {
                stringLength++
                require(stringLength <= 28 * 1024 * 1024) { "Backup string is too large" }
                lexeme = when {
                    lexeme == Lexeme.ESCAPE -> Lexeme.STRING
                    c == '\\' -> Lexeme.ESCAPE
                    c == '"' -> Lexeme.OUTSIDE
                    else -> Lexeme.STRING
                }
            } else if (c == '"') {
                lexeme = Lexeme.STRING
                stringLength = 0
                tokenLength = 0
            } else if (c.isWhitespace() || c in "{}[]:,") tokenLength = 0
            else {
                tokenLength++
                require(tokenLength <= 1024) { "Backup token is too large" }
            }
        }
        return count
    }

    override fun close() = source.close()
}
