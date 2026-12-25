package org.openfactor.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.awaitCancellation

/**
 * Without [field] this is exactly the previous OutlinedTextField. With it, the same field keeps its
 * semantics (description, error, SetText) but never opens the system IME; the keypad edits it.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun KeypadTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = LocalTextStyle.current,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    field: KeypadField? = null,
    /** A faint hint while empty, such as last time's value; entered only when the lifter logs the row. */
    placeholder: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    ink: Color = MaterialTheme.colorScheme.onSurface,
) {
    val interactions = remember { MutableInteractionSource() }
    val inked = textStyle.copy(color = ink)
    val cursor = SolidColor(MaterialTheme.colorScheme.onSurface)
    val hint: (@Composable () -> Unit)? = placeholder?.let { text ->
        { Text(visualTransformation.filter(AnnotatedString(text)).text, Modifier.fillMaxWidth(), style = textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Normal), maxLines = 1) }
    }
    if (field == null) {
        // Text put in from outside, such as "8+" from the set menu, is continued at its end.
        var typed by remember { mutableStateOf(TextFieldValue(value)) }
        BasicTextField(
            if (typed.text == value) typed else TextFieldValue(value, TextRange(value.length)),
            { next -> typed = next; if (next.text != value) onValueChange(next.text) }, modifier.defaultMinSize(minHeight = 56.dp), singleLine = singleLine, interactionSource = interactions,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, textStyle = inked, cursorBrush = cursor, visualTransformation = visualTransformation,
            decorationBox = { Cell(value, it, singleLine, isError, interactions, shape, hint, supportingText) },
        )
        return
    }
    val keypad = field.keypad
    val node = remember(keypad, field.setId, field.metric) { KeypadFieldNode(KeypadTarget(field.setId, field.metric)) }
    val change by rememberUpdatedState(onValueChange)
    SideEffect {
        node.text = value
        node.hint = placeholder
        node.onText = { change(it) }
        node.onLog = field.onLog
        node.pounds = field.prefs.pounds
        node.distanceImperial = field.prefs.distanceImperial
        node.countingPartials = field.metric.isReps && value.hasPartials()
        node.unit = field.metric.label(field.prefs.pounds, field.prefs.distanceImperial)
        node.completed = field.completed
        node.canLog = field.canLog
        node.following = field.next
    }
    DisposableEffect(keypad, node) {
        keypad.register(node)
        onDispose { keypad.unregister(node) }
    }
    // Select-all shows that the next key replaces the value; a step keeps it selected.
    val selectAll = keypad.target == node.target && keypad.replace
    InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
        BasicTextField(
            TextFieldValue(value, if (selectAll) TextRange(0, value.length) else TextRange(value.length)),
            { next -> if (next.text != value) onValueChange(next.text) },
            modifier.defaultMinSize(minHeight = 56.dp).focusRequester(node.focus)
                .bringIntoViewRequester(node.view)
                .onFocusChanged { if (it.hasFocus) keypad.focused(node) else keypad.blurred(node) }
                .onPlaced { node.coordinates = it },
            singleLine = singleLine, interactionSource = interactions, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            textStyle = inked, cursorBrush = cursor, visualTransformation = visualTransformation,
            decorationBox = { Cell(value, it, singleLine, isError, interactions, shape, hint, supportingText) },
        )
    }
}

/** "8+3": the full reps lead, the partials sit beside them, smaller. */
internal data class PartialsBeside(val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(text.text.withQuietPartials(color), OffsetMapping.Identity)
}

internal fun String.withQuietPartials(color: Color): AnnotatedString = buildAnnotatedString {
    append(this@withQuietPartials)
    val mark = indexOf('+')
    if (mark >= 0) addStyle(SpanStyle(color = color, fontSize = .74.em, letterSpacing = 0.sp), mark, length)
}

/**
 * A number in a table, not a box in a form. An empty cell has the soft fill of every other field, so it is plain where
 * to type; once it holds a number the fill goes, and comes back only while the cell is being typed in or is wrong.
 * The small side padding leaves "102.5" whole beside a target on a narrow phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Cell(
    value: String, inner: @Composable () -> Unit, singleLine: Boolean, isError: Boolean, interactions: InteractionSource, shape: Shape,
    placeholder: (@Composable () -> Unit)?, supportingText: (@Composable () -> Unit)?,
) {
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = OF.elevated,
        unfocusedContainerColor = if (value.isEmpty()) MaterialTheme.colorScheme.onSurface.copy(alpha = .09f) else Color.Transparent,
        focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
    )
    OutlinedTextFieldDefaults.DecorationBox(
        value, inner, enabled = true, singleLine = singleLine, visualTransformation = VisualTransformation.None, interactionSource = interactions,
        isError = isError, placeholder = placeholder, supportingText = supportingText, colors = colors,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 14.dp),
        container = { OutlinedTextFieldDefaults.Container(enabled = true, isError = isError, interactionSource = interactions, colors = colors, shape = shape) },
    )
}

/** A tap that no child handled and that misses every set field hides the keypad; scrolling does not. */
@Composable
internal fun Modifier.keypadOutsideTap(keypad: WorkoutKeypad?, onOutside: () -> Unit): Modifier {
    if (keypad == null) return this
    val latest by rememberUpdatedState(onOutside)
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { holder[0] = it }.pointerInput(keypad) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            val up = waitForUpOrCancellation(PointerEventPass.Final) ?: return@awaitEachGesture
            if (!keypad.open) return@awaitEachGesture
            val root = holder[0]?.takeIf { it.isAttached }?.localToRoot(up.position) ?: return@awaitEachGesture
            if (!keypad.containsField(root)) latest()
        }
    }
}
