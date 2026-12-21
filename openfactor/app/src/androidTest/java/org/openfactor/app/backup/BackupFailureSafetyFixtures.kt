package org.openfactor.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDate
import org.junit.Assert.*

internal class BackupFailureFixture {
    val base = InstrumentationRegistry.getInstrumentation().targetContext
    val prefix = "backup-failure-test-${newId()}"
    val root = File(base.cacheDir, prefix).apply { check(mkdirs()) }
    val preferenceNames = mutableSetOf<String>()
    var failPrimaryCommit = false
    val context = object : ContextWrapper(base) {
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getNoBackupFilesDir() = File(root, "no-backup").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        // Notification sync is best-effort in production. Do not cancel a real user's
        // workout notification or alarm as a side effect of an isolated ViewModel restore.
        override fun getSystemService(name: String): Any? =
            if (name == Context.NOTIFICATION_SERVICE || name == Context.ALARM_SERVICE) null
            else super.getSystemService(name)
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val isolatedName = "$prefix-$name"
            synchronized(preferenceNames) { preferenceNames += isolatedName }
            val real = base.getSharedPreferences(isolatedName, mode)
            return object : SharedPreferences by real {
                override fun edit(): SharedPreferences.Editor {
                    val editor = real.edit()
                    return object : SharedPreferences.Editor by editor {
                        // Fluent calls must keep returning this wrapper, not the real editor.
                        override fun putString(key: String, value: String?): SharedPreferences.Editor {
                            editor.putString(key, value)
                            return this
                        }
                        override fun commit(): Boolean {
                            if (name == "open_factor" && failPrimaryCommit) {
                                throw IOException("Injected primary preference write failure")
                            }
                            return editor.commit()
                        }
                    }
                }
            }
        }
    }
    val application = object : Application() {
        init { attachBaseContext(context) }
        override fun getApplicationContext(): Context = this
    }
    val models = ViewModelStore()
    val vm = WorkoutViewModel(application).also { models.put("fixture", it) }
    val store get() = vm.photoStore
    val staging get() = File(context.noBackupFilesDir, "photo-restore")
    val photoDirectory get() = File(context.noBackupFilesDir, "progress-photos")

    fun close() {
        failPrimaryCommit = false
        models.clear()
        synchronized(preferenceNames) { preferenceNames.forEach { base.deleteSharedPreferences(it) } }
        root.deleteRecursively()
    }

    fun seed(): AppData {
        val references = listOf(Color.RED, Color.GREEN, Color.BLUE).map { store.attach(backupTestImage(it).inputStream()) }
        val first = ProgressPhotoRecord(
            id = "prior-photo", date = LocalDate.of(2026, 1, 2),
            photos = PhotoPosition.entries.zip(references).toMap(), notes = "Keep every original",
        )
        val prior = vm.data.value.copy(
            history = listOf(Workout(id = "prior-workout", name = "Keep history", startedAt = 1_700_000_000_000L,
                finishedAt = 1_700_000_060_000L, exercises = listOf(SessionExercise(id = "prior-entry", exerciseId = "bench",
                    sets = listOf(LoggedSet(id = "prior-set", weightKg = 42.5, reps = 7, completed = true)))))),
            routines = listOf(Routine(id = "prior-routine", name = "Keep template", exerciseIds = listOf("bench"))),
            favorites = setOf("bench"),
            preferences = vm.data.value.preferences.copy(displayName = "Keep settings · 日本語", pounds = true),
            progressPhotos = listOf(first, first.copy(id = "shared-photo", photos = mapOf(PhotoPosition.FRONT to references.first()))),
        )
        store.prepare(backup(prior).inputStream()).use(vm::restore)
        // Establish a startup checkpoint before taking the byte-for-byte rejection snapshot.
        assertEquals(prior, WorkoutStore(context).load())
        // Even an attachment not yet delivered to its editor must survive a rejected restore.
        store.attach(backupTestImage(Color.YELLOW).inputStream())
        return prior
    }

    fun backup(data: AppData = vm.data.value): ByteArray =
        ByteArrayOutputStream().also { store.export(data, it) }.toByteArray()

    fun preferences(): Map<String, Map<String, *>> = synchronized(preferenceNames) {
        preferenceNames.associateWith { base.getSharedPreferences(it, Context.MODE_PRIVATE).all.toMap() }
    }

    fun pictures(): Map<String, ByteArray> = photoDirectory.listFiles().orEmpty().associate { it.name to it.readBytes() }

    fun assertNoStages() {
        assertTrue("Restore staging directory must be empty", staging.listFiles().orEmpty().isEmpty())
    }

    fun rejected(input: InputStream, expected: Class<out Exception> = Exception::class.java): Exception {
        val before = vm.data.value
        val preferences = preferences()
        val originals = pictures()
        val failure = assertThrows(expected) {
            store.prepare(input).use(vm::restore)
        }
        assertEquals("Rejected restore published different data", before, vm.data.value)
        assertEquals("Rejected restore rewrote preferences/checkpoint", preferences, preferences())
        assertEquals("Rejected restore changed stored data", before, WorkoutStore(context).load())
        assertEquals("Rejected restore changed attachment inventory", originals.keys, pictures().keys)
        originals.forEach { (reference, bytes) -> assertArrayEquals("Changed original $reference", bytes, store.file(reference).readBytes()) }
        assertNoStages()
        return failure
    }

    fun rejected(text: String) = rejected(text.byteInputStream())
}

internal class FailingInput(private val bytes: ByteArray, private val failAt: Int) : InputStream() {
    private var position = 0
    var closed = false
    override fun read(): Int {
        if (position >= failAt) throw IOException("Injected provider read failure")
        return if (position == bytes.size) -1 else bytes[position++].toInt() and 0xff
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= failAt) throw IOException("Injected provider read failure")
        if (position == bytes.size) return -1
        val count = minOf(length, failAt - position, bytes.size - position)
        bytes.copyInto(buffer, offset, position, position + count)
        position += count
        return count
    }
    override fun close() { closed = true }
}

internal class FailingOutput(private val failAt: Int, private val failFlush: Boolean = false) : OutputStream() {
    private var written = 0
    var closed = false
    override fun write(value: Int) {
        if (written >= failAt) throw IOException("Injected provider write failure")
        written++
    }
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        if (length > failAt - written) throw IOException("Injected provider write failure")
        written += length
    }
    override fun flush() { if (failFlush) throw IOException("Injected provider flush failure") }
    override fun close() { closed = true }
}

/** Supplies the over-limit string incrementally, with no 28 MiB test byte array. */
internal class RepeatedStringInput(prefix: String, private val repeats: Int, suffix: String) : InputStream() {
    private val prefixBytes = prefix.toByteArray()
    private val suffixBytes = suffix.toByteArray()
    private var position = 0
    var closed = false
    override fun read(): Int {
        val index = position++
        return when {
            index < prefixBytes.size -> prefixBytes[index].toInt() and 0xff
            index < prefixBytes.size + repeats -> 'x'.code
            index < prefixBytes.size + repeats + suffixBytes.size -> suffixBytes[index - prefixBytes.size - repeats].toInt() and 0xff
            else -> -1
        }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var count = 0
        while (count < length) {
            val next = read()
            if (next < 0) return if (count == 0) -1 else count
            buffer[offset + count++] = next.toByte()
        }
        return count
    }
    override fun close() { closed = true }
}


internal fun withBackupFailureFixture(test: (BackupFailureFixture) -> Unit) {
    val fixture = BackupFailureFixture()
    try { test(fixture) } finally { fixture.close() }
}

internal fun backupTestImage(color: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(19, 23, Bitmap.Config.ARGB_8888)
    return try {
        bitmap.eraseColor(color)
        ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
    } finally {
        bitmap.recycle()
    }
}

internal fun backupHash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
