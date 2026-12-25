package org.openfactor.app

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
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
import kotlin.math.roundToInt

/** One half of the app, as a plane it fills when chosen and a stripe on the edge when not. */
@Composable
internal fun PlaneRow(
    plane: () -> Rect, onPlane: Color, eyebrow: String, title: String, detail: String, icon: ImageVector?, filledIcon: ImageVector?,
    filled: Boolean, modifier: Modifier = Modifier, headline: (@Composable (Color) -> Unit)? = null,
) = OnPlane(plane, onPlane, MaterialTheme.colorScheme.onSurface, modifier.fillMaxSize()) { ink ->
    Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 20.dp).padding(vertical = 14.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (eyebrow.isNotEmpty()) Text(eyebrow, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (headline != null) headline(ink) else FitText(title, PosterTitle.copy(fontSize = 68.sp), color = ink)
            if (detail.isNotEmpty()) Text(detail, color = ink, style = MaterialTheme.typography.bodyMedium)
        }
        (if (filled) filledIcon else icon)?.let { Icon(it, null, Modifier.padding(start = 12.dp, bottom = 2.dp).size(32.dp), tint = ink) }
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
                        Box(Modifier.padding(top = 6.dp, bottom = 12.dp), contentAlignment = Alignment.BottomCenter) {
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

/** Reads upwards, the way a spine does, and gets smaller before a letter would be cut. */
private fun Modifier.upright() = layout { measurable, constraints ->
    val text = measurable.measure(Constraints())
    val scale = if (constraints.hasBoundedHeight) (constraints.maxHeight / text.width.coerceAtLeast(1).toFloat()).coerceAtMost(1f) else 1f
    val wide = (text.height * scale).roundToInt()
    val high = (text.width * scale).roundToInt()
    layout(wide, high) {
        text.placeWithLayer((wide - text.width) / 2, (high - text.height) / 2) { rotationZ = -90f; scaleX = scale; scaleY = scale }
    }
}
