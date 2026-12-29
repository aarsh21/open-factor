package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
/** What a pull lands on. The rows take any minute. */
private const val STEP = 5 * MINUTE

private data class Hours(val from: Long, val to: Long) { val length get() = to - from }

/** The hours around a workout, with room to pull it longer. Nothing was done later than [now]. */
private fun hoursAround(start: Long, finish: Long, now: Long): Hours {
    val to = minOf(finish + 45 * MINUTE, maxOf(now, finish))
    return Hours(Math.floorDiv(minOf(to - 3 * HOUR, start - 45 * MINUTE), STEP) * STEP, to)
}

private enum class Held { START, FINISH, ALL }

/** The workout where it lay in the day. Either end is pulled; held in the middle, all of it moves. The rows below say the same for a screen reader. */
@Composable
internal fun WorkoutTimeline(workout: Workout, prefs: Preferences, modifier: Modifier = Modifier, onChange: (Workout) -> Unit) {
    val finish = workout.finishedAt ?: return
    val now = remember { System.currentTimeMillis() }
    val motion = LocalAppMotionEnabled.current
    val feel = LocalFeel.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var held by remember { mutableStateOf<Held?>(null) }
    var before by remember { mutableStateOf(hoursAround(workout.startedAt, finish, now)) }
    var hours by remember { mutableStateOf(before) }
    val moved = remember { Animatable(1f) }
    // The hours stand still under a finger. Let go, they make room again where an end came close to the edge.
    LaunchedEffect(workout.startedAt, finish, held) {
        if (held != null) return@LaunchedEffect
        val ideal = hoursAround(workout.startedAt, finish, now)
        if (workout.startedAt - hours.from >= 20 * MINUTE && finish <= hours.to && hours.length <= ideal.length * 2) return@LaunchedEffect
        val near = ideal.from < hours.to && ideal.to > hours.from
        before = hours
        hours = ideal
        if (motion && near) { moved.snapTo(0f); moved.animateTo(1f, tween(AppMotion.Enter, easing = AppMotion.EaseInOut)) } else moved.snapTo(1f)
    }
    val latest by rememberUpdatedState(workout)
    val change by rememberUpdatedState(onChange)
    val measurer = rememberTextMeasurer()
    val labels = MaterialTheme.typography.labelMedium.copy(color = OF.muted, fontFeatureSettings = "tnum")
    val large = LocalDensity.current.fontScale
    val band = MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)
    val line = OF.line
    val block = OF.accent
    val grip = MaterialTheme.colorScheme.onSurface
    // Room at the end for a finger to hold a workout that has only just finished.
    val end = with(LocalDensity.current) { Gutter.toPx() }
    val spoken = remember(prefs.clock24Hour) { DateTimeFormatter.ofPattern(if (prefs.clock24Hour) "HH:mm" else "h a") }
    Canvas(
        modifier.fillMaxWidth().height(80.dp + 24.dp * large.coerceAtLeast(1f)).systemGestureExclusion().clearAndSetSemantics { testTag = "workout-timeline" }
            .pointerInput(rtl, end) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.position.y > 80.dp.toPx()) return@awaitEachGesture
                    val from = latest
                    val over = from.finishedAt ?: return@awaitEachGesture
                    val shown = hours
                    val wide = size.width - end
                    fun x(time: Long) = ((time - shown.from).toFloat() / shown.length * wide).let { if (rtl) size.width - it else it }
                    val toStart = abs(down.position.x - x(from.startedAt))
                    val toFinish = abs(down.position.x - x(over))
                    val inside = (down.position.x - x(from.startedAt)) * (down.position.x - x(over)) < 0
                    val hold = if (inside && minOf(toStart, toFinish) > 32.dp.toPx()) Held.ALL else if (toStart < toFinish) Held.START else Held.FINISH
                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { event, _ -> event.consume() } ?: return@awaitEachGesture
                    held = hold
                    var shownAs = from
                    // From where the finger came down, so that the end stays under it.
                    fun follow(to: Float) {
                        val pulled = to - down.position.x
                        val next = from.pulled(hold, ((if (rtl) -pulled else pulled) / wide * shown.length).roundToLong(), shown, now)
                        if (next != shownAs) { shownAs = next; feel.play(Touch.KEY); change(next) }
                    }
                    try {
                        follow(first.position.x)
                        horizontalDrag(first.id) { event -> event.consume(); follow(event.position.x) }
                    } finally { held = null }
                }
            },
    ) {
        val high = 80.dp.toPx()
        val t = moved.value
        val left = before.from + ((hours.from - before.from) * t.toDouble()).roundToLong()
        val span = before.length + ((hours.length - before.length) * t.toDouble())
        val wide = size.width - end
        fun x(time: Long) = ((time - left) / span * wide).toFloat()
        fun rect(color: Color, from: Float, to: Float, top: Float = 0f, bottom: Float = high, round: Float = 0f) =
            drawRoundRect(color, Offset(if (rtl) size.width - to else from, top), Size(to - from, bottom - top), CornerRadius(round))
        // The day goes as far as now.
        val day = x(now).coerceIn(0f, size.width)
        rect(band, 0f, day)
        val zone = ZoneId.systemDefault()
        // As many hours are named as have room for it.
        val room = 64.dp.toPx() * large.coerceAtLeast(1f)
        val every = listOf(1, 2, 3, 6, 12, 24).firstOrNull { it * HOUR / span * wide >= room } ?: 24
        var hour = Instant.ofEpochMilli(left).atZone(zone).toLocalDate().atStartOfDay(zone)
        while (hour.toInstant().toEpochMilli() < left + span) {
            val at = x(hour.toInstant().toEpochMilli())
            if (at > 0f && at < day && (hour.hour % every == 0 || every <= 3)) {
                rect(line, at, at + 1.dp.toPx())
                if (hour.hour % every == 0) {
                    val text = measurer.measure(hour.format(spoken), labels, maxLines = 1)
                    val middle = if (rtl) size.width - at else at
                    val side = middle - text.size.width / 2
                    if (side >= 4.dp.toPx() && side + text.size.width <= size.width - 4.dp.toPx()) drawText(text, topLeft = Offset(side, high + 6.dp.toPx()))
                }
            }
            hour = hour.plusHours(1)
        }
        val start = x(workout.startedAt)
        val over = x(finish)
        rect(block, start, over, round = 4.dp.toPx())
        // Beside the block, so that ten minutes leave room for both.
        val thick = 4.dp.toPx()
        val away = 4.dp.toPx()
        listOf((start - away - thick).coerceAtLeast(away), (over + away).coerceAtMost(size.width - away - thick)).forEach { at ->
            rect(grip, at, at + thick, high * .3f, high * .7f, thick / 2)
        }
    }
}

/**
 * This workout with one end, or all of it, pulled [by] some time, inside [hours] and no later than [now]. People know that
 * it was an hour, so an end lands where the length is a round five minutes. All of it lands on five minutes of the clock.
 */
private fun Workout.pulled(held: Held, by: Long, hours: Hours, now: Long): Workout {
    val start = startedAt / MINUTE * MINUTE
    val finish = (finishedAt ?: return this) / MINUTE * MINUTE
    val last = minOf(hours.to, now) / MINUTE * MINUTE
    fun Long.stepped() = (toDouble() / STEP).roundToLong() * STEP
    val pause = (pausedDurationMs + MINUTE - 1) / MINUTE * MINUTE
    fun length(wanted: Long, most: Long) = ((most - pause) / STEP * STEP).takeIf { it >= STEP }?.let { (wanted - pause).stepped().coerceIn(STEP, it) + pause }
    return when (held) {
        Held.START -> length(finish - start - by, finish - hours.from)?.let { between(finish - it, finish) }
        Held.FINISH -> length(finish - start + by, last - start)?.let { between(start, start + it) }
        Held.ALL -> (last - (finish - start)).takeIf { it >= hours.from }?.let { latest ->
            (start + by).stepped().coerceIn(hours.from, latest).let { between(it, it + finish - start) }
        }
    } ?: this
}
