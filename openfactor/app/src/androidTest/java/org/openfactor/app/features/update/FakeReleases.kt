package org.openfactor.app

import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Semaphore

/** A release that exists only in this test. The file is as real to the app as any other, and is handed over a piece at a time. */
internal class FakeReleases(var version: String = "9.1.0", val pieces: Int = 4) : UpdateSource {
    val file = ByteArray(400_000) { (it * 31).toByte() }
    var offline = false
    var damaged = false
    @Volatile var looked = 0
    val startedAt = java.util.concurrent.CopyOnWriteArrayList<Long>()
    /** One permit lets one piece through. */
    val gate = Semaphore(0)
    var notes = listOf(
        Release(AppVersion(9, 1, 0), java.time.LocalDate.of(2026, 12, 24), listOf(Change("Rest days on the calendar", "Tap a day to mark it."), Change("Faster search", ""))),
        Release(AppVersion(9, 0, 0), java.time.LocalDate.of(2026, 12, 23), listOf(Change("Share a workout", "As a picture."))),
    )

    override fun newest(): AppVersion {
        looked++
        if (offline) throw IOException("offline")
        return AppVersion.parse(version)!!
    }

    override fun update(version: AppVersion): AppUpdate {
        val sum = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "sum").let { it.writeBytes(file); it.sha256().also { _ -> it.delete() } }
        return AppUpdate(version, file.size.toLong(), if (damaged) "0".repeat(64) else sum, notes)
    }

    override fun open(update: AppUpdate, from: Long, read: (InputStream, Boolean) -> Unit) {
        startedAt += from
        if (offline) throw IOException("offline")
        val rest = ByteArrayInputStream(file, from.toInt(), file.size - from.toInt())
        read(object : InputStream() {
            override fun read() = error("read in pieces")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (rest.available() == 0) return -1
                while (!gate.tryAcquire(50, java.util.concurrent.TimeUnit.MILLISECONDS)) if (Thread.interrupted()) throw IOException("stopped")
                return rest.read(b, off, minOf(len, file.size / pieces))
            }
        }, from > 0)
    }
}
