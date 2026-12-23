package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The version, as large as a poster. While a new one arrives the plane itself is the progress: it empties, then fills
 * from the edge reading starts at, and each figure turns over where the colour crosses it.
 */
@Composable
internal fun VersionPlane(state: UpdateState, installed: AppVersion, line: String, modifier: Modifier = Modifier) {
    val getting = state as? UpdateState.Getting
    val motion = LocalAppMotionEnabled.current
    val part by animateFloatAsState(getting?.part ?: 1f, if (motion) tween(AppMotion.Surface, easing = AppMotion.EaseOut) else snap(), label = "arrived")
    val figure = if (getting != null) "${(getting.part * 100).toInt()}%" else (state.update?.version ?: installed).toString()
    val fill = OF.accent
    Box(modifier.fillMaxWidth().background(OF.card).semantics(mergeDescendants = true) { if (getting == null) liveRegion = LiveRegionMode.Polite }) {
        PlaneWords(figure, line, MaterialTheme.colorScheme.onSurface, Modifier.semantics { heading() })
        PlaneWords(figure, line, MaterialTheme.colorScheme.onPrimary, Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
            val edge = size.width * part
            val from = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - edge
            clipRect(from, 0f, from + edge, size.height) { drawRect(fill); this@drawWithContent.drawContent() }
        })
    }
}

@Composable
private fun PlaneWords(figure: String, line: String, ink: Color, modifier: Modifier) =
    Column(modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 26.dp, bottom = 20.dp)) {
        FitText(figure, bigFigure(116.sp), color = ink)
        Text(line, Modifier.padding(top = 8.dp), color = ink, style = MaterialTheme.typography.titleMedium)
    }

/** The old number turns into the new one, last figure first, like a meter that has just moved on. Once, and only here. */
@Composable
internal fun RollingVersion(from: AppVersion?, to: AppVersion, ink: Color, modifier: Modifier = Modifier) {
    val new = to.toString()
    // Figures only line up when both are written with as many of them; otherwise the new one simply stands there.
    val old = from?.toString()?.takeIf { it.length == new.length } ?: new
    val motion = LocalAppMotionEnabled.current
    var played by rememberSaveable { mutableStateOf(false) }
    val turns = remember { new.map { Animatable(if (played || !motion) 1f else 0f) } }
    LaunchedEffect(Unit) {
        if (played || !motion) return@LaunchedEffect
        delay(420)
        turns.indices.reversed().filter { old[it] != new[it] }.forEachIndexed { order, at ->
            launch { delay(order * 90L); turns[at].animateTo(1f, spring(dampingRatio = .72f, stiffness = 170f)) }
        }
        played = true
    }
    val style = bigFigure(132.sp).copy(color = ink)
    // A version is read from the left in every language; only where it stands follows the page.
    Row(modifier.clearAndSetSemantics { heading(); contentDescription = new }.fitWidth(.3f)) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row {
        new.indices.forEach { at ->
            Box(Modifier.clipToBounds()) {
                val turn = turns[at]
                if (old[at] != new[at]) BasicText("${old[at]}", Modifier.graphicsLayer { translationY = -turn.value * size.height; alpha = (1 - turn.value).coerceIn(0f, 1f) }, style)
                BasicText("${new[at]}", if (old[at] == new[at]) Modifier else Modifier.graphicsLayer { translationY = (1 - turn.value) * size.height; alpha = turn.value.coerceIn(0f, 1f) }, style)
            }
        }
    } } }
}
