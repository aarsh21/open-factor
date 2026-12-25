package org.openfactor.app

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Speed that dismisses without distance: a flick says "go away" as clearly as a long drag. */
private const val FlickDpPerSecond = 110f

/** Long enough to read a few words. The page itself already shows what changed. */
private const val SAID = 2_500L

/** What happened is quieter than Undo, which is the only thing to do here. */
internal const val SAID_INK = .72f

/** Where every message of the app is said: at the end the thumb reaches, as wide as the tab bar at most. */
@Composable
internal fun MessageHost(state: SnackbarHostState, modifier: Modifier = Modifier, movedOn: @Composable (SnackbarData) -> Boolean) {
    // Around the host, not in it: the host scales what it shows from its own middle.
    Box(modifier.widthIn(max = 480.dp).fillMaxWidth(), Alignment.CenterEnd) { SnackbarHost(state) { UndoSnackbar(it, movedOn(it)) } }
}

/**
 * No wider than its words. An offer says what happened, then only Undo is left for the rest of its time: at once when
 * the person has [movedOn]. It closes towards Undo, so the button never moves from under a thumb. Anything that went
 * wrong stays whole. The host owns timing, announcements and the fade; pushing it down sends it away.
 */
@Composable
private fun UndoSnackbar(data: SnackbarData, movedOn: Boolean) {
    val motion = LocalAppMotionEnabled.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val colors = OF.palette
    val reader = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    val message = data.visuals.message
    val offer = data.visuals.actionLabel != null && !data.visuals.withDismissAction
    var said by remember(data) { mutableStateOf(false) }
    // Longer for someone who asked their phone for more time.
    val timeouts = LocalAccessibilityManager.current
    LaunchedEffect(data) { delay(timeouts?.calculateRecommendedTimeoutMillis(SAID, containsText = true) ?: SAID); said = true }
    // Someone listening finds the message by touch, so it does not leave before they get there.
    val brief = offer && (said || movedOn) && !reader.isTouchExplorationEnabled
    var drag by remember(data) { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            .graphicsLayer {
                translationY = drag
                // Opacity follows distance to the edge, never a clock of its own.
                alpha = 1f - (drag / (size.height * 1.4f)).coerceIn(0f, 1f)
            }
            .draggable(
                rememberDraggableState { delta ->
                    drag = if (drag + delta >= 0f) drag + delta else drag + delta * .25f
                },
                Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (velocity > FlickDpPerSecond * density || drag > 48f * density) data.dismiss()
                    else scope.launch {
                        val back = Animatable(drag)
                        back.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 500f), velocity) { drag = value }
                    }
                },
            )
            .semantics { dismiss { data.dismiss(); true } }
            .shadow(6.dp, shape).background(colors.inverseSurface)
            .heightIn(min = 48.dp).testTag("Message"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            !brief, Modifier.weight(1f, fill = false),
            exit = if (motion) fadeOut(tween(AppMotion.Quick)) +
                shrinkOut(tween(AppMotion.Step, easing = AppMotion.EaseOut), Alignment.CenterEnd) { IntSize.Zero } else ExitTransition.None,
            label = "what happened",
        ) {
            Text(message, Modifier.padding(start = 18.dp, end = if (data.visuals.actionLabel == null) 18.dp else 2.dp, top = 12.dp, bottom = 12.dp),
                color = if (offer) lerp(colors.inverseSurface, colors.inverseContent, SAID_INK) else colors.inverseContent, style = MaterialTheme.typography.bodyMedium,
                maxLines = if (offer) 5 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
        data.visuals.actionLabel?.let { label ->
            TextButton(data::performAction, Modifier.padding(horizontal = 4.dp).semantics { if (brief) contentDescription = "$label, $message" },
                colors = ButtonDefaults.textButtonColors(contentColor = colors.inverseContent)) {
                Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (data.visuals.withDismissAction) IconButton(data::dismiss) {
            Icon(Icons.Rounded.Close, "Dismiss", tint = colors.inverseContent)
        }
    }
}
