package org.openfactor.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(OF.card).border(0.5.dp, OF.line, shape), content = content)
}

@Composable
internal fun SectionLabel(text: String, action: String? = null, enabled: Boolean = true, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Eyebrow(text, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
        if (action != null) TextButton(onAction, enabled = enabled) { Text(action, color = OF.muted) }
    }
}

@Composable
internal fun Metric(label: String, value: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Eyebrow(label)
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun StatusHeader(health: SyncHealth, title: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StatusLight(health)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (detail.isNotEmpty()) Text(detail, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A single indicator lamp. It breathes only while work is actually in flight; the label carries the meaning. */
@Composable
private fun StatusLight(health: SyncHealth) {
    val color = when (health) {
        SyncHealth.OFF -> OF.muted
        SyncHealth.SYNCING, SyncHealth.PENDING -> OF.accent
        SyncHealth.PROBLEM -> MaterialTheme.colorScheme.error
        SyncHealth.REVIEW -> OF.palette.warning
        SyncHealth.CURRENT -> OF.complete
    }
    val active = health == SyncHealth.SYNCING && LocalAppMotionEnabled.current
    val pulse = if (active) {
        val breathing = rememberInfiniteTransition(label = "sync light")
        breathing.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = AppMotion.EaseOut), RepeatMode.Restart), "sync halo")
    } else null
    Canvas(Modifier.size(28.dp)) {
        val core = 5.dp.toPx()
        drawCircle(color.copy(alpha = .16f), radius = 11.dp.toPx())
        pulse?.let { drawCircle(color.copy(alpha = .35f * (1f - it.value)), radius = core + (14.dp.toPx() - core) * it.value) }
        if (health == SyncHealth.OFF) drawCircle(color, radius = core, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        else drawCircle(color, radius = core)
    }
}

@Composable
internal fun Fact(icon: ImageVector, text: String, last: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = OF.muted)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 50.dp), thickness = 0.5.dp, color = OF.line)
}

@Composable
internal fun ListRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    last: Boolean,
    tint: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.actionRow(onClick = onClick) else Modifier)
            .heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (tint == Color.Unspecified) OF.muted else tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = tint, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = OF.muted, style = MaterialTheme.typography.bodySmall)
        }
        Box(Modifier.padding(end = 8.dp), contentAlignment = Alignment.Center) { trailing() }
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 52.dp), thickness = 0.5.dp, color = OF.line)
}

@Composable
internal fun Tag(text: String) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50)).background(OF.elevated).padding(horizontal = 10.dp, vertical = 5.dp),
        style = MaterialTheme.typography.labelMedium, maxLines = 1,
    )
}

/** Errors arrive in place and always carry words; the layout below glides instead of jumping. */
@Composable
internal fun ErrorNotice(error: String?) {
    val motion = LocalAppMotionEnabled.current
    // Keep the last message readable while the notice collapses.
    var shown by remember { mutableStateOf(error.orEmpty()) }
    if (error != null) shown = error
    AnimatedVisibility(
        error != null,
        enter = if (motion) fadeIn(tween(AppMotion.State)) + expandVertically(tween(AppMotion.State, easing = AppMotion.EaseOut)) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(AppMotion.Quick)) + shrinkVertically(tween(AppMotion.State, easing = AppMotion.EaseOut)) else ExitTransition.None,
    ) {
        val shape = RoundedCornerShape(12.dp)
        val color = MaterialTheme.colorScheme.error
        Row(
            Modifier.fillMaxWidth().clip(shape).background(color.copy(alpha = .10f)).border(0.5.dp, color.copy(alpha = .45f), shape)
                .padding(14.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.ErrorOutline, "Error", Modifier.size(20.dp), tint = color)
            Text(shown, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The primary action keeps its place and color while it works, so the screen does not flicker to disabled gray. */
@Composable
internal fun BusyAction(
    text: String,
    busyText: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Button(
        { if (!busy) onClick() },
        Modifier.fillMaxWidth().heightIn(min = 52.dp).pressFeedback(interactions, enabled && !busy)
            .semantics { if (busy) stateDescription = busyText },
        interactionSource = interactions,
        enabled = enabled || busy,
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        else if (icon != null) Icon(icon, null, Modifier.size(20.dp))
        if (busy || icon != null) Spacer(Modifier.width(10.dp))
        Text(if (busy) busyText else text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun SyncField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    imeAction: ImeAction,
    onIme: () -> Unit,
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    autofill: ContentType? = null,
    isError: Boolean = false,
    supporting: String? = null,
    transformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value, onChange,
        Modifier.fillMaxWidth().semantics { if (autofill != null) contentType = autofill },
        enabled = enabled,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = OF.muted) } },
        supportingText = supporting?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        visualTransformation = transformation,
        trailingIcon = trailing,
        shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            keyboardType = keyboard, imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onNext = { onIme() }, onDone = { onIme() }),
    )
}
