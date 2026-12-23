package org.openfactor.app

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.format.TextStyle

/** One half of the app, as a plane it fills when chosen and a stripe on the edge when not. */
@Composable
internal fun PlaneRow(
    plane: () -> Rect, onPlane: Color, eyebrow: String, title: String, detail: String, icon: ImageVector, filledIcon: ImageVector,
    filled: Boolean, modifier: Modifier = Modifier, headline: (@Composable (Color) -> Unit)? = null,
) = OnPlane(plane, onPlane, MaterialTheme.colorScheme.onSurface, modifier.fillMaxSize()) { ink ->
    Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 20.dp).padding(vertical = 14.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (eyebrow.isNotEmpty()) Text(eyebrow, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (headline != null) headline(ink) else FitText(title, PosterTitle.copy(fontSize = 68.sp), color = ink)
            if (detail.isNotEmpty()) Text(detail, color = ink, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(if (filled) filledIcon else icon, null, Modifier.padding(start = 12.dp, bottom = 2.dp).size(32.dp), tint = ink)
    }
}

/** What this person came for. Touching a half floods it with its colour. */
@Composable
internal fun ChooseStep(stage: SetupStage, draft: ProfileSetupDraft, onChange: (ProfileSetupDraft) -> Unit, modifier: Modifier) {
    val feel = LocalFeel.current
    @Composable
    fun ColumnScope.half(name: String, detail: String, on: Boolean, plane: () -> Rect, ink: Color, change: (Boolean) -> ProfileSetupDraft) =
        PlaneRow(plane, ink, "", name, detail, Icons.Rounded.Add, Icons.Rounded.Check, on, Modifier.weight(1f)
            .toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Checkbox) { feel.play(Touch.KEY); onChange(change(it)) })
    Column(modifier) {
        half("Training", "Sets, rest and records", draft.trains, stage::trainingPlane, MaterialTheme.colorScheme.onPrimary) { draft.copy(trains = it) }
        half("Food", "From roti to ragi mudde", draft.eats, { stage.food.value }, OF.onFood) { draft.copy(eats = it) }
    }
}

/** The week as seven strips. Tap a day, or draw across several; the plan writes itself on the ones that stand. */
@Composable
internal fun WeekStep(stage: SetupStage, draft: ProfileSetupDraft, named: Boolean, onChange: (ProfileSetupDraft) -> Unit, modifier: Modifier) {
    val feel = LocalFeel.current
    val latest by rememberUpdatedState(draft)
    val change by rememberUpdatedState(onChange)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val names = remember(draft.days) { starterWeek(draft.days)?.days ?: List(7) { null } }
    val locale = LocalConfiguration.current.locales[0]
    fun set(day: Int, on: Boolean) {
        if (day in latest.days == on) return
        feel.play(Touch.KEY)
        change(latest.withDays(if (on) latest.days + day else latest.days - day))
    }
    Column(modifier) {
        Row(Modifier.weight(1f).fillMaxWidth().planeHere(stage, draft.step == SetupStep.WEEK).pointerInput(rtl) {
            fun dayAt(x: Float) = (x / size.width * 7).toInt().coerceIn(0, 6).let { if (rtl) 6 - it else it }
            var paint = true
            detectHorizontalDragGestures(onDragStart = { start -> dayAt(start.x).let { paint = it !in latest.days; set(it, paint) } }) { at, _ -> set(dayAt(at.position.x), paint) }
        }) {
            repeat(7) { day ->
                val on = day in draft.days
                val workout = names[day]?.name
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()
                    .toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Checkbox) { set(day, it) }
                    .semantics { contentDescription = DayOfWeek.of(day + 1).getDisplayName(TextStyle.FULL, locale); stateDescription = if (!on) "Rest" else workout.takeIf { named } ?: "Training" }) {
                    val size = with(LocalDensity.current) { (maxWidth * .6f).coerceAtMost(40.dp).toSp() }
                    if (named && workout != null) OnPlane({ stage.training[day].value }, MaterialTheme.colorScheme.onPrimary, Color.Transparent, Modifier.fillMaxSize()) { ink ->
                        Box(Modifier.padding(bottom = 12.dp), contentAlignment = Alignment.BottomCenter) {
                            Text(workout, Modifier.clearAndSetSemantics { }.upright(), color = ink, maxLines = 1, softWrap = false,
                                style = PosterTitle.copy(fontSize = size, letterSpacing = 0.sp))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics { }) {
            repeat(7) { day ->
                Box(Modifier.weight(1f).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                    FitText(DayOfWeek.of(day + 1).getDisplayName(TextStyle.SHORT, locale), MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
                        color = if (day in draft.days) MaterialTheme.colorScheme.onSurface else OF.muted)
                }
            }
        }
    }
}

/** Reads upwards, the way a spine does. */
private fun Modifier.upright() = layout { measurable, constraints ->
    val text = measurable.measure(Constraints(maxWidth = constraints.maxHeight))
    layout(text.height, text.width) {
        text.placeWithLayer((text.height - text.width) / 2, (text.width - text.height) / 2) { rotationZ = -90f }
    }
}

/** A set and two rotis to try the real gesture on. Kept in memory only: practice is never history. */
@Stable
internal class Practice {
    var set by mutableStateOf(false)
    var food by mutableStateOf(false)
    /** How far a finger has pulled each stripe, 0 to 1. */
    var setPull by mutableFloatStateOf(0f)
    var foodPull by mutableFloatStateOf(0f)
    var held by mutableStateOf(false)
    /** Changes when a finger lets go, so the stripe travels home instead of jumping. */
    var released by mutableIntStateOf(0)
    fun done(draft: ProfileSetupDraft) = (set || !draft.trains) && (food || !draft.eats)
}

@Composable
internal fun PracticeStep(stage: SetupStage, draft: ProfileSetupDraft, practice: Practice, modifier: Modifier) = Column(modifier) {
    if (draft.trains) PracticeRow(stage::trainingPlane, MaterialTheme.colorScheme.onPrimary, "Bench press", if (draft.pounds) "95 lb × 8" else "40 kg × 8",
        "Swipe right, or tap", "Log the practice set", practice.set, practice, { practice.setPull = it }, { practice.setPull }) { practice.set = it }
    if (draft.eats) PracticeRow({ stage.food.value }, OF.onFood, "Lunch", "2 rotis",
        "Tap", "Log the practice rotis", practice.food, practice, { practice.foodPull = it }, { practice.foodPull }) { practice.food = it }
}

@Composable
private fun ColumnScope.PracticeRow(
    plane: () -> Rect, ink: Color, eyebrow: String, title: String, how: String, label: String, logged: Boolean, practice: Practice,
    pull: (Float) -> Unit, pulled: () -> Float, onLog: (Boolean) -> Unit,
) {
    val feel = LocalFeel.current
    val flick = with(LocalDensity.current) { 420.dp.toPx() }
    val way = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    var width by remember { mutableIntStateOf(1) }
    fun log(on: Boolean) { pull(0f); onLog(on); feel.play(if (on) Touch.LOGGED else Touch.UNDONE) }
    PlaneRow(plane, ink, eyebrow, title, if (logged) "Logged" else how, if (how == "Tap") Icons.Rounded.Add else Icons.AutoMirrored.Rounded.ArrowForward, Icons.Rounded.Check, logged,
        Modifier.weight(1f)
            .layout { measurable, constraints -> measurable.measure(constraints).let { width = it.width.coerceAtLeast(1); layout(it.width, it.height) { it.place(0, 0) } } }
            .draggable(rememberDraggableState { pull((pulled() + it * way / width).coerceIn(0f, 1f)) }, Orientation.Horizontal, enabled = !logged,
                onDragStarted = { practice.held = true },
                // A flick counts however short it was.
                onDragStopped = { speed ->
                    practice.held = false
                    practice.released++
                    if (pulled() > .42f || speed * way > flick) log(true) else pull(0f)
                })
            .toggleable(logged, remember { MutableInteractionSource() }, null) { log(it) }
            .clearAndSetSemantics {
                contentDescription = label; role = Role.Button; stateDescription = if (logged) "Logged" else "Not logged"
                onClick(null) { log(!logged); true }
            })
}
