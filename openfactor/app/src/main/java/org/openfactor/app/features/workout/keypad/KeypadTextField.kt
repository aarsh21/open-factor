package org.openfactor.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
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
) {
    val hint: (@Composable () -> Unit)? = placeholder?.let { text ->
        { Text(text, Modifier.fillMaxWidth(), style = textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Normal), maxLines = 1) }
    }
    if (field == null) {
        OutlinedTextField(
            value, onValueChange, modifier, isError = isError, supportingText = supportingText, singleLine = singleLine,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, textStyle = textStyle, shape = shape,
            placeholder = hint,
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
        node.unit = field.metric.label(field.prefs.pounds, field.prefs.distanceImperial)
        node.completed = field.completed
        node.canLog = field.canLog
    }
    DisposableEffect(keypad, node) {
        keypad.register(node)
        onDispose { keypad.unregister(node) }
    }
    // Select-all shows that the next key replaces the value; a step keeps it selected.
    val selectAll = keypad.target == node.target && keypad.replace
    InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
        OutlinedTextField(
            TextFieldValue(value, if (selectAll) TextRange(0, value.length) else TextRange(value.length)),
            { next -> if (next.text != value) onValueChange(next.text) },
            modifier.focusRequester(node.focus)
                .bringIntoViewRequester(node.view)
                .onFocusChanged { if (it.hasFocus) keypad.focused(node) else keypad.blurred(node) }
                .onPlaced { node.coordinates = it },
            isError = isError, supportingText = supportingText, singleLine = singleLine,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, textStyle = textStyle, shape = shape,
            placeholder = hint,
        )
    }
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
