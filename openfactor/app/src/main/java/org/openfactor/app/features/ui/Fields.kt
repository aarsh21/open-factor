package org.openfactor.app

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A search field is a filled pill: its fill says "type here", so it needs no outline, focused or not. */
@Composable
internal fun searchFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = OF.card, unfocusedContainerColor = OF.card,
    focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
)

/** Material's filter chip as a filled pill, so a row of choices does not read as a row of boxes. */
@Composable
internal fun ChoiceChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
) = FilterChip(
    selected, onClick, label, modifier.heightIn(min = 36.dp), enabled, leadingIcon, trailingIcon, OF.action, border = null,
    colors = FilterChipDefaults.filterChipColors(
        containerColor = OF.card, labelColor = MaterialTheme.colorScheme.onSurface, iconColor = OF.muted,
        disabledContainerColor = OF.card.copy(alpha = .5f),
        selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary, selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimary,
    ),
)

/**
 * Every form field: a soft fill that says "type here", the label inside it and no outline. The fill is a tint of the
 * text colour, so it reads the same on a page, in a sheet and in a dialog. A mistake tints the field itself.
 */
@Composable
internal fun InputField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current, label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null, prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null, supportingText: @Composable (() -> Unit)? = null, isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default, singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    TextField(
        value, onValueChange, modifier, enabled, readOnly, textStyle, label, placeholder, leadingIcon, trailingIcon, prefix, suffix,
        supportingText, isError, visualTransformation, keyboardOptions, keyboardActions, singleLine, maxLines, minLines, shape = OF.field,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = ink.copy(alpha = .12f), unfocusedContainerColor = ink.copy(alpha = .07f),
            disabledContainerColor = ink.copy(alpha = .04f), errorContainerColor = MaterialTheme.colorScheme.error.copy(alpha = .14f),
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
            focusedLabelColor = OF.muted, unfocusedLabelColor = OF.muted, cursorColor = ink,
        ),
    )
}

/** For a sheet that asks for one number: the answer is typed at the size it will be read. [label] is for screen readers. */
@Composable
internal fun BigNumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, focusNow: Boolean = false,
    ink: Color = MaterialTheme.colorScheme.onSurface, cursor: Color = OF.accent, large: TextUnit = 72.sp, next: Boolean = false,
    /** The whole number is selected first, so the next digit starts a new one. */ replaces: Boolean = false) {
    val focus = remember { FocusRequester() }
    val style = bigFigure(when { value.length <= 5 -> large; value.length <= 7 -> large * .72f; else -> large * .47f })
    LaunchedEffect(Unit) { if (focusNow) runCatching { focus.requestFocus() } }
    var typed by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (typed.text == value) typed else TextFieldValue(value, TextRange(value.length))
    BasicTextField(shown, { typed = it; if (it.text != value) onChange(it.text) }, modifier.heightIn(min = if (large.value < 60f) 56.dp else 84.dp).focusRequester(focus)
        // Focus from anywhere but the digits themselves carries on after them.
        .onFocusChanged { if (it.isFocused) typed = shown.copy(selection = TextRange(if (replaces) 0 else value.length, value.length)) }
        .semantics { text = AnnotatedString(label); contentDescription = label },
        textStyle = style.copy(color = ink), singleLine = true, cursorBrush = SolidColor(cursor),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (next) ImeAction.Next else ImeAction.Default)) { field ->
        Box(contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text("0", Modifier.clearAndSetSemantics { }, color = ink.copy(alpha = .22f), style = style)
            field()
        }
    }
}
