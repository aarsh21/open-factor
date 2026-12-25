package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How much of a set's row each value takes: a load has the longest numbers. */
internal val SetMetric.share get() = if (isLoad) 1.3f else 1f
/** Wide enough to be tapped on the narrowest phone. */
internal const val RIR_SHARE = .88f

/** What stands over the numbers, once for every exercise. */
@Composable
internal fun SetColumns(metrics: List<SetMetric>, prefs: Preferences, targets: Boolean = false, rir: Boolean = false) = Row(
    Modifier.fillMaxWidth().padding(bottom = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Set", Modifier.width(40.dp), color = OF.muted, fontSize = 12.sp)
    if (targets) Text("Target", Modifier.width(48.dp), color = OF.muted, fontSize = 12.sp, maxLines = 1, softWrap = false)
    metrics.forEach { ColumnName(it.label(prefs.pounds, prefs.distanceImperial), it.share) }
    if (rir) ColumnName("RIR", RIR_SHARE)
    Spacer(Modifier.width(48.dp))
}

/** One line at any text size: "Reps / side" broken in three stands taller than the numbers under it. */
@Composable
private fun RowScope.ColumnName(name: String, share: Float) = Box(Modifier.weight(share), Alignment.Center) {
    FitText(name, MaterialTheme.typography.bodyLarge.copy(fontSize = 12.sp), color = OF.muted)
}

/** One number of a set, bare in its row, whether the set is being logged now or corrected later. */
@Composable
internal fun RowScope.SetCell(
    text: String, onText: (String) -> Unit, set: LoggedSet, metric: SetMetric, prefs: Preferences,
    /** What a screen reader calls it. */
    spoken: String,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
    /** Last time's value, faint while there is none of today. */
    placeholder: String? = null,
    field: KeypadField? = null,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    /** What it was before, when that is no longer what it says. */
    was: String? = null,
    invalid: Boolean = (text.isNotBlank() || set.completed) && metric.parse(text, prefs.pounds, prefs.distanceImperial) == null,
) {
    val focus = LocalFocusManager.current
    // A logged set needs every value: emptying one while correcting it shows an error, never un-logs it.
    val missing = set.completed && text.isBlank()
    KeypadTextField(
        text, onText,
        Modifier.weight(metric.share).then(modifier).semantics {
            contentDescription = spoken
            customActions = actions
            if (was != null) stateDescription = was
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
        textStyle = SetNumber,
        shape = OF.field,
        field = field,
        placeholder = placeholder,
        ink = ink,
    )
}

/** The figures of a set, as large as a narrow phone has room for. */
internal val SetNumber @Composable get() = MaterialTheme.typography.bodyLarge.copy(
    textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-.4).sp)

/** What kind of set it was, and whether it counts. The first lines of every set's menu. */
@Composable
internal fun SetKindItems(set: LoggedSet, onPick: (SetKind, warmup: Boolean) -> Unit) {
    SetKind.entries.forEach { kind -> DropdownMenuItem(
        text = { Text(kind.label) },
        trailingIcon = if (set.kind == kind && !set.warmup) { { Icon(Icons.Rounded.Check, null) } } else null,
        onClick = { onPick(kind, false) },
    ) }
    DropdownMenuItem(text = { Text(if (set.warmup) "Mark as working set" else "Mark as warm-up") }, onClick = { onPick(SetKind.STANDARD, !set.warmup) })
}

/** Only a Myo set has further parts, so any other kind takes their values away. */
internal fun losesParts(hasExtras: Boolean, kind: SetKind, warmup: Boolean) = hasExtras && (warmup || kind != SetKind.MYO)

@Composable
internal fun LosePartsDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) = ConfirmDialog(
    "Remove Myo components?", "Changing this set type removes its additional component values on both sides. The main set is kept.",
    "Change set type", onDismiss, onConfirm,
)
