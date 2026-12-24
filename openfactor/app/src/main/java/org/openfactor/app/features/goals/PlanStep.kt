package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Double.said(pounds: Boolean, decimals: Int = 0) = bodyWeightNumber(pounds, decimals) + if (pounds) " lb" else " kg"
private fun paceSaid(pace: Double, pounds: Boolean) = pace.said(pounds, 2)

/** What it comes to, as a headline: where someone will be, and when. */
internal fun ProfileSetupDraft.planTitle(today: LocalDate): String {
    val planner = planner() ?: return "Your goal"
    if (ownKcal != null && plannedPace(planner) == null) return "Your goal"
    val target = plannedTarget(planner) ?: return if (heldUp(planner)) "Your goal" else "Stay at ${planner.weightKg.said(pounds, 1)}"
    val then = arrival(planner.weightKg, target, plannedPace(planner)!!, today)
    return "${target.said(pounds)} in " + then.format(DateTimeFormatter.ofPattern(if (then < today.plusMonths(11)) "MMMM" else "MMM yyyy"))
}

/** A small body can use less than the lowest goal. Eating that is not staying the same, so it is not called that. */
private fun ProfileSetupDraft.heldUp(planner: GoalPlanner) = plannedPace(planner) == null && planner.goal(plannedAim(planner), null).change > 0

internal fun ProfileSetupDraft.planLine(today: LocalDate): String {
    val planner = planner() ?: return ""
    if (ownKcal != null && plannedPace(planner) == null) return "You use about ${planner.need.total.toDouble().wholeNumber()} a day."
    val target = plannedTarget(planner)
    val pace = plannedPace(planner)
    return when {
        target != null && pace != null -> "About ${arrival(planner.weightKg, target, pace, today).format(DateTimeFormatter.ofPattern("d MMM"))}, at ${paceSaid(pace, pounds)} a week."
        aim != BodyAim.LOSE && planner.weightKg < planner.lightest -> "That’s light for your height, so it’s worth asking a doctor."
        aim != BodyAim.LOSE && heldUp(planner) -> "The lowest goal set here. It’s a little more than you use."
        aim != BodyAim.LOSE -> "Eating what you use."
        planner.targets(BodyAim.LOSE, pounds) == null -> "That’s already light for your height. To go lower, talk to a doctor."
        else -> "Eating less than this is one for a doctor or dietitian."
    }
}

/**
 * The weeks ahead as the plane's own edge: it starts at today's weight and comes to rest at the one aimed for. Pull the
 * edge to aim elsewhere, or choose a pace and watch the day it arrives come nearer. The number under it answers at once.
 */
@Composable
internal fun PlanStep(stage: SetupStage, draft: ProfileSetupDraft, onPreview: (ProfileSetupDraft) -> Unit, onChange: (ProfileSetupDraft) -> Unit, modifier: Modifier) {
    val planner = draft.planner() ?: return
    val aim = draft.plannedAim(planner)
    val goal = draft.calorieGoal() ?: return
    val target = draft.plannedTarget(planner)
    val pace = draft.plannedPace(planner)
    val paces = planner.paces(aim, draft.pounds)
    val range = planner.targets(aim, draft.pounds)
    val feel = LocalFeel.current
    val now by rememberUpdatedState(draft)
    val preview by rememberUpdatedState(onPreview)
    val change by rememberUpdatedState(onChange)
    val ink = OF.onFood
    val density = LocalDensity.current
    var panel by rememberSaveable { mutableStateOf(GoalPanel.NONE) }
    /** Between two whole kilograms while a finger holds the edge. */
    var held by remember { mutableStateOf<Double?>(null) }
    var words by remember { mutableIntStateOf(0) }
    BoxWithConstraints(modifier) {
        val scale = density.fontScale
        val head = 44.dp * scale
        // The edge has whatever the words on the plane leave it.
        val foot = with(density) { words.toDp() } + if (roomy()) 40.dp else 10.dp
        val play = (maxHeight - head - foot).coerceAtLeast(24.dp)
        val far = range?.let { if (aim == BodyAim.LOSE) it.start else it.endInclusive } ?: planner.weightKg
        val kgPerPx = if (range == null) 0.0 else abs(far - planner.weightKg) / with(density) { play.toPx() }
        // Never so quick that a kilogram slips past the finger.
        val perPx = minOf(kgPerPx, (if (draft.pounds) GoalPlanner.KG_PER_LB else 1.0) / with(density) { 7.dp.toPx() })
        val away = if (target == null || range == null) 0f else (abs((held ?: target) - planner.weightKg) / abs(far - planner.weightKg)).toFloat()
        val whole = maxHeight
        val top = head / whole
        val line = when (if (target == null) BodyAim.HOLD else aim) {
            BodyAim.HOLD -> Slope(top + play / whole * .4f, top + play / whole * .4f, .6f)
            BodyAim.LOSE -> Slope(top, top + play / whole * away, .6f)
            BodyAim.GAIN -> Slope(top + play / whole, top + play / whole * (1 - away), .6f)
        }.let { if (pace == null) it else it.copy(knee = (.86 * paces.first() / pace).toFloat().coerceIn(.26f, .95f)) }
        SideEffect { stage.line = line }
        fun aimAt(kg: Double) { held = kg; val next = now.copy(targetKg = kg); if (next.plannedTarget(planner) != now.plannedTarget(planner)) { feel.play(Touch.KEY); preview(next) } }
        Box(Modifier.fillMaxSize().then(if (range == null || target == null) Modifier else Modifier
            .draggable(rememberDraggableState { by -> aimAt(((held ?: target) - by * perPx).coerceIn(range)) }, Orientation.Vertical,
                onDragStarted = { held = target; stage.held = true },
                onDragStopped = {
                    val released = now.copy(targetKg = held ?: now.targetKg)
                    stage.held = false
                    held = null
                    change(released.copy(targetKg = released.plannedTarget(planner)))
                })
            .semantics {
                contentDescription = "Weight to aim for"; stateDescription = target.said(draft.pounds)
                progressBarRangeInfo = ProgressBarRangeInfo(target.toFloat(), range.start.toFloat()..range.endInclusive.toFloat(),
                    // One kilogram or pound at a time, so that a screen reader can move it at all.
                    (((range.endInclusive - range.start) / (if (draft.pounds) GoalPlanner.KG_PER_LB else 1.0)).roundToInt() - 1).coerceAtLeast(0))
                setProgress { to -> change(now.copy(targetKg = now.movedTarget(planner, to.toDouble()))); true }
            })) {
            EdgeLabel(stage, planner.weightKg.said(draft.pounds, 1), false)
            if (target != null) EdgeLabel(stage, target.said(draft.pounds), true)
            if (target != null) Grip(stage, ink)
            Row(Modifier.align(Alignment.BottomStart).onSizeChanged { words = it.height }.padding(start = 28.dp, end = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null) { panel = GoalPanel.OWN }
                    .clearAndSetSemantics { contentDescription = "${goal.kcal} kilocalories and ${goal.protein} grams of protein a day"; liveRegion = LiveRegionMode.Polite }) {
                    FitText(rolling(goal.kcal, goal.need.total).toDouble().wholeNumber(), bigFigure(if (roomy()) 104.sp else 80.sp), color = ink)
                    Text("kcal a day, ${goal.protein} g protein", color = ink, style = MaterialTheme.typography.titleMedium)
                }
                Column {
                    IconButton({ panel = GoalPanel.OWN }) { Icon(Icons.Outlined.Edit, "Type your own calories", tint = ink) }
                    IconButton({ panel = GoalPanel.RECEIPT }) { Icon(Icons.Outlined.Info, "How it adds up", tint = ink) }
                }
            }
        }
    }
    // Someone's own number has no pace of its own here, and choosing one is the way back.
    if (paces.size > 1) SegmentedChoice(paces.map { it to paceSaid(it, draft.pounds) }, pace.takeIf { draft.ownKcal == null }, { change(now.copy(paceKg = it, ownKcal = null)) },
        Modifier.padding(horizontal = Gutter).padding(top = 14.dp).fillMaxWidth(), description = { "$it a week" })
    if (panel == GoalPanel.RECEIPT) GoalReceipt(draft, goal, pace) { panel = GoalPanel.NONE }
    if (panel == GoalPanel.OWN) OwnCaloriesSheet(goal.kcal, planner.need.total, planner.least, worked = now.copy(ownKcal = null).calorieGoal()?.kcal.takeIf { draft.ownKcal != null }, { panel = GoalPanel.NONE }) { own ->
        panel = GoalPanel.NONE
        change(now.copy(ownKcal = own))
    }
}

/** Starts at what the body uses and runs to the goal, once. After that it only follows what is changed. */
@Composable
private fun rolling(to: Int, from: Int): Int {
    val motion = LocalAppMotionEnabled.current
    var seen by rememberSaveable { mutableStateOf(false) }
    val shown = remember { Animatable(if (seen || !motion) to.toFloat() else from.toFloat()) }
    LaunchedEffect(to, motion) {
        if (!motion) shown.snapTo(to.toFloat())
        else if (seen) shown.animateTo(to.toFloat(), tween(AppMotion.Enter, easing = AppMotion.EaseOut))
        else { seen = true; shown.animateTo(to.toFloat(), tween(900, AppMotion.Surface, AppMotion.EaseOut)) }
    }
    return shown.value.roundToInt()
}

/** The same mark a sheet has: this edge can be pulled. */
@Composable
private fun Grip(stage: SetupStage, ink: Color) = Spacer(Modifier.fillMaxSize().drawBehind {
    val size = Size(32.dp.toPx(), 4.dp.toPx())
    val x = this.size.width - Gutter.toPx() - size.width
    drawRoundRect(ink.copy(alpha = .45f), Offset(if (layoutDirection == LayoutDirection.Rtl) this.size.width - x - size.width else x, stage.slope.value.end * this.size.height + 9.dp.toPx()), size, CornerRadius(size.height / 2))
})

/** Rides on the edge, at its start or its end, and keeps clear of it however steep it gets. */
@Composable
private fun EdgeLabel(stage: SetupStage, text: String, end: Boolean) =
    Text(text, Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
        val words = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val margin = Gutter.roundToPx()
            val from = if (end) constraints.maxWidth - margin - words.width else margin
            val line = stage.slope.value
            val edge = minOf(line.at(from.toFloat() / constraints.maxWidth), line.at((from + words.width).toFloat() / constraints.maxWidth)) * constraints.maxHeight
            words.placeRelative(from, (edge - words.height - 6.dp.toPx()).roundToInt().coerceAtLeast(0))
        }
    }, style = MaterialTheme.typography.titleLarge, maxLines = 1)

/** Where the number comes from, added up like a bill. */
@Composable
private fun GoalReceipt(draft: ProfileSetupDraft, goal: CalorieGoal, pace: Double?, onClose: () -> Unit) = FoodSheet(onClose) {
    @Composable
    fun line(name: String, kcal: Int, sign: Boolean = true, strong: Boolean = false) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f).padding(end = 12.dp), style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
        Text((if (!sign) "" else if (kcal < 0) "− " else "+ ") + abs(kcal).toDouble().wholeNumber(), style = (if (strong) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge).copy(fontFeatureSettings = "tnum"))
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text("How it adds up", Modifier.semantics { heading() }.padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall)
        line("Your body at rest", goal.need.rest, sign = false)
        line(when (draft.day) { DayKind.SITTING -> "A day of mostly sitting"; DayKind.STANDING -> "A day on your feet"; DayKind.LABOUR -> "A day of heavy work" }, goal.need.day)
        line("${draft.steps.toDouble().wholeNumber()} steps", goal.need.walking)
        if (goal.need.training > 0) line(counted(draft.weeklyGoal, "workout") + " a week", goal.need.training)
        if (goal.change != 0) line(when {
            draft.ownKcal != null -> "To your own number"
            pace == null -> "The lowest goal set here"
            goal.change < 0 -> "To lose ${paceSaid(pace, draft.pounds)} a week"
            else -> "To gain ${paceSaid(pace, draft.pounds)} a week"
        }, goal.change)
        Spacer(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(.5.dp).background(OF.line))
        line("A day, in kcal", goal.kcal, sign = false, strong = true)
        Text("${if (draft.gender == ProfileGender.MAN || draft.gender == ProfileGender.WOMAN) "" else "At rest is half way between a woman’s number and a man’s. "}A good estimate, though bodies differ by a tenth or so. If you’re pregnant, breastfeeding or managing a condition, use the number your doctor or dietitian gave you.",
            Modifier.padding(top = 12.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

private enum class GoalPanel { NONE, OWN, RECEIPT }
