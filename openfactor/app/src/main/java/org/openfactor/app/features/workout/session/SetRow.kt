package org.openfactor.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
internal fun SetRow(
    index: Int,
    set: LoggedSet,
    prefs: Preferences,
    metrics: List<SetMetric>,
    exerciseName: String,
    onChange: (LoggedSet) -> Unit,
    onComplete: () -> Boolean,
    onDelete: () -> Boolean,
    onKind: (SetKind, Boolean) -> Boolean,
    hasExtras: Boolean,
    showTargets: Boolean,
    displayNumber: Int,
    keypad: WorkoutKeypad? = null,
    /** The matching log from the last workout with this exercise, if any. */
    previous: LoggedSet? = null,
) {
    TraceRecomposition("SetRow", set.id)
    // Stable across recompositions so each field's KeypadField stays equal and unchanged fields skip.
    val latestComplete by rememberUpdatedState(onComplete)
    val stableComplete = remember { { latestComplete() } }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val repsFocus = remember { FocusRequester() }
    var panel by rememberSaveable(set.id) { mutableStateOf<SetPanel>(SetPanel.Closed) }
    // Held for the whole row: whether it can be logged depends on what every field shows.
    val typed = metrics.associateWith { metric ->
        key(metric) {
            rememberSaveable(set.id, prefs.pounds, prefs.distanceImperial, metric) {
                mutableStateOf(metric.entry(set, prefs.pounds, prefs.distanceImperial))
            }
        }
    }
    // An invalid entry is never quietly replaced by last time's value: the lifter has to fix it.
    val typo = typed.any { (metric, text) ->
        text.value.isNotBlank() && metric.parse(text.value, prefs.pounds, prefs.distanceImperial) == null
    }
    val ready = !typo && set.withLastTime(previous, metrics).canComplete(metrics)
    val repeats = !set.completed && ready && !set.canComplete(metrics)
    // Accepted hints become ordinary editable values in their fields. Until that lands the row shows
    // the logged values, so logging never flashes an empty, invalid row.
    var landed by remember(set.id) { mutableStateOf(set.completed) }
    LaunchedEffect(set.id, set.completed) {
        if (set.completed) typed.forEach { (metric, text) ->
            if (text.value.isBlank()) text.value = metric.entry(set, prefs.pounds, prefs.distanceImperial)
        }
        landed = set.completed
    }
    val spokenKind = if (set.warmup) "warmup set" else "set"
    val motionEnabled = LocalAppMotionEnabled.current
    val completionDuration = if (motionEnabled) AppMotion.State else 0
    val completionSource = remember { MutableInteractionSource() }
    val rowColor by animateColorAsState(
        if (set.completed) OF.green.copy(alpha = 0.08f) else Color.Transparent,
        tween(completionDuration, easing = AppMotion.EaseOut), label = "set completion row",
    )
    val completionColor by animateColorAsState(
        if (set.completed) OF.green else OF.elevated,
        tween(completionDuration, easing = AppMotion.EaseOut), label = "set completion surface",
    )
    val checkColor by animateColorAsState(
        if (set.completed) OF.onComplete else if (ready) MaterialTheme.colorScheme.onSurface else OF.muted,
        tween(completionDuration, easing = AppMotion.EaseOut), label = "set completion check color",
    )
    val checkScale by animateFloatAsState(
        if (set.completed || !motionEnabled) 1f else .92f,
        tween(completionDuration, easing = AppMotion.EaseOut), label = "set completion check",
    )
    val canLog = !set.completed && ready
    // With the keypad on this row, a swipe logs exactly like its Log set key; otherwise like the check button.
    val logFromRow: () -> Unit = {
        if (keypad != null && keypad.target?.setId == set.id) { if (!keypad.log()) focus.clearFocus() } else onComplete()
    }
    // Clearing focus closes the keypad, so the Undo snackbar never covers its keys.
    val swipe = rememberSetRowSwipe(canLog, logFromRow) { focus.clearFocus(); onDelete() }
    // Swipe is never the only way: TalkBack offers both actions on every control in the row.
    val rowActions = listOfNotNull(
        if (set.completed) CustomAccessibilityAction("Mark set incomplete") { onComplete() }
        else if (canLog) CustomAccessibilityAction("Log set") { logFromRow(); true } else null,
        CustomAccessibilityAction("Delete set") { swipe.delete(); true },
    )
    Row(
        Modifier.fillMaxWidth()
            .setSwipeCollapse(swipe)
            .padding(vertical = 2.dp)
            .setRowSwipe(swipe)
            .background(rowColor)
            .padding(horizontal = Gutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            TextButton(
                { panel = SetPanel.Menu },
                Modifier.width(40.dp).semantics {
                    contentDescription = "${spokenKind.replaceFirstChar { it.uppercase() }} $displayNumber options for $exerciseName"
                    customActions = rowActions
                },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(set.side?.label?.take(1) ?: if (set.warmup) "W" else "$displayNumber", color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            DropdownMenu(panel == SetPanel.Menu, { panel = SetPanel.Closed }) {
                SetKind.entries.forEach { kind -> DropdownMenuItem(
                    text = { Text(kind.label) },
                    trailingIcon = if (set.kind == kind && !set.warmup) { { Icon(Icons.Rounded.Check, null) } } else null,
                    onClick = {
                        panel = SetPanel.Closed
                        if (hasExtras && kind != SetKind.MYO) panel = SetPanel.Kind(kind, false) else onKind(kind, false)
                    },
                ) }
                DropdownMenuItem(
                    text = { Text(if (set.warmup) "Mark as working set" else "Mark as warm-up") },
                    onClick = {
                        panel = SetPanel.Closed
                        if (hasExtras) panel = SetPanel.Kind(SetKind.STANDARD, !set.warmup) else onKind(SetKind.STANDARD, !set.warmup)
                    },
                )
                metrics.firstOrNull { it.isReps }?.let { reps ->
                    val shown = typed.getValue(reps).value.ifBlank { previous?.let { reps.entry(it, prefs.pounds) }.orEmpty() }.fullReps()
                    if (reps.parse(shown, prefs.pounds) != null) DropdownMenuItem(text = { Text("Add partial reps") }, onClick = {
                        panel = SetPanel.Closed
                        // The menu gives the window back first; then the field is ready for the count.
                        scope.launch {
                            withFrameNanos { }
                            if (keypad?.startPartials(KeypadTarget(set.id, reps)) != true) {
                                typed.getValue(reps).value = "$shown+"
                                onChange(set.withTypedActual(reps, "$shown+", prefs.pounds))
                                repsFocus.requestFocus()
                            }
                        }
                    })
                }
                DropdownMenuItem(
                    text = { Text(if (set.segmentOf != null) "Remove Myo component" else "Remove set") },
                    onClick = {
                        panel = SetPanel.Closed
                        panel = SetPanel.Remove
                    },
                )
            }
        }
        if (showTargets) Text(
            set.targetDescription().takeUnless { it == "No target" } ?: "—", Modifier.width(48.dp),
            color = OF.muted, style = MaterialTheme.typography.labelSmall,
        )
        metrics.forEach { metric ->
            key(metric) {
                var entry by typed.getValue(metric)
                val text = if (set.completed && !landed && entry.isBlank()) metric.entry(set, prefs.pounds, prefs.distanceImperial) else entry
                // A logged set needs every value: emptying one while correcting it shows an error, never un-logs it.
                val missing = set.completed && text.isBlank()
                val invalid = (text.isNotBlank() || set.completed) && metric.parse(text, prefs.pounds, prefs.distanceImperial) == null
                val lastTime = previous?.let { metric.entry(it, prefs.pounds, prefs.distanceImperial) }?.takeIf { it.isNotBlank() }
                KeypadTextField(
                    text,
                    { entered ->
                        entry = entered
                        onChange(set.withTypedActual(metric, entered, prefs.pounds, prefs.distanceImperial))
                    },
                    Modifier.weight(if (metric.isLoad) 1.3f else 1f).then(if (metric.isReps && keypad == null) Modifier.focusRequester(repsFocus) else Modifier)
                        // "8+" with nothing after it is eight reps.
                        .onFocusChanged { if (!it.hasFocus && metric.isReps && entry.endsWith('+')) entry = entry.fullReps() }.semantics {
                        contentDescription = "$exerciseName $spokenKind $displayNumber ${metric.catalogName.lowercase()} (${metric.label(prefs.pounds, prefs.distanceImperial)})" +
                            (lastTime?.takeIf { text.isBlank() }?.let { ", last time $it" } ?: "")
                        customActions = rowActions
                        if (invalid) error(when {
                            missing -> "Logged set needs a value. Enter it or mark the set incomplete"
                            metric.isReps -> "Enter a whole number from 1 to 9999"
                            else -> "Enter a valid ${metric.label(prefs.pounds, prefs.distanceImperial)} value"
                        })
                    },
                    isError = invalid,
                    supportingText = if (invalid) {
                        { Text(if (missing) "Required" else if (metric.isReps) "Use 1–9999" else "Invalid value") }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (metric.isReps) KeyboardType.Number else KeyboardType.Decimal, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
                    visualTransformation = if (metric.isReps) PartialsBeside(MaterialTheme.colorScheme.onSurfaceVariant) else VisualTransformation.None,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-.4).sp),
                    shape = RoundedCornerShape(10.dp),
                    field = keypad?.let { KeypadField(it, set.id, metric, prefs, set.completed, ready, stableComplete) },
                    placeholder = lastTime?.takeIf { text.isBlank() },
                )
            }
        }
        IconButton(
            { onComplete() },
            Modifier.size(48.dp)
                .pressFeedback(completionSource, enabled = set.completed || ready)
                .padding(2.dp).background(completionColor, CircleShape)
                .semantics {
                    customActions = rowActions
                    if (repeats) stateDescription = "Logs last time's values"
                },
            enabled = set.completed || ready,
            interactionSource = completionSource,
        ) {
            Icon(
                Icons.Rounded.Check,
                if (set.completed) "Mark $spokenKind incomplete $displayNumber for $exerciseName"
                else "Complete $spokenKind $displayNumber for $exerciseName",
                modifier = Modifier.graphicsLayer { scaleX = checkScale; scaleY = checkScale },
                tint = checkColor,
            )
        }
    }
    if (panel == SetPanel.Remove) ConfirmDialog(
        "Remove set?", "This removes the set and its logged values.", "Remove",
        { panel = SetPanel.Closed }, { focus.clearFocus(); if (onDelete()) panel = SetPanel.Closed },
    )
    (panel as? SetPanel.Kind)?.let { (kind, warmup) -> ConfirmDialog(
        "Remove Myo components?", "Changing this set type removes its additional component values on both sides. The main set is kept.",
        "Change set type", { panel = SetPanel.Closed }, { if (onKind(kind, warmup)) panel = SetPanel.Closed },
    ) }
}

private sealed interface SetPanel : java.io.Serializable {
    data object Closed : SetPanel
    data object Menu : SetPanel
    data object Remove : SetPanel
    data class Kind(val kind: SetKind, val warmup: Boolean) : SetPanel
}
