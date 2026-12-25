package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Holding an exercise lifts it off the strip; it follows the finger and the others make room. The order is only
 * shown while it is held and saved once, when it is put down. Distances run along the reading direction.
 */
@Stable
internal class StripReorder(private val list: LazyListState, private val scope: CoroutineScope) {
    /** The order on screen while something is held, and until the saved one has caught up with it. */
    var order by mutableStateOf<List<String>?>(null)
        private set
    /** In the hand, or on its way down. */
    var lifted by mutableStateOf<String?>(null)
        private set
    /** 0 on the strip, 1 in the hand. */
    val height = Animatable(0f)
    private var held by mutableStateOf(false)
    private var edge by mutableFloatStateOf(0f)
    private val landing = Animatable(0f)

    internal var saved: List<String> = emptyList()
    internal var motion = true
    internal var feel: Feel = Feel { }
    internal var onPlace: (String, Int) -> Boolean = { _, _ -> false }

    private fun slot(id: String?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    /** How far [id] is drawn from its place on the strip. Read while drawing, so a held exercise never recomposes. */
    fun shift(id: String?): Float = when {
        id == null || id != lifted -> 0f
        held -> slot(id)?.let { edge - it.offset } ?: 0f
        else -> landing.value
    }

    /** The middle of the lifted exercise, from the strip's reading start. */
    fun middle(): Float? = slot(lifted)?.let { it.offset + shift(lifted) + it.size / 2f - list.layoutInfo.viewportStartOffset }

    fun lift(id: String) {
        val start = slot(id) ?: return
        edge = start.offset + shift(id)
        order = saved
        lifted = id
        held = true
        feel.play(Touch.LIFTED)
        scope.launch { if (motion) height.animateTo(1f, tween(AppMotion.State, easing = AppMotion.EaseOut)) else height.snapTo(1f) }
    }

    fun drag(by: Float) {
        if (!held) return
        edge += by
        makeRoom()
    }

    private fun makeRoom() {
        val id = lifted ?: return
        val now = order ?: return
        val middle = edge + (slot(id)?.size ?: return) / 2f
        val under = list.layoutInfo.visibleItemsInfo.firstOrNull { middle >= it.offset && middle < it.offset + it.size } ?: return
        val from = now.indexOf(id)
        if (from < 0 || under.key == id || under.index !in now.indices) return
        // The list holds on to its first item by name: without this it would scroll away with it.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = now.moved(from, under.index)
        feel.play(Touch.KEY)
    }

    /** Which end of the strip it is held against: -1 the start, 1 the end, 0 neither. */
    private fun pastEnd(): Int {
        val item = (if (held) slot(lifted) else null) ?: return 0
        val view = list.layoutInfo
        return if (edge < view.viewportStartOffset && list.canScrollBackward) -1
        else if (edge + item.size > view.viewportEndOffset && list.canScrollForward) 1 else 0
    }

    /** Held against an end, it brings the rest of a long workout past. Runs frames only while there is more to bring. */
    internal suspend fun reachPastEnds(perSecond: Float) = snapshotFlow(::pastEnd).collectLatest { end ->
        if (end == 0) return@collectLatest
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            list.scrollBy(end * perSecond * ((now - last) / 1e9f))
            makeRoom()
            last = now
        }
    }

    fun drop() = settle(keep = true)

    /** Taken out of the hand, by a call or a gesture of Android's own: it goes back to where it was. */
    fun cancel() = settle(keep = false)

    private fun settle(keep: Boolean) {
        val id = lifted ?: return
        if (!held) return
        var from = shift(id)
        held = false
        val home = saved.indexOf(id)
        val index = order?.indexOf(id) ?: -1
        // Shown in its new place until the saved workout says the same, so it never blinks back.
        if (index < 0 || index == home || !keep || !onPlace(id, index)) {
            order = null
            if (index != home) list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == home }?.let { from = edge - it.offset }
        }
        // At once: a frame between letting go and settling would show it already in place.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            landing.snapTo(from)
            if (motion) {
                launch { height.animateTo(0f, tween(AppMotion.Step, easing = AppMotion.EaseOut)) }
                landing.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
            }
            if (held) return@launch
            height.snapTo(0f)
            landing.snapTo(0f)
            lifted = null
        }
    }

    /** The workout itself changed: what it says wins over anything in the hand. */
    internal fun caughtUp() {
        order = null
        if (!held) return
        held = false
        scope.launch { height.snapTo(0f); landing.snapTo(0f); lifted = null }
    }
}

@Composable
internal fun rememberStripReorder(list: LazyListState, workoutId: String, saved: List<String>, onPlace: (String, Int) -> Boolean): StripReorder {
    val scope = rememberCoroutineScope()
    val state = remember(workoutId) { StripReorder(list, scope) }
    val motion = LocalAppMotionEnabled.current
    val feel = LocalFeel.current
    SideEffect {
        state.saved = saved
        state.motion = motion
        state.feel = feel
        state.onPlace = onPlace
    }
    LaunchedEffect(state, saved) { state.caughtUp() }
    val speed = with(LocalDensity.current) { 260.dp.toPx() }
    LaunchedEffect(state, speed) { state.reachPastEnds(speed) }
    return state
}

/** Hold to lift, then drag. Inside the item's own tap, so a drag never scrolls the strip or selects. */
@Composable
internal fun Modifier.liftToReorder(state: StripReorder, id: String): Modifier {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return pointerInput(state, id, direction) {
        detectDragGesturesAfterLongPress(
            onDragStart = { state.lift(id) }, onDragEnd = state::drop, onDragCancel = state::cancel,
        ) { change, amount -> change.consume(); state.drag(amount.x * direction) }
    }
}

/** Follows the hand, a little closer to the eye than the strip. */
@Composable
internal fun Modifier.liftedOffStrip(state: StripReorder, id: String): Modifier {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return graphicsLayer {
        translationX = state.shift(id) * direction
        val up = if (state.lifted == id) state.height.value else 0f
        translationY = up * -4.dp.toPx()
        scaleX = 1f + .16f * up
        scaleY = scaleX
    }
}

/** A photo this small does not say which exercise it is, and the finger is on it: its name rides above. */
@Composable
internal fun LiftedName(state: StripReorder, title: (String) -> String) {
    val id = state.lifted ?: return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Text(
        title(id),
        Modifier.layout { measurable, constraints ->
            val margin = Gutter.roundToPx()
            val label = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = (constraints.maxWidth - margin * 2).coerceAtLeast(0)))
            layout(constraints.maxWidth, 0) {
                val middle = state.middle() ?: return@layout
                val from = (if (rtl) constraints.maxWidth - middle else middle) - label.width / 2f
                label.placeWithLayer(from.toInt().coerceIn(margin, (constraints.maxWidth - margin - label.width).coerceAtLeast(margin)), -label.height - 10.dp.roundToPx()) {
                    alpha = state.height.value
                }
            }
        }.clearAndSetSemantics { }.widthIn(max = 320.dp)
            .background(OF.palette.inverseSurface, OF.action).padding(horizontal = 14.dp, vertical = 8.dp),
        color = OF.palette.inverseContent, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}
