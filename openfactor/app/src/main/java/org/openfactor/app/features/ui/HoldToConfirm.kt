package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val HoldMillis = 900

/**
 * Destroying something deliberate takes a deliberate hold: the fill is slow and linear because it is
 * a clock, and lets go fast. Assistive technology, switches and keyboards get a plain button, since
 * the surrounding dialog already asked once.
 */
@Composable
internal fun HoldToConfirm(text: String, spoken: String, onConfirm: () -> Unit, modifier: Modifier = Modifier) {
    val fill = remember { Animatable(0f) }
    val gesture = remember { DiscardHold() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val motion = LocalAppMotionEnabled.current
    val confirm by rememberUpdatedState(onConfirm)
    val error = MaterialTheme.colorScheme.error
    Box(
        modifier.fillMaxWidth().heightIn(min = 52.dp)
            .graphicsLayer { val scale = if (motion && fill.value > 0f) AppMotion.PressScale else 1f; scaleX = scale; scaleY = scale }
            .clip(OF.action).background(error.copy(alpha = .16f))
            .clearAndSetSemantics {
                role = Role.Button
                this.text = AnnotatedString(spoken)
                onClick(spoken) { confirm(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    gesture.press()
                    val hold = scope.launch {
                        fill.snapTo(0f)
                        // A clock, not decoration: it runs at real speed even with animations removed.
                        val started = withFrame()
                        while (gesture.phase == DiscardHold.Phase.PRESSING) {
                            val elapsed = (withFrame() - started) / 1_000_000L
                            fill.snapTo((elapsed.toFloat() / HoldMillis).coerceIn(0f, 1f))
                            if (gesture.tick(elapsed)) break
                        }
                        if (gesture.phase != DiscardHold.Phase.CONFIRMED) return@launch
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        confirm()
                    }
                    try { waitForUpOrCancellation() } finally {
                        gesture.release()
                        hold.cancel()
                        scope.launch { if (motion) fill.animateTo(0f, tween(200, easing = AppMotion.EaseOut)) else fill.snapTo(0f) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = error, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 18.dp))
        Box(
            Modifier.matchParentSize().drawWithContent { clipRect(right = size.width * fill.value) { this@drawWithContent.drawContent() } }
                .background(error),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp))
        }
    }
}

private suspend fun withFrame(): Long = androidx.compose.runtime.withFrameNanos { it }

internal class DiscardHold {
    enum class Phase { IDLE, PRESSING, CONFIRMED }
    var phase = Phase.IDLE
        private set
    fun press() { phase = Phase.PRESSING }
    fun release() { phase = Phase.IDLE }
    fun tick(elapsedMs: Long): Boolean {
        if (phase != Phase.PRESSING || elapsedMs < HoldMillis) return false
        phase = Phase.CONFIRMED
        return true
    }
}
