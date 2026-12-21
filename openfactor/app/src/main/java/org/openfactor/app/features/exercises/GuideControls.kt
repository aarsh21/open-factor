package org.openfactor.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val speeds = listOf(1f to "1X", 2.5f to "2.5X", 5f to "5X")

@Composable
internal fun BoxScope.GuideControls(
    cameras: Int,
    speed: Float,
    playing: Boolean,
    requested: Boolean,
    enabled: Boolean,
    setSpeed: (Float) -> Unit,
    toggle: () -> Unit,
    replay: () -> Unit,
) {
    val index = speeds.indexOfFirst { it.first == speed }.coerceAtLeast(0)
    val position = animateFloatAsState(
        index.toFloat(), tween(if (LocalAppMotionEnabled.current) AppMotion.State else 0, easing = AppMotion.EaseOut),
        label = "playback speed",
    )
    Surface(
        Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp, end = if (cameras > 1) 68.dp else 10.dp)
            .widthIn(max = 260.dp).fillMaxWidth(),
        color = Color(0xEB202020), contentColor = Color.White, shape = CircleShape,
    ) {
        Box {
            Box(Modifier.matchParentSize().wrapContentWidth(Alignment.Start).fillMaxWidth(.2f)
                .graphicsLayer { translationX = position.value * size.width }.padding(4.dp)
                .background(Color.White, CircleShape))
            Row(verticalAlignment = Alignment.CenterVertically) {
                speeds.forEach { (rate, label) ->
                    TextButton(
                        { setSpeed(rate) }, Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                            contentDescription = "Playback speed $label"; selected = speed == rate
                        }, contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = if (speed == rate) Color.Black else Color.White),
                    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
                }
                IconButton(toggle, Modifier.weight(1f).height(48.dp).semantics {
                    if (!requested) contentDescription = "Start playback"
                }, enabled = enabled) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playing) "Pause exercise video" else if (requested) "Play exercise video" else null)
                }
                IconButton(replay, Modifier.weight(1f).height(48.dp), enabled = requested && enabled) {
                    Icon(Icons.Rounded.Replay, "Replay exercise video")
                }
            }
        }
    }
}
