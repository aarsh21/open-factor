package org.openfactor.app

import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Said to the person as it stands. */
internal enum class UpdateProblem(val says: String) {
    OFFLINE("Couldn’t connect"),
    FULL("Not enough space on this phone"),
    DAMAGED("The download was damaged"),
    REFUSED("This file isn’t a newer Open Factor"),
}

internal sealed interface UpdateState {
    val update: AppUpdate? get() = null

    data object Quiet : UpdateState
    data object Looking : UpdateState
    data object Newest : UpdateState
    data class Found(override val update: AppUpdate) : UpdateState
    data class Getting(override val update: AppUpdate, val bytes: Long) : UpdateState {
        val part: Float get() = (bytes.toFloat() / update.bytes).coerceIn(0f, 1f)
    }
    data class Ready(override val update: AppUpdate, val file: File) : UpdateState
    /** Without an [update] it was the looking that failed. */
    data class Stuck(override val update: AppUpdate?, val problem: UpdateProblem) : UpdateState
}

/**
 * Finds a newer version, fetches it when asked, and hands it to Android, which asks before it installs anything.
 * Copies of the app signed by someone else can't be replaced by ours, so there [possible] is false and nothing is ever asked of the network.
 */
internal class UpdateCenter(
    private val context: Context,
    private val scope: CoroutineScope,
    val installed: AppVersion = thisVersion,
    val possible: Boolean = InstalledApp(context).signedByUs(),
    private val source: UpdateSource = GitHubReleases,
    private val accepts: (File) -> Boolean = { InstalledApp(context).canBecome(it) },
    private val work: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val kept = context.getSharedPreferences("app-updates", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, "updates")
    private val current = MutableStateFlow<UpdateState>(
        // Known since an earlier start of the app: still waiting, without asking again.
        kept.getString(FOUND, null)?.takeIf { possible }?.let(AppUpdate::decode)?.takeIf { it.version > installed }?.let(UpdateState::Found) ?: UpdateState.Quiet)
    val state = current.asStateFlow()
    private sealed interface Operation {
        val job: Job
        class Check(override val job: Job) : Operation
        class Download(override val job: Job) : Operation
    }
    @Volatile private var operation: Operation? = null

    private val looksItself = MutableStateFlow(kept.getBoolean(LOOKS, true))
    /** Whether it looks by itself, once a day. Looking by hand always works. */
    val automatic = looksItself.asStateFlow()

    /** What changed since the last time someone read it. Empty on a new phone: there is nothing it could be newer than. */
    private val unread = MutableStateFlow(readUnread())
    val news = unread.asStateFlow()
    val cameFrom: AppVersion? = kept.getString(SEEN, null)?.let(AppVersion::parse)

    fun setAutomatic(on: Boolean) {
        kept.edit().putBoolean(LOOKS, on).apply()
        looksItself.value = on
    }

    /** What this version and the ones before it brought. */
    fun notes(): List<Release> = runCatching { context.assets.open(NOTES_ASSET).bufferedReader().use { ReleaseNotes.parse(it.readText()) } }.getOrDefault(emptyList())
        .filter { it.version <= installed }

    private fun readUnread(): List<Release> {
        val seen = kept.getString(SEEN, null)?.let(AppVersion::parse)
        if (seen == installed) return emptyList()
        // Before 0.19.0 nothing was noted down, so an app that was updated before this first run shows this version alone.
        val fresh = seen == null && (BuildConfig.DEBUG || InstalledApp(context).neverUpdated())
        val news = if (fresh) emptyList() else notes().filter { if (seen == null) it.version == installed else it.version > seen }
        if (news.isEmpty()) markRead()
        return news
    }

    private fun markRead() = kept.edit().putString(SEEN, installed.toString()).apply()

    fun newsRead() {
        markRead()
        unread.value = emptyList()
    }

    /** Called whenever the app comes to the front. */
    fun lookNowAndThen() {
        if (possible && automatic.value && current.value !is UpdateState.Getting && now() - kept.getLong(LOOKED, 0) !in 0 until LOOK_EVERY &&
            now() - kept.getLong(TRIED, 0) !in 0 until TRY_EVERY) look(quietly = true)
    }

    /** [quietly] says nothing when it fails: nobody asked. */
    fun look(quietly: Boolean = false) {
        val before = current.value
        if (!possible || operation?.job?.isActive == true) return
        if (!quietly && before.update == null) current.value = UpdateState.Looking
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val answer = try { withContext(work) { newest() } } catch (_: IOException) {
                coroutineContext.ensureActive()
                kept.edit().putLong(TRIED, now()).apply()
                if (before.update == null) current.value = if (quietly) before else UpdateState.Stuck(null, UpdateProblem.OFFLINE)
                return@launch
            }
            coroutineContext.ensureActive()
            // A file already waiting to be installed is not thrown away because the same version was seen again.
            if (answer == null) current.value = UpdateState.Newest
            else if (before !is UpdateState.Ready || before.update.version != answer.version) current.value = UpdateState.Found(answer)
        }
        operation = Operation.Check(job)
        job.start()
    }

    /** What is out right now, noted for later starts. Null when this is the newest. */
    private fun newest(): AppUpdate? {
        val newest = source.newest()
        val answer = if (newest <= installed) { folder.deleteRecursively(); null } else source.update(newest)
        kept.edit().putLong(LOOKED, now()).putString(FOUND, answer?.encode()).apply()
        return answer
    }

    /** True once per version and never twice within a few days, however often versions come out. */
    fun shouldAsk(update: AppUpdate): Boolean = kept.getString(ASKED, null) != update.version.toString() && now() - kept.getLong(ASKED_AT, 0) !in 0 until ASK_EVERY

    fun asked(update: AppUpdate) = kept.edit().putString(ASKED, update.version.toString()).putLong(ASKED_AT, now()).apply()

    fun fetch() {
        val update = current.value.update ?: return
        if (current.value is UpdateState.Getting || current.value is UpdateState.Ready) return
        val before = operation?.job
        // After a failure what was known may be the reason: a release can be withdrawn or replaced.
        val stale = current.value is UpdateState.Stuck
        current.value = UpdateState.Getting(update, File(folder, update.fileName).length().coerceAtMost(update.bytes))
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            // Two of them would write into the same file.
            before?.cancelAndJoin()
            val outcome = try {
                // What was known about it did not fit the file, so the next start asks again instead of trusting it.
                withContext(work) {
                    val wanted = if (stale) newest() else update
                    coroutineContext.ensureActive()
                    if (wanted == null) UpdateState.Newest else {
                        if (wanted != update) current.update { if (it is UpdateState.Getting) UpdateState.Getting(wanted, 0) else it }
                        download(wanted)
                    }
                }.also { if ((it as? UpdateState.Stuck)?.problem == UpdateProblem.DAMAGED) kept.edit().remove(FOUND).remove(LOOKED).apply() }
            } catch (_: IOException) {
                UpdateState.Stuck(current.value.update ?: update, if (folder.usableSpace < SPARE) UpdateProblem.FULL else UpdateProblem.OFFLINE)
            }
            coroutineContext.ensureActive()
            current.value = outcome
        }
        operation = Operation.Download(job)
        job.start()
    }

    /** What has arrived stays, so carrying on later starts where it stopped. */
    fun stop() {
        val getting = current.value as? UpdateState.Getting ?: return
        (operation as? Operation.Download)?.job?.cancel()
        current.value = UpdateState.Found(getting.update)
    }

    private suspend fun download(update: AppUpdate): UpdateState {
        val file = File(folder, update.fileName)
        folder.mkdirs()
        folder.listFiles()?.filter { it != file }?.forEach { it.delete() }
        if (file.length() > update.bytes) file.delete()
        if (file.length() < update.bytes) {
            if (folder.usableSpace < update.bytes - file.length() + SPARE) return UpdateState.Stuck(update, UpdateProblem.FULL)
            val context = coroutineContext
            source.open(update, file.length()) { input, resumed ->
                java.io.FileOutputStream(file, resumed).use { out ->
                    var have = if (resumed) file.length() else 0
                    var shown = have
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        context.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        context.ensureActive()
                        out.write(buffer, 0, read)
                        have += read
                        if (have > update.bytes) break
                        if (have - shown >= update.bytes / 200) {
                            shown = have
                            current.update { if (context[Job]?.isActive == true && it is UpdateState.Getting && it.update == update) UpdateState.Getting(update, have) else it }
                        }
                    }
                }
            }
            if (file.length() < update.bytes) throw IOException("The connection ended early")
        }
        if (file.sha256() != update.sha256) { file.delete(); return UpdateState.Stuck(update, UpdateProblem.DAMAGED) }
        if (!accepts(file)) { file.delete(); return UpdateState.Stuck(update, UpdateProblem.REFUSED) }
        return UpdateState.Ready(update, file)
    }

    /** Android takes it from here: it asks, installs, and offers to open the new version. Null when the file is gone and has to be fetched again. */
    fun installer(): Intent? {
        val ready = current.value as? UpdateState.Ready ?: return null
        if (ready.file.length() != ready.update.bytes) { current.value = UpdateState.Found(ready.update); return null }
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", ready.file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private val AppUpdate.fileName get() = "open-factor-$version.apk"

    companion object {
        /** Journeys swap in a release of their own; nothing else does. */
        @VisibleForTesting var stand: ((Context, CoroutineScope) -> UpdateCenter)? = null
        fun create(context: Context, scope: CoroutineScope) = stand?.invoke(context, scope) ?: UpdateCenter(context, scope)

        private const val LOOKS = "looks"
        private const val LOOKED = "looked"
        private const val TRIED = "tried"
        private const val FOUND = "found"
        private const val SEEN = "seen"
        private const val ASKED = "asked"
        private const val ASKED_AT = "asked-at"
        private const val DAY = 24 * 60 * 60_000L
        private const val LOOK_EVERY = 20 * 60 * 60_000L
        /** After a look that failed, so an outage is not met with a question every time the app opens. */
        private const val TRY_EVERY = 3 * 60 * 60_000L
        private const val ASK_EVERY = 3 * DAY
        private const val SPARE = 20_000_000L
    }
}

/** A build that installs beside the published app is called "0.19.0-verification", and is still 0.19.0. */
internal val thisVersion: AppVersion = requireNotNull(AppVersion.parse(BuildConfig.VERSION_NAME.substringBefore('-')))

internal fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) { val read = input.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
