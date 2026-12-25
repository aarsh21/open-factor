package org.openfactor.app

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A small, quiet label above a group or a value, in sentence case. */
@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = OF.muted) {
    Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2)
}

@Composable
fun RoundAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(onClick, Modifier.size(48.dp).pressFeedback(interactions), interactionSource = interactions) {
        Icon(icon, description, (if (icon == Icons.Rounded.Settings) Modifier.updateDot() else Modifier).size(24.dp))
    }
}

/** Set around the root pages while Food holds the place Settings has in the bar. */
internal val LocalOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun PageHeading(
    title: String,
    back: (() -> Unit)? = null,
    displayTitle: Boolean = back == null,
    compact: Boolean = false,
    /** What a screen reader hears instead of [title], when the title is shortened for the eye. */
    spoken: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val display = AppFonts.serif
    Row(
        // The page's own colour: a heading is type and space, not a band with an edge to notice.
        Modifier.fillMaxWidth().background(OF.background).padding(
            start = if (compact) 4.dp else if (back != null) 6.dp else 18.dp,
            end = if (compact) 4.dp else 8.dp,
            top = if (compact) 4.dp else 14.dp, bottom = if (compact) 4.dp else 10.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 2.dp),
    ) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(
            title,
            Modifier.weight(1f).semantics { heading(); if (spoken != null) contentDescription = spoken },
            style = if (displayTitle) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge,
            fontFamily = if (displayTitle) display else AppFonts.sans,
            fontSize = if (compact) 16.sp else if (displayTitle) 32.sp else 20.sp,
            lineHeight = if (compact) 20.sp else if (displayTitle) 46.sp else 26.sp,
            letterSpacing = if (displayTitle) (-.6).sp else (-.2).sp,
            fontWeight = if (displayTitle) FontWeight.Normal else FontWeight.SemiBold,
            maxLines = if (compact) 2 else 3,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
        if (back == null) LocalOpenSettings.current?.let { RoundAction(Icons.Rounded.Settings, "Settings", it) }
    }
}

/** An eased fade: a straight two-stop gradient would show its own edge. Never takes a touch. */
@Composable
internal fun ScrollEdgeFade(height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val color = OF.background
    val brush = remember(color) {
        androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to color.copy(alpha = 0f), .15f to color.copy(alpha = .3f), .35f to color.copy(alpha = .8f), .5f to color.copy(alpha = .97f), .6f to color,
        )
    }
    Spacer(modifier.fillMaxWidth().height(height).background(brush))
}

/** Headings carry the structure that boxes used to, so they are set with some weight. */
internal val SectionStyle: TextStyle
    @Composable get() = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-.7).sp)

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = SectionStyle)
        if (action != null) TextButton(onAction) { Text(action, color = OF.muted) }
    }
}

@Composable
fun PrimaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    Button(
        onClick,
        modifier.fillMaxWidth().heightIn(min = 52.dp).pressFeedback(interactions, enabled),
        interactionSource = interactions,
        enabled = enabled,
        shape = OF.action,
        colors =
            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

/** Present, reachable and never competing with the primary action beside or above it. */
@Composable
internal fun QuietAction(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    QuietButton(onClick, modifier.heightIn(min = 48.dp), enabled) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) OF.muted else LocalContentColor.current); Spacer(Modifier.width(8.dp)) }
        FitText(text, LocalTextStyle.current, color = LocalContentColor.current, smallest = .8f)
    }

/** A quiet action next to the page's main one. Large text needs the whole row for that, so this keeps only its icon. */
@Composable
internal fun QuietCompanion(text: String, icon: ImageVector, onClick: () -> Unit) =
    if (LocalDensity.current.fontScale > 1.4f) RoundAction(icon, text, onClick) else QuietAction(text, icon, onClick, Modifier.widthIn(min = 112.dp))

/** The second button on a page: a quiet fill that says "press me" without a line drawn around it. */
@Composable
internal fun QuietButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    Button(onClick, modifier.pressFeedback(press, enabled), enabled, OF.action, interactionSource = press, elevation = null,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = OF.card, contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = OF.card.copy(alpha = .6f)), content = content)
}

/** Nothing here yet: one line in the page's own voice, why, and at most one way forward. */
@Composable
fun EmptyContent(title: String, body: String, action: String? = null, onAction: () -> Unit = {}, loud: Boolean = false, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 40.dp, bottom = 24.dp)) {
        Text(title, style = MaterialTheme.typography.displaySmall)
        Text(body, Modifier.padding(top = 10.dp).widthIn(max = 420.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge)
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            if (loud) PrimaryAction(action, onAction) else QuietAction(action, null, onAction)
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun NameDialog(
    title: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            InputField(name, { name = it }, label = { Text("Name") }, singleLine = true)
        },
        confirmButton = {
            TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
