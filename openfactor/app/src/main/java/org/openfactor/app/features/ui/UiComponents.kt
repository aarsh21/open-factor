package org.openfactor.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The one keyline: a half-dp edge that separates a surface from the page without adding weight. */
@Composable
internal fun Modifier.hairline(shape: androidx.compose.ui.graphics.Shape = OF.shape): Modifier =
    border(0.5.dp, OF.line, shape)

/** Small tracked capitals: the quiet instrument-panel voice used for labels above values. */
@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = OF.muted) {
    Text(text, modifier, color = color, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.1.sp, maxLines = 1)
}

@Composable
fun RoundAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(onClick, Modifier.size(48.dp).pressFeedback(interactions).clip(RoundedCornerShape(50)).background(OF.elevated),
        interactionSource = interactions) {
        Icon(icon, description, Modifier.size(24.dp))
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
    actions: @Composable RowScope.() -> Unit = {},
) {
    val display = AppFonts.serif
    Row(
        // The page's own colour: a heading is type and space, not a band with an edge to notice.
        Modifier.fillMaxWidth().background(OF.background).padding(
            start = if (compact) 4.dp else if (back != null) 6.dp else 18.dp,
            end = if (compact) 4.dp else 18.dp,
            top = if (compact) 4.dp else 14.dp, bottom = if (compact) 4.dp else 10.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp),
    ) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(
            title,
            Modifier.weight(1f),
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

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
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
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** Present, reachable and never competing with the primary action beside or above it. */
@Composable
internal fun QuietAction(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val press = remember { MutableInteractionSource() }
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp).pressFeedback(press, enabled), enabled, interactionSource = press,
        border = BorderStroke(0.5.dp, OF.line), contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) OF.muted else LocalContentColor.current); Spacer(Modifier.width(8.dp)) }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun EmptyContent(
    icon: ImageVector,
    title: String,
    body: String,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(50)).background(OF.card).hairline(RoundedCornerShape(50)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(28.dp), tint = OF.muted)
        }
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(
            body,
            color = OF.muted,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (action != null) TextButton(onAction) { Text(action) }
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
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
        },
        confirmButton = {
            TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
