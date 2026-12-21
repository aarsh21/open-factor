package org.openfactor.app

import android.content.Context
import android.os.Handler
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.*

internal data class CameraVideo(val camera: Int, val location: ExerciseVideoLocation)
internal class GuideSources(val cameras: List<CameraVideo>, val factory: DataSource.Factory?, val autoplay: Boolean)

internal fun Context.guideCamera(exercise: Exercise, camera: Int): ExerciseVideoLocation? {
    val path = exercise.clips.getOrNull(camera) ?: exercise.video.takeIf { camera == 0 }
    val ref = ExerciseVideoReference.parse(path)?.takeIf { it.exerciseId == exercise.id } ?: return null
    val bundled = runCatching { assets.open(ref.assetPath).use { } }.isSuccess
    return exerciseVideoLocation(ref, bundled, BuildConfig.EXERCISE_MEDIA_BASE_URL)
}

/** One worker round trip for path resolution, network policy and opening the disk cache. */
@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun resolveGuide(context: Context, exercise: Exercise, policy: VideoStreaming) = withContext(Dispatchers.IO) {
    val cameras = (0 until maxOf(exercise.clips.size, 1)).mapNotNull { camera ->
        context.guideCamera(exercise, camera)?.let { CameraVideo(camera, it) }
    }
    val source = cameras.firstOrNull { !it.location.bundled } ?: cameras.firstOrNull()
    val factory = source?.let { ExerciseVideoCache.dataSourceFactory(context, it.location) }
    val network = (policy == VideoStreaming.UNMETERED_ONLY || policy == VideoStreaming.FAST_UNMETERED) &&
        ExerciseVideoCache.onUnmeteredNetwork(context)
    val allowed = exerciseVideoAutoplayAllowed(policy, false, network) ||
        cameras.all { ExerciseVideoCache.isAvailableOffline(context, it.location) }
    GuideSources(cameras, factory, allowed)
}

/** Buffer the MP4 during navigation, but only decode to the real view. Some HEVC devices
 * keep rendering to a placeholder surface after a swap, leaving a black first angle. */
@androidx.annotation.OptIn(UnstableApi::class)
private class GuideRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>,
    ) {
        val options = MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(true)
            .setEventHandler(eventHandler).setEventListener(eventListener)
        out.add(object : MediaCodecVideoRenderer(options) {
            override fun shouldUseDetachedSurface(codecInfo: MediaCodecInfo) = false
            override fun shouldUsePlaceholderSurface(codecInfo: MediaCodecInfo) = false
        })
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun GuideSources.newPlayer(context: Context, selected: Int, position: Long): ExoPlayer {
    val engine = ExoPlayer.Builder(context, GuideRenderers(context))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 30_000, 200, 1_000).build())
        .setMediaSourceFactory(DefaultMediaSourceFactory(checkNotNull(factory))).build()
    engine.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
    engine.volume = 0f
    engine.setMediaItems(cameras.map { camera ->
        MediaItem.Builder().setMediaId(camera.camera.toString()).setUri(camera.location.uri)
            .setCustomCacheKey(camera.location.cacheKey).build()
    }, cameras.indexOfFirst { it.camera == selected }.coerceAtLeast(0), position)
    return engine
}

/** Main-thread handoff. Only the tapped guide can prepare during navigation, never a speculative row. */
internal class GuideLaunch(private val context: Context, private val lifecycle: Lifecycle, private val scope: CoroutineScope) {
    private class Ticket(val exercise: Exercise, val policy: VideoStreaming, val sources: Deferred<GuideSources>) {
        var resolved: GuideSources? = null
        var player: ExoPlayer? = null
        var job: Job? = null
    }
    private var pending: Ticket? = null

    fun clear() {
        val ticket = pending ?: return
        pending = null
        ticket.job?.cancel()
        ticket.player?.release()
    }

    fun start(exercise: Exercise, policy: VideoStreaming) {
        clear()
        if (policy == VideoStreaming.TAP_TO_PLAY || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (exercise.clips.isEmpty() && exercise.video == null) return
        val ticket = Ticket(exercise, policy, scope.async(Dispatchers.IO) { resolveGuide(context, exercise, policy) })
        pending = ticket
        ticket.job = scope.launch(Dispatchers.Main.immediate) {
            val sources = ticket.sources.await()
            if (pending !== ticket) return@launch
            ticket.resolved = sources
            if (sources.autoplay && sources.cameras.firstOrNull()?.camera == 0 && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                val engine = sources.newPlayer(context, 0, 0)
                ticket.player = engine
                engine.prepare() // muted and paused, no surface until the destination owns it
            }
            delay(3_000)
            if (pending === ticket) clear()
        }
    }

    suspend fun sources(exercise: Exercise, policy: VideoStreaming): GuideSources? = withContext(Dispatchers.Main.immediate) {
        val ticket = pending?.takeIf { it.exercise == exercise && it.policy == policy } ?: return@withContext null
        val sources = ticket.sources.await()
        sources.takeIf { pending === ticket }
    }

    fun take(sources: GuideSources): ExoPlayer? {
        val ticket = pending ?: return null
        if (ticket.resolved !== sources) return null
        if (ticket.player?.playerError != null) { clear(); return null }
        pending = null
        ticket.job?.cancel()
        return ticket.player
    }
}

internal val LocalGuideLaunch = staticCompositionLocalOf<GuideLaunch?> { null }

@Composable
internal fun rememberGuideLaunch(): GuideLaunch {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val launch = remember(context, lifecycle) { GuideLaunch(context, lifecycle, scope) }
    DisposableEffect(launch) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) launch.clear() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); launch.clear() }
    }
    return launch
}
