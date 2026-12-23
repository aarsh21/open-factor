package org.openfactor.app

import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException

/** Where newer versions come from. Everything here blocks and throws [IOException]; nothing is sent but the request itself. */
internal interface UpdateSource {
    /** The newest version there is. */
    fun newest(): AppVersion
    fun update(version: AppVersion): AppUpdate
    /** The file from byte [from], and whether the other side really started there. */
    fun open(update: AppUpdate, from: Long, read: (InputStream, Boolean) -> Unit)
}

/** The project's own releases, read from the same addresses a browser would use: no account, no key, no limit on asking. */
internal object GitHubReleases : UpdateSource {
    private const val HOME = "https://github.com/aarsh21/open-factor/releases"
    private const val TEXT_LIMIT = 256 * 1024

    override fun newest(): AppVersion = connect("$HOME/latest/download/artifact.json", follow = false) { connection ->
        if (connection.responseCode !in 300..399) throw IOException("No release")
        AppUpdate.versionIn(connection.getHeaderField("Location").orEmpty()) ?: throw IOException("No version")
    }

    override fun update(version: AppVersion): AppUpdate {
        val update = AppUpdate.parse(version, text("$HOME/download/v$version/artifact.json")) ?: throw IOException("Unreadable release")
        // The words are nice to have; without them the update is still an update.
        val notes = try { ReleaseNotes.parse(text("$HOME/download/v$version/$NOTES_ASSET")) } catch (_: IOException) { emptyList() }
        return update.copy(notes = notes)
    }

    override fun open(update: AppUpdate, from: Long, read: (InputStream, Boolean) -> Unit) =
        connect("$HOME/download/v${update.version}/open-factor.apk", { if (from > 0) setRequestProperty("Range", "bytes=$from-") }) { connection ->
            if (connection.responseCode !in 200..299) throw IOException("No file")
            connection.inputStream.use { read(it, connection.responseCode == 206) }
        }

    private fun text(address: String) = connect(address) { connection ->
        if (connection.responseCode != 200) throw IOException("No answer")
        connection.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > TEXT_LIMIT) throw IOException("Too long")
            }
            out.toString("UTF-8")
        }
    }

    private fun <T> connect(address: String, prepare: HttpsURLConnection.() -> Unit = {}, follow: Boolean = true, block: (HttpsURLConnection) -> T): T {
        val connection = URL(address).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = follow
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("User-Agent", "app-updater/1.0")
            connection.prepare()
            return block(connection)
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (failure: RuntimeException) {
            throw IOException(failure)
        } finally {
            connection.disconnect()
        }
    }
}

internal const val NOTES_ASSET = "whats-new.json"
