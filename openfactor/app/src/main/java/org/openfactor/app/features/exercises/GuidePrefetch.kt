package org.openfactor.app

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val GUIDE_PREFIX_BYTES = 256 * 1024

/** Opt in only. Don't fetch a passing row, a hidden tab, an alternate angle or the entire list. */
@Composable
internal fun PrefetchVisibleGuides(list: LazyListState, exercises: List<Exercise>) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current.applicationContext
    LaunchedEffect(lifecycle, list, exercises) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val layout = list.layoutInfo
                if (list.isScrollInProgress) return@snapshotFlow Prefetch.Paused
                val rows = layout.visibleItemsInfo.mapNotNull { item ->
                    val visible = minOf(item.offset + item.size, layout.viewportEndOffset - layout.afterContentPadding) -
                        maxOf(item.offset, layout.viewportStartOffset)
                    exercises.getOrNull(item.index)?.takeIf { it.id == item.key && visible >= item.size / 2 }
                }.take(2)
                if (rows.isEmpty()) Prefetch.Paused else Prefetch.Candidates(rows)
            }.collectLatest { state ->
                if (state !is Prefetch.Candidates) return@collectLatest
                delay(280)
                coroutineScope {
                    state.rows.forEach { exercise -> launch(Dispatchers.IO) { warmGuide(context, exercise) } }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private suspend fun warmGuide(context: Context, exercise: Exercise) {
    try {
        val source = context.guideCamera(exercise, 0)?.takeUnless { it.bundled } ?: return
        val cache = ExerciseVideoCache.cache(context)
        if (cache.isCached(source.cacheKey, 0, 1)) return
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val network = manager.activeNetwork ?: return
        fun allowed() = manager.activeNetwork == network && ExerciseVideoCache.onUnmeteredNetwork(context)
        if (!allowed()) return
        // Bind this one request to the approved network. No redirects or cellular fallback.
        val connection = network.openConnection(URL(source.uri)) as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3_000
            connection.readTimeout = 3_000
            connection.setRequestProperty("User-Agent", "OpenFactor/${BuildConfig.VERSION_NAME}")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Range", "bytes=0-${GUIDE_PREFIX_BYTES - 1}")
            currentCoroutineContext().ensureActive()
            if (connection.responseCode != 206 || connection.contentLengthLong != GUIDE_PREFIX_BYTES.toLong()) return
            val range = connection.getHeaderField("Content-Range") ?: return
            val prefix = "bytes 0-${GUIDE_PREFIX_BYTES - 1}/"
            if (!range.startsWith(prefix)) return
            val total = range.removePrefix(prefix).toLongOrNull() ?: return
            if (total <= GUIDE_PREFIX_BYTES) return
            val bytes = ByteArray(GUIDE_PREFIX_BYTES)
            connection.inputStream.use { input ->
                var offset = 0
                while (offset < bytes.size) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(bytes, offset, minOf(32 * 1024, bytes.size - offset))
                    if (n < 1) throw IOException("Short video range")
                    offset += n
                    if (offset % (64 * 1024) == 0 && !allowed()) return
                }
            }
            currentCoroutineContext().ensureActive()
            if (allowed()) storeGuidePrefix(cache, source.cacheKey, bytes)
        } finally { connection.disconnect() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // A speculative miss must never interfere with normal streaming on tap.
    }
}

/** Acquire a hole only at commit time. Never hold playback up waiting for speculative IO. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun storeGuidePrefix(cache: SimpleCache, key: String, bytes: ByteArray) {
    require(bytes.size == GUIDE_PREFIX_BYTES)
    val length = bytes.size.toLong()
    val span = cache.startReadWriteNonBlocking(key, 0, length) ?: return
    if (span.isCached) return
    try {
        if (span.length < length) return
        val file = cache.startFile(key, 0, length)
        try {
            file.writeBytes(bytes)
            cache.commitFile(file, length)
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    } finally { cache.releaseHoleSpan(span) }
}

private sealed interface Prefetch {
    data object Paused : Prefetch
    data class Candidates(val rows: List<Exercise>) : Prefetch
}
