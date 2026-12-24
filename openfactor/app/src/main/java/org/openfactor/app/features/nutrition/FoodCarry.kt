package org.openfactor.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One food on its way from one meal to another. The page keeps it, so it stays in the hand while the list scrolls under it. */
@Stable
internal class FoodCarry {
    private sealed interface Motion {
        data object Idle : Motion
        data class Held(val item: FoodEntry, val over: Meal? = null) : Motion
        data class Settling(val item: FoodEntry) : Motion
    }

    private var motion by mutableStateOf<Motion>(Motion.Idle)
    val entry get() = when (val state = motion) {
        Motion.Idle -> null
        is Motion.Held -> state.item
        is Motion.Settling -> state.item
    }
    val over get() = (motion as? Motion.Held)?.over
    val held get() = motion is Motion.Held
    var finger by mutableStateOf(Offset.Zero)
        private set
    /** Where the row was picked up, and where the finger took hold of it. */
    var from by mutableStateOf(Rect.Zero)
        private set
    private var grip = Offset.Zero
    val rows = mutableStateMapOf<String, Rect>()
    val meals = mutableStateMapOf<Meal, Rect>()

    /** Mostly up and down: a list is a column, and a little give sideways says it is loose. */
    val place: Offset get() = Offset(from.left + (finger.x - grip.x) * .18f, from.top + finger.y - grip.y)

    fun under(at: Offset, entries: List<FoodEntry>): FoodEntry? = if (entry != null) null else entries.firstOrNull { rows[it.id]?.contains(at) == true }

    fun lift(at: Offset, entries: List<FoodEntry>): Boolean {
        val taken = under(at, entries) ?: return false
        from = rows.getValue(taken.id); grip = at; finger = at
        motion = Motion.Held(taken)
        return true
    }

    /** True when it came over another meal. */
    fun move(by: Offset): Boolean { if (!held) return false; finger += by; return look() }

    fun look(): Boolean {
        val taken = entry?.takeIf { held } ?: return false
        // The empty space under the last meal is still that meal.
        val under = meals.entries.filter { it.value.top <= finger.y }.maxByOrNull { it.value.top }?.key
        val next = under.takeIf { it != taken.meal }
        return (next != over).also { motion = Motion.Held(taken, next) } && next != null
    }

    fun release(): Meal? {
        val held = motion as? Motion.Held ?: return null
        motion = Motion.Settling(held.item)
        return held.over
    }

    fun settled() { if (motion is Motion.Settling) motion = Motion.Idle }
}

/** Holds the page's list. Press a food until it lifts, and take it to the meal it belongs to. */
@Composable
internal fun FoodCarrier(carry: FoodCarry, day: NutritionDay, list: LazyListState, onMove: (FoodEntry, Meal) -> Boolean, content: @Composable () -> Unit) {
    val feel = LocalFeel.current
    val motion = LocalAppMotionEnabled.current
    val scope = rememberCoroutineScope()
    val entries by rememberUpdatedState(day.entries)
    val move by rememberUpdatedState(onMove)
    var page by remember { mutableStateOf(Rect.Zero) }
    val flight = remember { Animatable(0f) }
    var let by remember { mutableStateOf(Offset.Zero) }
    fun drop(kept: Boolean) {
        val entry = carry.entry?.takeIf { carry.held } ?: return
        let = carry.place
        val meal = carry.release()
        val old = carry.rows[entry.id]
        val moved = kept && meal != null && move(entry, meal)
        scope.launch {
            flight.snapTo(0f)
            // Its new row is laid out a frame or two later, and may be out of sight.
            if (moved) withTimeoutOrNull(250) { snapshotFlow { carry.rows[entry.id] }.first { it != null && it != old } }
            if (motion) flight.animateTo(1f, spring(dampingRatio = .86f, stiffness = 420f))
            carry.settled()
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { page = it.boundsInRoot() }.pointerInput(carry) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Anywhere but on a food this is not a gesture of ours, however long it is held: the page scrolls as ever.
            if (carry.under(down.position + page.topLeft, entries) == null) return@awaitEachGesture
            val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (!carry.lift(held.position + page.topLeft, entries)) return@awaitEachGesture
            feel.play(Touch.KEY)
            var landed = false
            try {
                landed = drag(held.id) { change ->
                    val by = change.positionChange()
                    change.consume()
                    if (carry.move(by)) feel.play(Touch.KEY)
                }
                if (landed) currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
            } finally { drop(landed) }
        }
    }) {
        content()
        val entry = carry.entry
        if (entry != null) {
            val up by animateFloatAsState(if (carry.held) 1f else 0f, if (motion) tween(AppMotion.State, easing = AppMotion.EaseOut) else snap(), label = "lifted")
            Box(Modifier.zIndex(1f).offset {
                val at = if (carry.held) carry.place else {
                    val home = (carry.rows[entry.id] ?: carry.from).topLeft
                    Offset(let.x + (home.x - let.x) * flight.value, let.y + (home.y - let.y) * flight.value)
                }
                IntOffset((at.x - page.left).roundToInt(), (at.y - page.top).roundToInt())
            }.graphicsLayer { scaleX = 1f - .03f * up; scaleY = scaleX; shadowElevation = 10.dp.toPx() * up; shape = OF.field; clip = true }
                .background(lerp(OF.background, OF.elevated, up)).clearAndSetSemantics { }) { EntryLine(entry, to = carry.over) }
        }
    }
    val edge = with(LocalDensity.current) { 110.dp.toPx() }
    LaunchedEffect(carry.held) {
        // Near either end the list comes to meet the finger, faster the closer it gets.
        fun pull(): Float {
            val above = page.top + edge - carry.finger.y
            val below = carry.finger.y - (page.bottom - edge)
            return if (above > 0 && list.canScrollBackward) -above else if (below > 0 && list.canScrollForward) below else 0f
        }
        if (carry.held) snapshotFlow { pull() != 0f }.collectLatest { near ->
            while (near) { withFrameNanos { }; list.scrollBy(pull() / edge * 14f); if (carry.look()) feel.play(Touch.KEY) }
        }
    }
}

/** A row that can be picked up. Its place stays empty while it is in the hand; a screen reader gets the meals as actions. */
@Composable
internal fun Modifier.carried(carry: FoodCarry, entry: FoodEntry, onMove: (Meal) -> Unit): Modifier {
    DisposableEffect(entry.id, entry.meal) { onDispose { if (carry.entry?.id != entry.id) carry.rows.remove(entry.id) } }
    return onGloballyPositioned { carry.rows[entry.id] = Rect(it.positionInRoot(), it.size.toSize()) }
        .alpha(if (carry.entry?.id == entry.id) 0f else 1f)
        .semantics { customActions = Meal.entries.filter { it != entry.meal }.map { meal -> CustomAccessibilityAction("Move to ${meal.label.lowercase()}") { onMove(meal); true } } }
}

/** Where a food can be let go. */
@Composable
internal fun Modifier.receives(carry: FoodCarry, meal: Meal): Modifier {
    DisposableEffect(meal) { onDispose { carry.meals.remove(meal) } }
    return onGloballyPositioned { carry.meals[meal] = Rect(it.positionInRoot(), it.size.toSize()) }
}

/** The food plane floods the name of the meal that would take it. */
@Composable
internal fun FoodCarry.flood(meal: Meal): State<Color> = animateColorAsState(if (over == meal) OF.food else OF.food.copy(alpha = 0f),
    if (LocalAppMotionEnabled.current) tween(AppMotion.State, easing = AppMotion.EaseOut) else snap(), label = "takes it")
