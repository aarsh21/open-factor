package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

private const val FreshMillis = 10 * 60 * 1000L

/** Decided once per visit, so the screen never changes its main button while someone reads it. */
@Composable
internal fun rememberJustFinished(workout: Workout): Boolean = rememberSaveable(workout.id) {
    workout.finishedAt?.let { System.currentTimeMillis() - it in 0..FreshMillis } == true
}

/**
 * What was done and how it compares with last time. Finishing is rare enough to earn a flourish: the page
 * opens on a plane of the completion colour. Opened later from History, the same words sit on the page.
 */
@Composable
internal fun SummaryHero(w: Workout, compared: WorkoutComparison?, prefs: Preferences, celebrate: Boolean, onRename: ((String) -> Unit)? = null, onTimes: (() -> Unit)? = null) {
    val today = rememberToday()
    val ink = if (celebrate) OF.onComplete else MaterialTheme.colorScheme.onSurface
    val quiet = if (celebrate) ink else OF.muted
    Column(Modifier.testTag("summary-hero").bleed().fillMaxWidth().then(if (celebrate) Modifier.background(OF.complete).padding(top = 20.dp, bottom = 22.dp) else Modifier)
        .padding(horizontal = Gutter)) {
        if (celebrate) FinishedMark()
        WorkoutTitle(w.name, ink, Modifier.padding(top = if (celebrate) 14.dp else 0.dp), onRename = onRename)
        if (onTimes == null) Text(w.localDate().dayTitle(today), Modifier.padding(top = 6.dp, bottom = 22.dp), color = quiet)
        else WorkoutWhen(w.startInWords(prefs, today), quiet, Modifier.offset(x = (-8).dp).padding(bottom = 10.dp), onTimes)
        // Shrunk as one, so three figures side by side are always the same size and no label breaks in half.
        Row(Modifier.fitWidth(.36f), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Bottom) {
            SummaryStat("Duration", historyDuration(w.elapsedSeconds(w.finishedAt ?: w.startedAt)), ink, quiet, onClick = onTimes)
            SummaryStat("Sets", w.completedSets().toString(), ink, quiet, "Completed sets")
            if (w.volumeKg() > 0) SummaryStat("Volume", w.volumeKg().displayVolume(prefs.pounds), ink, quiet)
        }
        compared?.inWords(prefs.pounds)?.let { change ->
            val last = compared.previous.localDate()
            Text("$change than ${if (last == today) "earlier today" else relativeDay(last, today).inSentence()}", Modifier.padding(top = 12.dp), color = quiet,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The one difference worth a line: weight, or sets when the weight is the same. Nothing new is not worth saying. */
private fun WorkoutComparison.inWords(pounds: Boolean): String? = when {
    volumeDeltaKg.roundToLong() != 0L -> "${abs(volumeDeltaKg).displayVolume(pounds)} ${if (volumeDeltaKg > 0) "more" else "less"}"
    setsDelta != 0 -> "${abs(setsDelta)} ${if (abs(setsDelta) == 1) "set" else "sets"} ${if (setsDelta > 0) "more" else "fewer"}"
    else -> null
}

@Composable
private fun SummaryStat(label: String, value: String, ink: Color, quiet: Color, spokenLabel: String = label, onClick: (() -> Unit)? = null) {
    val press = if (onClick == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Change date and time", onClick = onClick)
    Column(press.semantics(mergeDescendants = true) { contentDescription = "$spokenLabel: $value" }) {
        Text(value, color = ink, style = bigFigure(30.sp).copy(letterSpacing = (-1).sp, lineHeight = 36.sp), maxLines = 1)
        Text(label, color = quiet, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

/** The disc settles, then the tick is drawn as a hand would. Once per finished workout, never on return. */
@Composable
private fun FinishedMark() {
    val motion = LocalAppMotionEnabled.current
    var played by rememberSaveable { mutableStateOf(false) }
    val start = if (motion && !played) 0f else 1f
    val disc = remember { Animatable(start) }
    val tick = remember { Animatable(start) }
    LaunchedEffect(Unit) {
        if (played) return@LaunchedEffect
        launch { disc.animateTo(1f, spring(.62f, 320f)) }
        tick.animateTo(1f, tween(360, delayMillis = 140, easing = AppMotion.EaseInOut))
        played = true
    }
    // On the plane of the completion colour the mark is the ink, and the tick is cut out of it.
    val complete = OF.onComplete
    val ink = OF.complete
    Canvas(Modifier.size(60.dp).graphicsLayer {
        val scale = .9f + .1f * disc.value
        scaleX = scale; scaleY = scale
        alpha = disc.value.coerceIn(0f, 1f)
    }) {
        drawCircle(complete)
        val full = Path().apply {
            moveTo(size.width * .30f, size.height * .52f)
            lineTo(size.width * .44f, size.height * .66f)
            lineTo(size.width * .71f, size.height * .37f)
        }
        val measure = PathMeasure().apply { setPath(full, false) }
        val drawn = Path()
        if (tick.value > 0f && measure.getSegment(0f, measure.length * tick.value, drawn, true))
            drawPath(drawn, ink, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
