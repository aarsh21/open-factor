package org.openfactor.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** How long the running rest is in total. Only its end is stored, so the start is inferred. */
@Stable
internal class RestSpan(until: Long, now: Long, planned: Long) {
    var total by mutableLongStateOf(0L)
        private set
    private var until = until
    init { total = maxOf(until - now, planned).coerceAtLeast(1) }

    /** Extending a running rest lengthens it; anything else is a new one that starts now. */
    fun moveTo(next: Long, now: Long) {
        if (next == until) return
        total = (if (until > now && next > until) total + next - until else next - now).coerceAtLeast(1)
        until = next
    }

    fun remaining(now: Long): Float = ((until - now).toFloat() / total).coerceIn(0f, 1f)
}

@Composable
internal fun rememberRestSpan(workout: Workout, plannedMs: Long): RestSpan {
    val span = remember(workout.id) { RestSpan(workout.restUntil, System.currentTimeMillis(), plannedMs) }
    span.moveTo(workout.restUntil, System.currentTimeMillis())
    return span
}

/**
 * Between sets the only question is "how long is left?", asked from a bench at arm's length. So the
 * clock is large, sits by the thumb, and shares its place with the keypad instead of covering sets.
 */
@Composable
internal fun RestDock(
    workout: Workout, clock: LongState, visible: Boolean, span: RestSpan, vm: WorkoutViewModel, onSettings: () -> Unit,
) {
    val motion = LocalAppMotionEnabled.current
    AnimatedVisibility(
        visible,
        enter = if (motion) expandVertically(tween(AppMotion.Surface, easing = AppMotion.Drawer), Alignment.Top) else EnterTransition.None,
        exit = if (motion) shrinkVertically(tween(AppMotion.Enter, easing = AppMotion.Drawer), Alignment.Top) + fadeOut(tween(AppMotion.Step)) else ExitTransition.None,
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().clip(OF.shape).background(OF.card)
                .testTag("rest-dock"),
        ) {
            Row(Modifier.padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val press = remember { MutableInteractionSource() }
                Column(Modifier.weight(1f).pressFeedback(press).clickable(press, null, role = Role.Button, onClick = onSettings)
                    .semantics { contentDescription = "Rest timer settings" }) {
                    Text("Rest", color = OF.muted, style = MaterialTheme.typography.labelMedium)
                    RestCountdown(workout.restUntil, clock)
                }
                DockAction("+30s") { runPersistenceAction { vm.commands.extendRest(30) } }
                DockAction("Skip") { runPersistenceAction { vm.commands.clearRest() } }
            }
            RestProgress(span, workout.restUntil)
        }
    }
}

@Composable
private fun RestCountdown(restUntil: Long, clock: LongState) {
    val remaining = ((restUntil - clock.longValue + 999) / 1000).coerceAtLeast(0)
    Text("${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}", fontSize = 36.sp, lineHeight = 40.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, maxLines = 1,
        style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"))
}

@Composable
private fun DockAction(label: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    FilledTonalButton(onClick, Modifier.heightIn(min = 48.dp).pressFeedback(press), interactionSource = press,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = OF.elevated, contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Text(label) }
}

/**
 * Linear, because it is time. It redraws only when the edge would move by a pixel, a few times a
 * second, so a two-minute rest does not hold the display pipeline at full rate.
 */
@Composable
private fun RestProgress(span: RestSpan, restUntil: Long) {
    var left by remember { mutableFloatStateOf(span.remaining(System.currentTimeMillis())) }
    var width by remember { mutableFloatStateOf(1f) }
    val motion = LocalAppMotionEnabled.current
    LaunchedEffect(restUntil, width, motion) {
        while (true) {
            left = span.remaining(System.currentTimeMillis())
            if (left <= 0f) break
            delay(if (motion) (span.total / width.coerceAtLeast(1f)).toLong().coerceIn(33, 1000) else 1000)
        }
    }
    val track = OF.line.copy(alpha = .6f)
    val fill = OF.accent
    Spacer(
        Modifier.fillMaxWidth().height(4.dp).onSizeChanged { width = it.width.toFloat() }.drawBehind {
            drawRect(track)
            val length = size.width * left
            val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - length
            drawRoundRect(fill, Offset(x, 0f), Size(length, size.height), CornerRadius(size.height / 2))
        },
    )
}
