package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** What a set of a finished workout can do. Every change goes to the draft; nothing here is saved. */
internal class EditedSetActions(
    /** Works on the set as the draft has it by then: two quick taps can both come before the row is drawn again. */
    val onChange: ((LoggedSet) -> LoggedSet) -> Boolean,
    /** Something was typed that is no number, or is one again. */
    val onUnread: (SetMetric, Boolean) -> Unit,
    val onRemove: () -> Boolean,
    val onKind: (SetKind, Boolean) -> Boolean,
    val onRepsLeft: () -> Unit,
    /** Goes to the first value a set still misses. */
    val onMissing: (SetMetric) -> Unit,
)

/** Knows which value is being typed, and finds the field of any other for whoever wants the cursor there. */
internal class EditedFields {
    var current by mutableStateOf<EditedValue?>(null)
    /** The cursor can stay in a field after the keyboard is gone, and then nobody is typing. */
    var keyboard by mutableStateOf(true)
    val typing get() = current.takeIf { keyboard }
    private val rows = HashMap<String, SetRowSwipeState>()
    fun enter(row: String, swipe: SetRowSwipeState) { rows[row] = swipe }
    fun leave(row: String) { rows -= row }
    /** A set still on its way out is out, for whoever cannot wait for it. */
    fun finishRemovals(): Boolean = rows.values.filter { it.leaving }.map { it.onDelete() }.all { it }
    private val fields = HashMap<EditedValue, FocusRequester>()
    fun requester(value: EditedValue) = fields.getOrPut(value) { FocusRequester() }
    fun focus(value: EditedValue): Boolean = fields[value]?.let { runCatching { it.requestFocus() }.isSuccess } == true
}

/** On the keypad a set needs a name nobody else has. */
internal fun EditedValue.keypadTarget() = KeypadTarget("$entryId/$setId", metric)

/**
 * The same row as in a running workout, only quieter: that a set was done is not news here, so it is a tick without a
 * disc or a stripe. A number that is no longer what was saved takes the colour of training.
 */
@Composable
internal fun EditedSetRow(
    entryId: String, set: LoggedSet, saved: LoggedSet?, metrics: List<SetMetric>, prefs: Preferences,
    /** "Barbell Bench Press Set 2 · Left". */
    spoken: String, mark: String, showRir: Boolean, hasExtras: Boolean,
    keypad: WorkoutKeypad?, next: EditedValue?, fields: EditedFields, actions: EditedSetActions,
) {
    TraceRecomposition("EditedSetRow", set.id)
    val scope = rememberCoroutineScope()
    var panel by rememberSaveable(set.id) { mutableStateOf<EditedSetPanel>(EditedSetPanel.Closed) }
    val typed = metrics.associateWith { metric -> key(metric) {
        rememberSaveable(set.id, prefs.pounds, prefs.distanceImperial, metric) { mutableStateOf(metric.shown(set, prefs.pounds, prefs.distanceImperial)) }
    } }
    // Only a set that never had all its numbers completes itself. Whoever says it was done, or was not, is right.
    var unfilled by rememberSaveable(set.id) { mutableStateOf(listOfNotNull(set, saved).none { it.completed || it.canComplete(metrics) }) }
    fun unread(metric: SetMetric, text: String) = text.isNotBlank() && metric.parse(text, prefs.pounds, prefs.distanceImperial) == null &&
        text.trim() != saved?.let { metric.shown(it, prefs.pounds, prefs.distanceImperial) }
    // A row can come back with what was typed into it, after Undo of a whole exercise.
    LaunchedEffect(set.id) { metrics.forEach { actions.onUnread(it, unread(it, typed.getValue(it).value)) } }
    fun type(metric: SetMetric, text: String) {
        val field = typed.getValue(metric)
        val before = field.value
        field.value = text
        // A number that could not be kept is not shown as if it were.
        if (!actions.onChange { it.withCorrected(metric, text, metrics, prefs.pounds, prefs.distanceImperial, saved, unfilled) }) field.value = before
        actions.onUnread(metric, unread(metric, field.value))
    }
    val ready = set.canComplete(metrics)
    // Nobody rates a warm-up, but one that came with a rating keeps it.
    val rated = !set.warmup || set.rir != null
    fun mark(done: Boolean): Boolean {
        val missing = metrics.firstOrNull { metric -> metric.value(set)?.let(metric::valid) != true }
        if (done && missing != null) { unfilled = true; actions.onMissing(missing) } else { unfilled = false; actions.onChange { it.copy(completed = done) } }
        return true
    }
    val latestMark by rememberUpdatedState(::mark)
    val log = remember { { latestMark(true) } }
    val swipe = rememberSetRowSwipe(!set.completed && ready, { mark(true) }, actions.onRemove)
    DisposableEffect(swipe, entryId, set.id) { fields.enter("$entryId/${set.id}", swipe); onDispose { fields.leave("$entryId/${set.id}") } }
    val rowActions = listOf(CustomAccessibilityAction("Delete set") { swipe.delete(); true })
    Row(
        Modifier.fillMaxWidth().setSwipeCollapse(swipe).setRowSwipe(swipe).background(OF.background).padding(horizontal = Gutter),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            TextButton({ panel = EditedSetPanel.Menu }, Modifier.width(40.dp).semantics { contentDescription = "Options for $spoken"; customActions = rowActions },
                contentPadding = PaddingValues(0.dp)) {
                Text(mark, color = OF.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            DropdownMenu(panel == EditedSetPanel.Menu, { panel = EditedSetPanel.Closed }) {
                SetKindItems(set) { kind, warmup ->
                    panel = if (losesParts(hasExtras, kind, warmup)) EditedSetPanel.Kind(kind, warmup) else { actions.onKind(kind, warmup); EditedSetPanel.Closed }
                }
                metrics.firstOrNull { it.isReps }?.let { reps ->
                    val full = typed.getValue(reps).value.fullReps()
                    if (reps.parse(full, prefs.pounds) != null && !typed.getValue(reps).value.hasPartials()) DropdownMenuItem(text = { Text("Add partial reps") }, onClick = {
                        panel = EditedSetPanel.Closed
                        // The menu gives the window back first; then the field is ready for the count.
                        scope.launch {
                            withFrameNanos { }
                            val value = EditedValue(entryId, set.id, reps)
                            if (keypad?.startPartials(value.keypadTarget()) != true) { type(reps, "$full+"); fields.focus(value) }
                        }
                    })
                    if (rated) DropdownMenuItem(text = { Text("Reps left") }, onClick = { panel = EditedSetPanel.Closed; actions.onRepsLeft() })
                }
                DropdownMenuItem(text = { Text(if (set.segmentOf != null) "Remove Myo component" else "Remove set") }, onClick = { panel = EditedSetPanel.Closed; swipe.delete() })
            }
        }
        metrics.forEachIndexed { index, metric -> key(metric) {
            val text = typed.getValue(metric).value
            val value = EditedValue(entryId, set.id, metric)
            val before = saved?.let { metric.shown(it, prefs.pounds, prefs.distanceImperial) }.orEmpty()
            val changed = metric.shown(set, prefs.pounds, prefs.distanceImperial) != before
            // An emptied field is on its way to its new number, and only wrong once it is left.
            // "+3" was saved without full reps, and is only wrong where they are needed.
            val typing = fields.typing == value
            val wrong = (text.isNotBlank() || !typing) && metric.parse(text, prefs.pounds, prefs.distanceImperial) == null && (set.completed || text != metric.shown(set, prefs.pounds, prefs.distanceImperial))
            SetCell(
                text, { type(metric, it) }, set, metric, prefs, "Edit $spoken ${metric.catalogName}" + if (metric.isReps) "" else " (${metric.label(prefs.pounds, prefs.distanceImperial)})",
                Modifier.focusRequester(fields.requester(value)).onFocusChanged {
                    if (it.hasFocus) fields.current = value else if (fields.current == value) fields.current = null
                    // Left behind, a number reads as it will be saved: "8+" is eight reps and "050" is fifty.
                    val left = typed.getValue(metric).value
                    if (!it.hasFocus && metric.parse(left, prefs.pounds, prefs.distanceImperial) != null)
                        typed.getValue(metric).value = metric.shown(LoggedSet().withTypedActual(metric, left, prefs.pounds, prefs.distanceImperial), prefs.pounds, prefs.distanceImperial)
                },
                rowActions,
                field = keypad?.let {
                    KeypadField(it, value.keypadTarget().setId, metric, prefs, set.completed, ready, log,
                        if (index < metrics.lastIndex) value.copy(metric = metrics[index + 1]).keypadTarget() else next?.keypadTarget())
                },
                ink = if (changed && !wrong && !typing) OF.accent else if (set.completed) MaterialTheme.colorScheme.onSurface else OF.muted,
                was = if (changed && before.isNotEmpty()) "was $before" else null,
                invalid = wrong,
            )
        } }
        if (metrics.isEmpty()) Spacer(Modifier.weight(1f))
        if (showRir && !rated) Spacer(Modifier.weight(RIR_SHARE))
        else if (showRir) Box(
            Modifier.weight(RIR_SHARE).heightIn(min = 48.dp).clip(OF.field).clickable(onClickLabel = "Change", role = Role.Button, onClick = actions.onRepsLeft)
                .semantics { contentDescription = "$spoken reps left: ${set.rir ?: "not noted"}" },
            contentAlignment = Alignment.Center,
        ) {
            Text(set.rir?.toString() ?: "—", color = if (set.rir != saved?.rir) OF.accent else OF.muted, maxLines = 1, style = SetNumber.copy(fontWeight = FontWeight.Medium))
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape).toggleable(set.completed, role = Role.Checkbox) { mark(it) }
                .semantics { contentDescription = "$spoken completed"; customActions = rowActions }.padding(4.dp)
                .background(if (set.completed) OF.background else OF.elevated, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = if (set.completed) OF.green else OF.muted) }
    }
    (panel as? EditedSetPanel.Kind)?.let { (kind, warmup) -> LosePartsDialog({ panel = EditedSetPanel.Closed }) { if (actions.onKind(kind, warmup)) panel = EditedSetPanel.Closed } }
}

private sealed interface EditedSetPanel : java.io.Serializable {
    data object Closed : EditedSetPanel
    data object Menu : EditedSetPanel
    data class Kind(val kind: SetKind, val warmup: Boolean) : EditedSetPanel
}
