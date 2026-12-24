package org.openfactor.app

import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.ui.graphics.Brush
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import java.util.Locale

/**
 * One muted player plays the visible guide and loops its ordered camera playlist. Bundled or fully cached clips
 * autoplay; clips that would download autoplay only when [streaming] allows it on the current network, and
 * otherwise wait for a tap.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ExerciseMedia(
    e: Exercise,
    viewportHeight: Dp = Dp.Infinity,
    active: Boolean = true,
    streaming: VideoStreaming = VideoStreaming.DEFAULT,
) {
    var selected by rememberSaveable(e.id) { mutableIntStateOf(0) }
    // Autoplay starts refused: the policy verdict below grants it once sources and the network are known.
    var playback by rememberSaveable(e.id, stateSaver = listSaver<ExercisePlaybackState, Boolean>(
        save = { listOf(it.requested, it.pausedByUser, it.failed, it.startedByUser) },
        restore = { ExercisePlaybackState(requested = it[0], pausedByUser = it[1], failed = it[2], autoplay = false,
            startedByUser = it.getOrElse(3) { false }) },
    )) { mutableStateOf(ExercisePlaybackState(autoplay = false)) }
    val requested = playback.shouldLoad
    val playing = playback.shouldPlay
    var speed by rememberSaveable(e.id) { mutableFloatStateOf(1f) }
    var retry by remember(e.id) { mutableIntStateOf(0) }
    var position by rememberSaveable(e.id) { mutableLongStateOf(0L) }
    var playbackError by rememberSaveable(e.id) { mutableStateOf<String?>(null) }
    var player by remember(e.id) { mutableStateOf<ExoPlayer?>(null) }
    var frameReady by remember(e.id) { mutableStateOf(false) }
    var decoder by remember(e.id) { mutableStateOf(DecoderState.IDLE) }
    val buffering = decoder == DecoderState.BUFFERING
    val actuallyPlaying = decoder == DecoderState.PLAYING
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestActive by rememberUpdatedState(active)
    val latestPlaying by rememberUpdatedState(playing)
    val latestSpeed by rememberUpdatedState(speed)
    val cameras = maxOf(e.frames.size, e.clips.size, if (e.video != null) 1 else 0)
    val launch = LocalGuideLaunch.current
    var sources by remember(e, streaming) { mutableStateOf<GuideSources?>(null) }
    val videos = sources?.cameras.orEmpty()
    val hasVideo = videos.any { it.camera == selected }
    var resumes by remember(e.id) { mutableIntStateOf(0) }
    var autoplayAllowed by remember(e.id) { mutableStateOf<Boolean?>(null) }
    // Capture the generation used as the effect key. Registering a resumed lifecycle observer
    // can increment it before this coroutine starts; reading the mutable state here starts two players.
    val generation = resumes
    LaunchedEffect(e, streaming, generation, active) {
        autoplayAllowed = null
        if (generation == 0 || !active || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val resolved = launch?.sources(e, streaming) ?: resolveGuide(context, e, streaming)
        if (latestActive && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            sources = resolved
            autoplayAllowed = resolved.autoplay
            playback = playback.allowAutoplay(resolved.autoplay)
        }
    }
    LaunchedEffect(e.id, cameras) { if (selected >= cameras && cameras > 0) selected = 0 }
    fun stopPlayback() {
        player?.let { engine ->
            position = engine.currentPosition.coerceAtLeast(0)
            player = null
            engine.pause()
            engine.stop()
            engine.release()
            // A paused recomposer might never observe the intermediate unloaded state. A fresh
            // generation prevents a released engine from being reused on the next foreground.
            retry++
        }
        frameReady = false
        decoder = DecoderState.IDLE
        playback = playback.background()
    }
    DisposableEffect(lifecycle, e.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Nothing downloads on a stale verdict; a clip the lifter started keeps playing.
                resumes++
                playback = playback.allowAutoplay(false)
            }
            if (event == Lifecycle.Event.ON_RESUME && latestActive) playback = playback.foreground()
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                // Stop loading immediately, even when the recomposer is already being paused.
                stopPlayback()
            }
        }
        lifecycle.addObserver(observer)
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) playback = playback.foreground()
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(active) {
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) playback = playback.foreground()
        else stopPlayback()
    }
    LaunchedEffect(player, playing, speed) { player?.let {
        it.setPlaybackSpeed(speed)
        it.playWhenReady = playing && active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    } }
    if (cameras == 0) {
        EmptyContent("${e.equipment} exercise", "No demonstration is available for this exercise.")
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        playbackError?.let { error -> Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(error, Modifier.weight(1f), color = OF.muted)
            TextButton({ playbackError = null; retry++; playback = playback.play() }) { Text("Retry") }
        } }
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val portrait = e.frames.firstOrNull()?.startsWith("reference/") == true || e.clips.isNotEmpty()
            val ratio = if (portrait) 9f / 16f else 1f
            val height = minOf(maxWidth / ratio, viewportHeight)
            // Fill phone widths. On short or landscape windows cap the crop so feet and hands
            // remain in view, continuing the neutral studio backdrop behind the side controls.
            val frame = if (portrait) Modifier.width(minOf(maxWidth, height * .72f)).fillMaxHeight()
                else Modifier.fillMaxSize()
            val backdrop = if (portrait) Modifier.background(Brush.verticalGradient(
                listOf(Color(0xFFBCBCC7), Color(0xFFE0E1E6), Color(0xFFCED0D9)),
            )) else Modifier
            Box(Modifier.fillMaxWidth().height(height).clipToBounds().then(backdrop).semantics {
                stateDescription = when {
                    playbackError != null -> "Video unavailable"
                    actuallyPlaying && frameReady -> "Playing exercise video"
                    buffering || (actuallyPlaying && !frameReady) -> "Loading exercise video"
                    playback.pausedByUser -> "Exercise video paused"
                    hasVideo && playback.awaitingTap && autoplayAllowed == false -> "Exercise video ready to stream"
                    else -> "Exercise video preview"
                }
            }, contentAlignment = Alignment.Center) {
                val showingVideo = requested && hasVideo && playbackError == null && videos.isNotEmpty()
                if (showingVideo) {
                    val ready = checkNotNull(sources)
                    key(e.id, retry, ready) {
                        DisposableEffect(Unit) {
                            val early = if (selected == 0 && position == 0L) launch?.take(ready) else null
                            val engine = early ?: ready.newPlayer(context, selected, position)
                            val listener = object : Player.Listener {
                                override fun onRenderedFirstFrame() {
                                    if (player === engine) frameReady = true
                                }
                                override fun onEvents(playerNow: Player, events: Player.Events) {
                                    if (player !== engine || !latestActive || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
                                    decoder = engine.decoderState()
                                }
                                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                                    if (player !== engine) return
                                    item?.mediaId?.toIntOrNull()?.let { selected = it; position = 0 }
                                }
                                override fun onPlayerError(error: PlaybackException) {
                                    if (!latestActive || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || player !== engine) return
                                    position = engine.currentPosition.coerceAtLeast(0)
                                    playback = playback.fail()
                                    decoder = DecoderState.IDLE
                                    playbackError = exerciseVideoErrorMessage(error.errorCodeName)
                                }
                            }
                            player = engine
                            engine.addListener(listener)
                            engine.setPlaybackSpeed(latestSpeed)
                            decoder = engine.decoderState()
                            if (latestActive && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                engine.playWhenReady = latestPlaying
                                if (early == null) engine.prepare()
                            } else playback = playback.background()
                            onDispose {
                                if (player === engine) {
                                    position = engine.currentPosition.coerceAtLeast(0)
                                    frameReady = false
                                    engine.removeListener(listener)
                                    engine.release()
                                    player = null
                                    decoder = DecoderState.IDLE
                                }
                            }
                        }
                        AndroidView(
                            factory = { ctx -> PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                accessibilityDelegate = object : View.AccessibilityDelegate() {
                                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                                        super.onInitializeAccessibilityNodeInfo(host, info)
                                        val engine = this@apply.player ?: return
                                        info.contentDescription = String.format(Locale.US, "Exercise video, view %d: %.1f seconds of %.1f", engine.currentMediaItemIndex + 1,
                                            engine.currentPosition.coerceAtLeast(0) / 1000f, engine.duration.coerceAtLeast(0) / 1000f)
                                    }
                                }
                            } }, modifier = frame, update = { it.player = player }, onRelease = { it.player = null },
                        )
                    }
                }
                // SurfaceView punches through anything drawn underneath it. Keep the opaque
                // poster above it until the decoder delivers a frame, including on camera changes.
                if (!showingVideo || !frameReady) {
                    AsyncImage(
                        e.frames.getOrNull(selected)?.let { "file:///android_asset/$it" }, e.name,
                        frame.then(backdrop), contentScale = if (portrait) ContentScale.Crop else ContentScale.Fit,
                    )
                } else Box(frame.semantics { contentDescription = e.name })
                if (showingVideo) {
                    if (buffering) {
                        val delayed by produceState(false) { kotlinx.coroutines.delay(300); value = true }
                        if (delayed) CircularProgressIndicator(
                            Modifier.align(Alignment.BottomCenter).padding(16.dp).size(24.dp)
                                .semantics { contentDescription = "Loading exercise video" },
                            color = Color(0xFF28282C), strokeWidth = 2.dp,
                        )
                    }
                } else if (hasVideo && playbackError == null && (autoplayAllowed != null || !playback.awaitingTap)) {
                    // Until the policy verdict arrives nothing is offered, so an allowed clip never flashes a button.
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledIconButton({ playback = playback.play() }, Modifier.size(64.dp)) {
                            Icon(Icons.Rounded.PlayArrow, "Play exercise video", Modifier.size(32.dp))
                        }
                        if (playback.awaitingTap) Surface(color = Color(0xEB202020), contentColor = Color.White, shape = RoundedCornerShape(50)) {
                            Text(if (streaming == VideoStreaming.TAP_TO_PLAY) "Tap to stream video" else "Autoplay waits for Wi‑Fi · Tap to stream",
                                Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                if (videos.isNotEmpty()) GuideControls(
                    cameras, speed, playing, requested, playbackError == null,
                    setSpeed = { speed = it },
                    toggle = { playback = if (playing) playback.pause() else playback.play() },
                    replay = { position = 0; player?.seekTo(0); playback = playback.play() },
                )
                if (cameras > 1) Column(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).width(48.dp)
                        .heightIn(max = (minOf(height, viewportHeight) - 24.dp).coerceAtLeast(80.dp))
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(cameras) { camera ->
                        val interactions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        Box(
                            Modifier.size(48.dp, 80.dp).pressFeedback(interactions).clip(RoundedCornerShape(8.dp))
                                .border(if (selected == camera) 2.dp else 0.dp,
                                    if (selected == camera) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
                                .selectable(selected == camera, interactionSource = interactions,
                                    indication = androidx.compose.foundation.LocalIndication.current, role = Role.Tab, onClick = {
                                    if (selected != camera) {
                                        frameReady = false
                                        selected = camera; position = 0; playbackError = null
                                        val index = videos.indexOfFirst { it.camera == camera }
                                        playback = playback.selectCamera(index >= 0)
                                        if (index >= 0) player?.seekTo(index, 0)
                                    }
                                }).semantics {
                                    contentDescription = (if (e.clips.isEmpty() && e.frames.firstOrNull()?.startsWith("previews/") == true) "Preview " else "Camera view ") + (camera + 1)
                                }, contentAlignment = Alignment.Center,
                        ) {
                            val frame = e.frames.getOrNull(camera)
                            if (frame != null) {
                                AsyncImage("file:///android_asset/$frame", null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            } else {
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .65f)), contentAlignment = Alignment.Center) {
                                    Text((camera + 1).toString(), color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun exerciseVideoErrorMessage(codeName: String): String = when {
    codeName.contains("DECOD") -> "This device can’t play this video. Preview shown."
    codeName.contains("TIMEOUT") -> "Connection timed out. Try again."
    codeName.contains("NETWORK") -> "Couldn’t connect. Check your connection and retry."
    else -> "Video unavailable. Preview shown."
}

private enum class DecoderState { IDLE, BUFFERING, PLAYING }
private fun Player.decoderState() = when {
    isPlaying -> DecoderState.PLAYING
    playbackState == Player.STATE_BUFFERING -> DecoderState.BUFFERING
    else -> DecoderState.IDLE
}
