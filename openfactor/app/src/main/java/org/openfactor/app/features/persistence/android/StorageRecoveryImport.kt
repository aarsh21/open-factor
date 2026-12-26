package org.openfactor.app

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

private val originalEntry = Regex("original-([0-9a-f]{64})\\.json")
private val historyEntry = Regex("history/([0-9a-f]{64})\\.json")
private val photoEntry = Regex("photos/([0-9a-f]{64})")
private const val MAX_ORIGINALS = 64

/** True for a ZIP local-file header; the stream is left at its original position. */
internal fun isZipArchive(input: BufferedInputStream): Boolean {
    input.mark(4)
    val header = ByteArray(4)
    var read = 0
    while (read < header.size) {
        val count = input.read(header, read, header.size - read)
        if (count < 0) break
        read += count
    }
    input.reset()
    return read == 4 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte() &&
        header[2] == 3.toByte() && header[3] == 4.toByte()
}

/**
 * Restore accepts the storage-recovery export: exact originals, their history archives and stored
 * photos. Photos and archives are staged in [staging]; the most recent complete original is
 * returned. [onDevice] reports photos still stored locally, which an export need not contain.
 */
internal fun readStorageRecoveryExport(
    input: InputStream,
    staging: File,
    onDevice: (String) -> Boolean,
    verifyPhoto: (ByteArray) -> Unit,
): BackupContents {
    val originals = mutableListOf<String>()
    val histories = mutableSetOf<String>()
    val photos = mutableSetOf<String>()
    var total = 0L
    var originalBytes = 0L
    val zip = ZipInputStream(input)
    fun copy(output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) return written
            written += count
            total += count
            require(written <= limit) { "Recovery export entry is too large" }
            require(total <= ProgressPhotoStore.MAX_BACKUP_BYTES) { "Recovery export exceeds 1 GiB" }
            output.write(buffer, 0, count)
        }
    }
    fun bytes(limit: Long): ByteArray = java.io.ByteArrayOutputStream().also { copy(it, limit) }.toByteArray()
    while (true) {
        val entry = zip.nextEntry ?: break
        val name = entry.name
        val original = originalEntry.matchEntire(name)
        val history = historyEntry.matchEntire(name)
        val photo = photoEntry.matchEntire(name)
        when {
            original != null -> {
                require(originals.size < MAX_ORIGINALS) { "Recovery export has too many originals" }
                val raw = bytes(ProgressPhotoStore.MAX_METADATA_BUDGET.toLong())
                originalBytes += raw.size
                require(originalBytes <= ProgressPhotoStore.MAX_METADATA_BUDGET) { "Recovery export originals are too large" }
                originals += raw.toString(Charsets.UTF_8)
            }
            history != null -> {
                val key = history.groupValues[1]
                require(histories.add(key)) { "Duplicate workout history archive" }
                File(staging, "history-$key").outputStream().use { copy(it, ProgressPhotoStore.MAX_BACKUP_BYTES) }
            }
            photo != null -> {
                val reference = photo.groupValues[1]
                require(photos.add(reference)) { "Duplicate photo asset" }
                val content = bytes(ProgressPhotoStore.MAX_PHOTO_BYTES.toLong())
                require(StorageRecoverySnapshot.digest(content) == reference) { "Photo checksum mismatch" }
                verifyPhoto(content)
                File(staging, reference).outputStream().use {
                    it.write(content)
                    it.fd.sync()
                }
            }
            else -> error("Not an Open Factor backup or storage recovery export")
        }
        zip.closeEntry()
    }
    require(originals.isNotEmpty()) { "Not an Open Factor backup or storage recovery export" }
    val (data, preferences) = StorageRecoverySnapshot.chooseWithPreferences(originals) { key ->
        File(staging, "history-$key").takeIf { it.isFile && key in histories }?.readBytes()
    }
    return BackupContents.whole(StorageRecoverySnapshot.withAvailablePhotos(data) { it in photos || onDevice(it) }, preferences)
}
