package org.openfactor.app

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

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
