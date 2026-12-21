package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Speed that dismisses without distance: a flick says "go away" as clearly as a long drag. */
private const val FlickDpPerSecond = 110f

/**
 * Comes up from the edge it will leave by, and can be pushed back out at any moment. Pulling the
 * other way meets resistance instead of a wall. The host still owns timing and announcements.
 */
@Composable
internal fun UndoSnackbar(data: SnackbarData) {
    val motion = LocalAppMotionEnabled.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val offset = remember(data) { Animatable(if (motion) 1f else 0f) }
    var drag by remember(data) { mutableFloatStateOf(0f) }
    LaunchedEffect(data) { if (motion) offset.animateTo(0f, spring(.86f, 420f)) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.padding(horizontal = 14.dp, vertical = 10.dp).widthIn(max = 520.dp).fillMaxWidth()
            .graphicsLayer {
                translationY = drag + offset.value * (size.height + 24.dp.toPx())
                // Opacity follows distance to the edge, never a clock of its own.
                alpha = (1f - (drag / (size.height * 1.4f)).coerceIn(0f, 1f)) * (1f - .6f * offset.value.coerceIn(0f, 1f))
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
            .shadow(10.dp, shape).clip(shape).background(MaterialTheme.colorScheme.inverseSurface)
            .heightIn(min = 52.dp).padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 14.dp),
            color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodyMedium)
        data.visuals.actionLabel?.let { label ->
            TextButton(data::performAction, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.inversePrimary)) { Text(label, fontWeight = FontWeight.SemiBold) }
        }
        if (data.visuals.withDismissAction) IconButton(data::dismiss) {
            Icon(Icons.Rounded.Close, "Dismiss", tint = MaterialTheme.colorScheme.inverseOnSurface)
        }
    }
}
