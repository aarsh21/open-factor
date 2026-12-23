package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Where the welcome poster left its two planes, so setup can begin from the same picture. */
internal class PosterPlanes {
    var training: Rect? = null
    var food: Rect? = null
}

/** One arrangement of the planes. A new [key] is a move worth seeing; the same key is only a layout change. */
internal data class StageShape(val key: Any, val training: List<Rect>, val food: Rect, val share: Rect)

/** The food plane's upper edge as a line of weight over time: from [start] down or up to [end], level after [knee]. All are shares of the plane. */
internal data class Slope(val start: Float, val end: Float, val knee: Float) {
    fun at(x: Float) = if (x >= knee) end else start + (end - start) * x / knee
    companion object { val Flat = Slope(0f, 0f, .6f) }
}
private val SlopeVectors = TwoWayConverter<Slope, AnimationVector3D>({ AnimationVector3D(it.start, it.end, it.knee) }, { Slope(it.v1, it.v2, it.v3.coerceIn(.01f, 1f)) })

/**
 * The first run is one picture that keeps changing: the poster's training plane is seven strips lying side by side,
 * and they part into the days of a week, close into one plane again and end as the first logged set. Nothing here is
 * laid out; the strips are only drawn, behind whatever the step shows.
 */
internal class SetupStage(from: PosterPlanes?) {
    val training = List(7) { Animatable(from?.training?.strip(it) ?: Rect.Zero, Rect.VectorConverter) }
    val food = Animatable(from?.food ?: Rect.Zero, Rect.VectorConverter)
    /** The second training plane, there only where workouts are a choice of their own. */
    val share = Animatable(Rect.Zero, Rect.VectorConverter)
    val slope = Animatable(Slope.Flat, SlopeVectors)
    /** The line the plan wants, once it knows its size. */
    var line by mutableStateOf(Slope.Flat)
    /** Under a finger right now: the plane is where the finger is, and nothing is saved until it lets go. */
    var held by mutableStateOf(false)
    /** How far across a finger has the plane, when that is between two whole answers. */
    var pull by mutableStateOf<Float?>(null)
    /** The answers as they look while a finger still moves them, and until they are saved. */
    var live by mutableStateOf<ProfileSetupDraft?>(null)
    private var placed = from?.training != null
    private var key: Any? = null
    private var move = 0

    /** The whole screen, for the moment a plane takes all of it. */
    var window by mutableStateOf(Size.Zero)
    /** Where this step wants its planes, in the window. */
    var plane by mutableStateOf<Rect?>(null)

    /** The part of the screen between the header and the button. The planes keep to it on a page that [scrolls]. */
    var page by mutableStateOf(Rect.Zero)
    /** True where large text on a small phone makes this step longer than the screen. */
    var scrolls by mutableStateOf(false)

    /** All the training strips taken as one plane. */
    fun trainingPlane(): Rect = Rect(training.minOf { it.value.left }, training.minOf { it.value.top }, training.maxOf { it.value.right }, training.maxOf { it.value.bottom })

    @Composable
    fun Follow(held: () -> Boolean, shape: () -> StageShape?) {
        val motion = LocalAppMotionEnabled.current
        val scope = rememberCoroutineScope()
        val target by rememberUpdatedState(shape)
        LaunchedEffect(this, motion) {
            snapshotFlow { target()?.let { it to held() } }.collect { next ->
                val (to, finger) = next ?: return@collect
                val moved = key != to.key
                key = to.key
                // Under a finger, or when only the layout changed, the plane is simply there.
                if (!motion || !placed || finger || !moved && training.none { it.isRunning } && !food.isRunning && !share.isRunning) {
                    move++
                    training.forEachIndexed { i, strip -> strip.snapTo(to.training[i]) }
                    food.snapTo(to.food)
                    share.snapTo(to.share)
                } else {
                    val mine = ++move
                    training.forEachIndexed { i, strip ->
                        scope.launch {
                            if (moved) delay(i * STAGGER)
                            // Retargeting keeps the speed it had, so changing your mind mid-way looks like one movement.
                            if (mine == move) strip.animateTo(to.training[i], Settle)
                        }
                    }
                    scope.launch { food.unfoldTo(to.food) }
                    scope.launch { share.unfoldTo(to.share) }
                }
                placed = true
            }
        }
    }

    /** The line forms after its plane has arrived, so the picture reads as "here is your weight, and this is where it goes". */
    @Composable
    fun FollowLine(on: Boolean) {
        val motion = LocalAppMotionEnabled.current
        LaunchedEffect(this, motion, on) {
            if (on && motion) delay(AppMotion.Surface.toLong())
            snapshotFlow { (if (on) line else Slope.Flat) to held }.collectLatest { (to, finger) ->
                if (!motion || finger) slope.snapTo(to) else slope.animateTo(to, spring(dampingRatio = .8f, stiffness = 180f))
            }
        }
    }

    /** A folded plane rises from the floor in its own place and folds down where it stands. It never crosses the page. */
    private suspend fun Animatable<Rect, *>.unfoldTo(to: Rect) {
        if (value.height < 1f) snapTo(to.copy(top = to.bottom))
        animateTo(if (to.height < 1f) value.copy(top = to.bottom, bottom = to.bottom) else to, Settle)
    }

    private companion object {
        const val STAGGER = 16L
        /** A little life for something seen once; it still settles well inside half a second. */
        val Settle = spring<Rect>(dampingRatio = .82f, stiffness = 340f)
    }
}

internal fun Rect.strip(index: Int, of: Int = 7) = Rect(left + width * index / of, top, left + width * (index + 1) / of, bottom)
internal fun Rect.strips(): List<Rect> = List(7) { strip(it) }

/** Whole pixels outward, so strips that touch never show a seam while they move. */
internal fun Modifier.setupPlanes(stage: SetupStage, training: Color, food: Color) = drawBehind {
    fun plane(rect: Rect, color: Color) {
        if (rect.width < .5f || rect.height < .5f) return
        val left = floor(rect.left); val top = floor(rect.top)
        drawRect(color, Offset(left, top), Size(ceil(rect.right) - left, ceil(rect.bottom) - top))
    }
    fun food() {
        val rect = stage.food.value
        val line = stage.slope.value
        if (line.start < .001f && line.end < .001f || rect.height < 1f) return plane(rect, food)
        fun x(share: Float) = if (layoutDirection == LayoutDirection.Rtl) rect.right - rect.width * share else rect.left + rect.width * share
        drawPath(Path().apply {
            moveTo(x(0f), rect.bottom); lineTo(x(0f), rect.top + rect.height * line.start)
            lineTo(x(line.knee), rect.top + rect.height * line.end); lineTo(x(1f), rect.top + rect.height * line.end); lineTo(x(1f), rect.bottom); close()
        }, food)
    }
    fun planes() { food(); plane(stage.share.value, training); stage.training.forEach { plane(it.value, training) } }
    if (stage.scrolls) stage.page.let { clipRect(it.left, it.top, it.right, it.bottom) { planes() } } else planes()
}

/** Tells the stage where this step's planes belong. */
internal fun Modifier.planeHere(stage: SetupStage, current: Boolean) = onGloballyPositioned {
    if (current) stage.plane = Rect(it.positionInRoot(), it.size.toSize())
}

/**
 * The same words twice, once in the page's ink and once in the plane's, each shown only on its own side of the edge.
 * A letter changes colour exactly where the plane crosses it, which no cross-fade can do.
 */
@Composable
internal fun OnPlane(plane: () -> Rect, onPlane: Color, onPage: Color, modifier: Modifier = Modifier, content: @Composable (Color) -> Unit) {
    var at by remember { mutableStateOf(Offset.Zero) }
    fun Modifier.side(op: ClipOp) = drawWithContent {
        val edge = plane().translate(-at)
        clipRect(edge.left, edge.top, edge.right, edge.bottom, op) { this@drawWithContent.drawContent() }
    }
    Box(modifier.onGloballyPositioned { at = it.positionInRoot() }, propagateMinConstraints = true) {
        Box(Modifier.side(ClipOp.Difference), propagateMinConstraints = true) { content(onPage) }
        Box(Modifier.matchParentSize().side(ClipOp.Intersect).clearAndSetSemantics { }, propagateMinConstraints = true) { content(onPlane) }
    }
}
