package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.delay

/** The first thing anyone sees: what the app is, in its own two colours, and one way in. */
@Composable
internal fun WelcomePoster(planes: PosterPlanes, onStart: () -> Unit, onSignIn: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimary
    fun Modifier.report(to: (Rect) -> Unit) = onGloballyPositioned { to(Rect(it.positionInRoot(), it.size.toSize())) }
    Column(Modifier.fillMaxSize().background(OF.background)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().report { planes.training = it }.background(OF.accent).statusBarsPadding().padding(horizontal = 24.dp).padding(top = 18.dp, bottom = 26.dp)) {
            // Large text on a small phone: say less, so the headline still fits whole.
            val short = maxHeight / LocalDensity.current.fontScale < 240.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(22.dp), tint = ink)
                    Text("Open Factor", color = ink, style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Headline(ink)
                    Text(if (short) "Free, and works without a network." else "A training log and a food log in one. Free, open source, and it works without a network.",
                        Modifier.padding(top = if (short) 6.dp else 16.dp), color = ink, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Text("Your data stays on this phone, unless you choose to send it.", Modifier.fillMaxWidth().report { planes.food = it }.background(OF.food).padding(horizontal = 24.dp, vertical = 18.dp),
            color = OF.onFood, style = MaterialTheme.typography.titleMedium)
        Column(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(top = 18.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PrimaryAction("Get started", onStart)
            TextButton(onSignIn, Modifier.padding(top = 4.dp)) { Text("Sign in to sync", color = OF.muted) }
        }
    }
}

/** What the second line runs through before it comes to rest where the app's name for itself is. */
private val Plates = listOf("rep.", "idli.", "dosa.", "poha.", "roti.")

/** Every set, every... The last word turns like a counter through a few plates and stops. It turns once, and only here. */
@Composable
private fun Headline(ink: Color) {
    val motion = LocalAppMotionEnabled.current
    var seen by rememberSaveable { mutableStateOf(false) }
    val turn = remember { Animatable(if (seen || !motion) Plates.lastIndex.toFloat() else 0f) }
    LaunchedEffect(motion) {
        seen = true
        if (!motion) turn.snapTo(Plates.lastIndex.toFloat())
        else while (turn.value < Plates.lastIndex) {
            delay(if (turn.value == 0f) 900 else 520)
            turn.animateTo(floor(turn.value) + 1, spring(dampingRatio = .78f, stiffness = 260f))
        }
    }
    val style = PosterTitle.copy(fontSize = 84.sp, color = ink)
    // Fitted as one block, so both lines keep the same size on a narrow phone.
    Column(Modifier.clearAndSetSemantics { heading(); text = AnnotatedString("Every set. Every roti.") }.fitWidth(.36f)) {
        BasicText("Every set.", style = style, maxLines = 1, softWrap = false)
        Row {
            BasicText("Every ", style = style, maxLines = 1, softWrap = false)
            Layout({ Plates.forEach { BasicText(it, style = style, maxLines = 1, softWrap = false) } }, Modifier.clipToBounds()) { words, constraints ->
                val drawn = words.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
                val line = drawn.maxOf { it.height }
                layout(drawn.maxOf { it.width }, line) {
                    drawn.forEachIndexed { i, word ->
                        word.placeRelativeWithLayer(0, 0) {
                            val away = i - turn.value
                            translationY = away * line
                            alpha = (1f - abs(away)).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        }
    }
}
