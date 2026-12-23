package org.openfactor.app

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

internal val BodyAim.label: String get() = when (this) { BodyAim.LOSE -> "Lose weight"; BodyAim.HOLD -> "Stay as I am"; BodyAim.GAIN -> "Gain weight" }

/** One plane and three places it can be: touching a row brings it there, touching it again sends it back to the edge. */
@Composable
internal fun AimStep(stage: SetupStage, draft: ProfileSetupDraft, onChange: (ProfileSetupDraft) -> Unit, modifier: Modifier) {
    val feel = LocalFeel.current
    Column(modifier.selectableGroup()) {
        BodyAim.entries.forEach { aim ->
            val on = draft.aim == aim
            val icon = when (aim) { BodyAim.LOSE -> Icons.AutoMirrored.Rounded.TrendingDown; BodyAim.HOLD -> Icons.AutoMirrored.Rounded.TrendingFlat; BodyAim.GAIN -> Icons.AutoMirrored.Rounded.TrendingUp }
            PlaneRow({ stage.food.value }, OF.onFood, "", aim.label, "", icon, Icons.Rounded.Check, on, Modifier.weight(1f)
                .selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) {
                    feel.play(Touch.KEY)
                    // A pace and a target belong to the way they were chosen for.
                    onChange(draft.copy(aim = aim.takeUnless { on }, paceKg = null, targetKg = null, ownKcal = null))
                }, headline = { ink -> FitText(aim.label, PosterTitle.copy(fontSize = 52.sp), color = ink) })
        }
    }
}

/** The day's steps are how far the plane reaches. Pull it anywhere, or touch where it should end. */
@Composable
internal fun MoveStep(stage: SetupStage, draft: ProfileSetupDraft, onPreview: (ProfileSetupDraft) -> Unit, onChange: (ProfileSetupDraft) -> Unit, plane: Modifier) {
    val feel = LocalFeel.current
    val now by rememberUpdatedState(draft)
    val preview by rememberUpdatedState(onPreview)
    val change by rememberUpdatedState(onChange)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var width by remember { mutableIntStateOf(1) }
    val km = draft.heightCm()?.let { GoalPlanner.walkedKm(draft.steps, it) }
    fun reach(share: Float, settled: Boolean) {
        val steps = stepsAt(share)
        if (steps != now.steps) feel.play(Touch.KEY)
        if (settled) change(now.copy(steps = steps)) else { stage.pull = share.coerceIn(0f, 1f); if (steps != now.steps) preview(now.copy(steps = steps)) }
    }
    OnPlane({ stage.food.value }, OF.onFood, MaterialTheme.colorScheme.onSurface, plane.onSizeChanged { width = it.width.coerceAtLeast(1) }
        .pointerInput(rtl) { detectTapGestures { at -> reach((at.x / size.width).let { if (rtl) 1 - it else it }, true) } }
        .draggable(rememberDraggableState { by -> reach((stage.pull ?: 0f) + (if (rtl) -by else by) / width, false) }, Orientation.Horizontal,
            onDragStarted = { stage.pull = stepShare(now.steps); stage.held = true },
            onDragStopped = { stage.held = false; stage.pull = null; change(now) })
        .clearAndSetSemantics {
            contentDescription = "Daily steps"; stateDescription = draft.steps.toDouble().wholeNumber()
            progressBarRangeInfo = ProgressBarRangeInfo(draft.steps.toFloat(), STEP_GOALS.first.toFloat()..STEP_GOALS.last.toFloat(), (STEP_GOALS.last - STEP_GOALS.first) / 500 - 1)
            setProgress { to -> change(now.copy(steps = stepsAt(stepShare(to.toInt())))); true }
        }) { ink ->
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp), verticalArrangement = Arrangement.Bottom) {
            FitText(draft.steps.toDouble().wholeNumber(), bigFigure(96.sp), color = ink)
            Text(if (km == null) "steps" else "steps, about ${if (draft.pounds) (km * .6213712).foodNumber(1) + " miles" else km.foodNumber(1) + " km"}", color = ink, style = MaterialTheme.typography.titleMedium)
        }
    }
    Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("The rest of the day", style = MaterialTheme.typography.titleMedium)
        SegmentedChoice(listOf(DayKind.SITTING to "Mostly sitting", DayKind.STANDING to "On my feet", DayKind.LABOUR to "Heavy work"), draft.day, { change(now.copy(day = it)) }, Modifier.fillMaxWidth())
        if (draft.tooMuch) Text("That’s a bigger day than a goal can be worked out for, so none will be set.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What the phone has counted lately, when there is enough of it to say. */
internal fun AppData.stepsLately(today: LocalDate): String? = healthConnect.stepHistory(today.minusDays(1), 7).takeIf { it.observedDays >= 3 }?.average
    ?.let { "Lately about ${((it / 100).toInt() * 100).toDouble().wholeNumber()} a day." }

@Composable
internal fun roomy() = LocalConfiguration.current.screenHeightDp >= 720
