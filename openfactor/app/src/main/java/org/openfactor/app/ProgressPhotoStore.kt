package org.openfactor.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.core.content.FileProvider
import java.io.*
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONObject

/** Original attachments stay private and never depend on a document provider's URI grant. */
class ProgressPhotoStore(private val context: Context) {
    private val directory = File(context.noBackupFilesDir, "progress-photos").apply { mkdirs() }
    private val staging = File(context.noBackupFilesDir, "photo-restore").apply { mkdirs() }
    private val readers = snapshotReaders.computeIfAbsent(directory.canonicalPath) { PhotoReadRetentions() }

    private val captures = File(context.cacheDir, "photo-captures").apply { mkdirs() }

    init {
        // A process that died mid-restore or mid-attach leaves staging behind; close() never ran.
        // Work in flight in this process is registered under the same lock, so it is never swept.
        synchronized(inFlight) {
            staging.listFiles()?.filter { it.absolutePath !in inFlight }?.forEach { it.deleteRecursively() }
            directory.listFiles()?.filter { it.isTemporaryImport() && it.absolutePath !in inFlight }?.forEach { it.delete() }
        }
    }

    /** Full-resolution camera output is private, temporary and separate from saved originals. */
    fun createCapture(): String {
        captures.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }
            ?.forEach { it.delete() }
        return File.createTempFile("capture-", ".jpg", captures).name
    }

    private fun captureFile(name: String): File {
        require(name.matches(Regex("capture-[A-Za-z0-9_-]+\\.jpg"))) { "Invalid camera attachment" }
        return File(captures, name)
    }

    fun captureUri(name: String): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", captureFile(name))

    /** Read without consuming: a recreated editor can retry an interrupted result handoff. */
    fun importCapture(name: String): String = captureFile(name).inputStream().use { attach(it) }

    fun attachCapture(name: String): String = try {
        importCapture(name)
    } finally {
        discardCapture(name)
    }

    fun discardCapture(name: String) {
        captureFile(name).delete()
    }

    fun file(reference: String): File {
        require(reference.matches(Regex("[a-f0-9]{64}"))) { "Invalid photo reference" }
        return File(directory, reference)
    }

    fun attach(uri: Uri): String =
        context.contentResolver.openInputStream(uri)?.use { attach(it) }
            ?: error("Could not open photo. Choose a file stored on this device.")

    fun attach(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_PHOTO_BYTES) {
                "Choose a photo smaller than 20 MiB"
            }
            output.write(buffer, 0, count)
        }
        val bytes = output.toByteArray()
        validateImage(bytes)
        val reference = digest(bytes)
        // Replace even an existing hash: reattaching the original must repair damaged stored bytes.
        val temporary = synchronized(inFlight) {
            File.createTempFile("import-", ".tmp", directory).also { inFlight += it.absolutePath }
        }
        try {
            temporary.outputStream().use {
                it.write(bytes)
                it.fd.sync()
            }
            // Storage trouble, not a bad picture: whoever asked can try again.
            synchronized(readers) {
                if (!temporary.renameTo(file(reference))) throw IOException("Could not store photo")
                readers.deferred.remove(reference) // A new draft may now own the same bytes.
            }
        } finally {
            temporary.delete()
            synchronized(inFlight) { inFlight -= temporary.absolutePath }
        }
        return reference
    }

    fun requireFiles(data: AppData) {
        require(data.photoReferences().all { file(it).isFile }) {
            "A photo is missing; reattach it before saving"
        }
    }

    /** Pin an immutable export's originals without holding the command monitor during provider I/O. */
    fun retainForExport(data: AppData): Closeable = retain(data.photoReferences())

    internal fun retain(references: Set<String>): Closeable {
        references.forEach { file(it) }
        val token = Any()
        synchronized(readers) { readers.references[token] = references }
        return Closeable { synchronized(readers) { readers.references.remove(token) } }
    }

    fun clean(retained: Set<String>) = synchronized(readers) {
        val pinned = readers.references.values.flatten().toSet()
        readers.deferred.clear()
        readers.deferred.addAll(pinned - retained)
        val live = retained + pinned
        directory.listFiles()?.filter { it.name !in live && !it.isTemporaryImport() }?.forEach { it.delete() }
        Unit
    }

    /** Never sweep a different, still unsaved attachment when a reader finishes. */
    internal fun cleanReleased(retained: Set<String>) = synchronized(readers) {
        val pinned = readers.references.values.flatten().toSet()
        readers.deferred.removeAll { reference ->
            reference in retained || (reference !in pinned && file(reference).delete())
        }
    }

    /**
     * Storage-recovery exports carry every stored original. Cleanup is paused while preserved
     * originals exist, so this is exactly the set any preserved snapshot may reference.
     */
    fun exportRecoveryPhotos(zip: java.util.zip.ZipOutputStream) {
        directory.listFiles()?.filter { it.isFile && it.name.matches(Regex("[a-f0-9]{64}")) }?.sortedBy { it.name }?.forEach {
            zip.putNextEntry(java.util.zip.ZipEntry("photos/${it.name}"))
            it.inputStream().use { input -> input.copyTo(zip) }
            zip.closeEntry()
        }
    }

    /** Stream one workout and one photo at a time; never duplicate the whole history as JSON trees. */
    fun export(data: AppData, output: OutputStream) {
        requireFiles(data)
        // Document providers may perform an expensive write for every call. Keep punctuation
        // and the platform Base64 encoder's small writes off the destination until buffered.
        val bounded = BoundedBackupOutput(BufferedOutputStream(output))
        // The writer sends every bracket and comma on its own, which took most of the time of a large backup.
        val writer = JsonWriter(BufferedWriter(OutputStreamWriter(bounded, Charsets.UTF_8)))
        val values = BackupMetadataWriter(writer)
        writer.beginObject()
        val metadata = DataCodec.document(data.copy(history = emptyList(), nutrition = NutritionLog()))
        metadata.keys().forEach { key ->
            when (key) {
                "history" -> values.records(key, data.history, json = DataCodec::workoutDocument)
                "nutrition" -> values.food(key, data.nutrition)
                else -> values.field(key, metadata.get(key))
            }
        }
        // Flush the unfinished root before streaming Base64 directly; output belongs to the caller.
        writer.flush()
        val references = data.photoReferences().sorted()
        if (references.isNotEmpty()) {
            bounded.write(",\"photoAssets\":{".toByteArray())
            references.forEachIndexed { index, reference ->
                if (index > 0) bounded.write(','.code)
                bounded.write("\"$reference\":\"".toByteArray())
                val nonClosing = object : FilterOutputStream(bounded) {
                    // API 26's FilterOutputStream.write(byte[]) otherwise loops byte-by-byte.
                    override fun write(bytes: ByteArray) = out.write(bytes, 0, bytes.size)
                    override fun write(bytes: ByteArray, offset: Int, length: Int) = out.write(bytes, offset, length)
                    override fun close() = flush()
                }
                val original = file(reference)
                require(original.length() in 1..MAX_PHOTO_BYTES.toLong()) { "Stored photo is too large or empty; reattach the original" }
                val checksum = MessageDigest.getInstance("SHA-256")
                Base64.getEncoder().wrap(nonClosing).use { encoded ->
                    java.security.DigestInputStream(original.inputStream(), checksum).use {
                        require(it.copyTo(encoded) <= MAX_PHOTO_BYTES) { "Stored photo is too large" }
                    }
                }
                require(checksum.digest().joinToString("") { "%02x".format(it) } == reference) {
                    "Stored photo is damaged; reattach the original before exporting"
                }
                bounded.write('"'.code)
            }
            bounded.write('}'.code)
        }
        bounded.write('}'.code)
        bounded.flush()
    }

    /**
     * Stages and verifies the entire backup before the caller can replace app data. Accepts a
     * complete JSON backup, one that holds only selected data, or a storage-recovery export (ZIP).
     */
    fun prepare(input: InputStream): PreparedPhotoBackup {
        val source = BufferedInputStream(input)
        val temporary = synchronized(inFlight) {
            File(staging, newId()).apply { check(mkdirs()) }.also { inFlight += it.absolutePath }
        }
        try {
            if (isZipArchive(source)) {
                val contents = readStorageRecoveryExport(source, temporary, { file(it).isFile }) { validateImage(it) }
                return PreparedPhotoBackup(contents.data, temporary, directory, contents)
            }
            val metadata = JSONObject()
            val assets = mutableSetOf<String>()
            var history: List<Workout>? = null
            var food: List<FoodEntry>? = null
            var selected: SelectedLists? = null
            val bounded = BoundedJsonText(InputStreamReader(source, Charsets.UTF_8.newDecoder()))
            JsonReader(bounded).use { reader ->
                val values = BackupMetadataReader(reader)
                reader.beginObject()
                val fields = mutableSetOf<String>()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    require(fields.add(key)) { "Duplicate backup field" }
                    if (key == "history") history = values.records(decode = DataCodec::decodeWorkout)
                    else if (key == "nutrition") values.food().let { (rest, entries) -> metadata.put(key, rest); food = entries }
                    else if (key == "data") selected = values.selected().also { metadata.put(key, it.rest) }
                    else if (key != "photoAssets") metadata.put(key, values.field(key))
                    else {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val reference = reader.nextName()
                            file(reference)
                            require(assets.add(reference)) { "Duplicate photo asset" }
                            val encoded = reader.nextString()
                            require(encoded.length <= ((MAX_PHOTO_BYTES + 2) / 3) * 4) {
                                "Photo is too large"
                            }
                            val bytes = Base64.getDecoder().decode(encoded)
                            require(bytes.size <= MAX_PHOTO_BYTES && digest(bytes) == reference) {
                                "Photo checksum mismatch"
                            }
                            validateImage(bytes)
                            File(temporary, reference).outputStream().use {
                                it.write(bytes)
                                it.fd.sync()
                            }
                        }
                        reader.endObject()
                    }
                }
                reader.endObject()
                require(reader.peek() == JsonToken.END_DOCUMENT) { "Unexpected data after backup" }
            }
            if (BackupContents.isSelected(metadata)) {
                val contents = BackupContents.selected(metadata, selected?.workouts, selected?.food, selected?.names)
                require(assets.isEmpty()) { "Backup photo attachments are missing or unreferenced" }
                return PreparedPhotoBackup(contents.data, temporary, directory, contents)
            }
            // Storage's own snapshot keeps these lists elsewhere; read as a backup it would lose them.
            require(!metadata.has("storageHistory") && !metadata.has("storageFood")) { "Internal storage snapshot is not a restore backup" }
            val data = DataCodec.decode(metadata, history, food)
            require(assets == data.photoReferences()) {
                "Backup photo attachments are missing or unreferenced"
            }
            return PreparedPhotoBackup(data, temporary, directory, BackupContents.whole(data, metadata.optJSONObject("preferences") ?: JSONObject()))
        } catch (error: Throwable) {
            temporary.deleteRecursively()
            synchronized(inFlight) { inFlight -= temporary.absolutePath }
            throw error
        } finally {
            // Preparation owns its input on every path, including a failed format sniff and the ZIP reader.
            runCatching { source.close() }
        }
    }

    companion object {
        private val snapshotReaders = java.util.concurrent.ConcurrentHashMap<String, PhotoReadRetentions>()
        const val MAX_PHOTO_BYTES = 20 * 1024 * 1024
        const val MAX_BACKUP_BYTES = 1024L * 1024 * 1024
        // Includes per-node overhead, not just JSON bytes: multi-year set histories need headroom.
        internal const val MAX_METADATA_BUDGET = 64 * 1024 * 1024

        private fun digest(bytes: ByteArray) =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }

        private fun validateImage(bytes: ByteArray) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(
                bounds.outWidth > 0 &&
                    bounds.outHeight > 0 &&
                    bounds.outWidth.toLong() * bounds.outHeight <= 100_000_000
            ) {
                "Choose a valid photo up to 100 megapixels"
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
            val bitmap =
                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            require(bitmap != null) { "Could not decode photo" }
            bitmap.recycle()
        }
    }
}
