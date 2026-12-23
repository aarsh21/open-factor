package org.openfactor.app

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** "0.19.0": three numbers, compared as numbers. */
data class AppVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion) = compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)
    override fun toString() = "$major.$minor.$patch"

    companion object {
        fun parse(text: String): AppVersion? = Regex("""(\d{1,4})\.(\d{1,4})\.(\d{1,4})""").matchEntire(text.trim())?.destructured?.let { (a, b, c) -> AppVersion(a.toInt(), b.toInt(), c.toInt()) }
    }
}

/** One thing that is new, said in a few words, and what it means for the person using it. */
data class Change(val title: String, val text: String)

data class Release(val version: AppVersion, val date: LocalDate, val changes: List<Change>)

/** What the app says about its own versions. The list ships inside the app, and the newest one is read from the release itself. */
object ReleaseNotes {
    /** Newest first. A version that cannot be read is left out rather than losing the others. */
    fun parse(text: String): List<Release> {
        val list = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until minOf(list.length(), 50)).mapNotNull { at -> runCatching { list.getJSONObject(at).release() }.getOrNull() }.distinctBy { it.version }.sortedByDescending { it.version }
    }

    fun encode(notes: List<Release>): JSONArray = JSONArray(notes.map { release ->
        JSONObject().put("version", "${release.version}").put("date", "${release.date}")
            .put("changes", JSONArray(release.changes.map { JSONObject().put("title", it.title).put("text", it.text) }))
    })

    private fun JSONObject.release(): Release {
        val changes = getJSONArray("changes")
        return Release(requireNotNull(AppVersion.parse(getString("version"))), LocalDate.parse(getString("date")),
            (0 until minOf(changes.length(), 12)).map { changes.getJSONObject(it) }.map { Change(it.getString("title").take(60), it.optString("text").take(200)) })
    }
}

/** A version newer than this one, and the exact file it must be. */
data class AppUpdate(val version: AppVersion, val bytes: Long, val sha256: String, val notes: List<Release> = emptyList()) {
    fun encode(): String = JSONObject().put("version", "$version").put("bytes", bytes).put("sha256", sha256).put("notes", ReleaseNotes.encode(notes)).toString()

    companion object {
        /** What [encode] wrote, for a later start of the app. */
        fun decode(text: String): AppUpdate? = runCatching {
            val json = JSONObject(text)
            parse(requireNotNull(AppVersion.parse(json.getString("version"))), text)?.copy(notes = ReleaseNotes.parse(json.getJSONArray("notes").toString()))
        }.getOrNull()

        /** Above this it is not our app: a bad answer must not fill the phone. */
        const val MAX_BYTES = 300L * 1024 * 1024

        /** The version in the address the newest release sends us to, such as ".../releases/download/v0.19.0/artifact.json". */
        fun versionIn(address: String): AppVersion? = Regex("""/releases/download/v(\d+\.\d+\.\d+)/""").find(address)?.let { AppVersion.parse(it.groupValues[1]) }

        fun parse(version: AppVersion, artifact: String): AppUpdate? = runCatching {
            val json = JSONObject(artifact)
            AppUpdate(version, json.getLong("bytes"), json.getString("sha256").lowercase())
        }.getOrNull()?.takeIf { it.bytes in 1..MAX_BYTES && it.sha256.matches(Regex("[0-9a-f]{64}")) }
    }
}

/** "38 MB": the size as people know it from their phone's storage. */
fun Long.megabytes(): String = "${maxOf(1, (this + 500_000) / 1_000_000)} MB"
