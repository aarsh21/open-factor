package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Three numbers down one plane, each typed at the size it is read. Touching a line anywhere starts typing in it. */
@Composable
internal fun AboutYouStep(draft: ProfileSetupDraft, typing: Boolean, onChange: (ProfileSetupDraft) -> Unit, plane: Modifier) {
    val focus = LocalFocusManager.current
    val ink = OF.onFood
    val size = if (roomy()) 64.sp else 48.sp
    @Composable
    fun ColumnScope.line(name: String, value: String, label: String, last: Boolean = false, unit: @Composable RowScope.() -> Unit, more: @Composable RowScope.() -> Unit = {}, change: (String) -> Unit) {
        val field = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        Row(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) { detectTapGestures { field.requestFocus(); keyboard?.show() } }.padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                BigNumberField(value, change, label, Modifier.weight(1f, fill = false).width(IntrinsicSize.Max).widthIn(min = 40.dp).focusRequester(field),
                    ink = ink, cursor = ink, large = size, next = !last)
                unit(); more()
            }
            Text(name, Modifier.clearAndSetSemantics { }.padding(start = 10.dp), color = ink, style = MaterialTheme.typography.titleMedium)
        }
    }
    @Composable
    fun RowScope.unit(text: String, spoken: String? = null, change: (() -> Unit)? = null) = Row(
        Modifier.padding(start = 4.dp).clip(OF.field)
            .then(if (change == null) Modifier else Modifier.clickable(role = Role.Button, onClick = change).semantics { contentDescription = spoken.orEmpty() })
            .padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, if (spoken == null) Modifier else Modifier.clearAndSetSemantics { }, color = ink, style = MaterialTheme.typography.titleLarge)
        if (change != null) Icon(Icons.Rounded.UnfoldMore, null, Modifier.size(18.dp), tint = ink)
    }
    val feet = draft.heightInFeet
    Column(plane.padding(vertical = 4.dp)) {
        line("Weight", draft.weightText, "Profile weight", unit = {
            unit(if (draft.pounds) "lb" else "kg", if (draft.pounds) "Pounds. Change to kilograms." else "Kilograms. Change to pounds.") { focus.clearFocus(); onChange(draft.withPounds(!draft.pounds)) }
        }) { onChange(draft.copy(weightText = it.take(7), weightEdited = true)) }
        line("Height", draft.heightText, if (feet) "Height, feet" else "Height, centimetres", unit = {
            unit(if (feet) "ft" else "cm", if (feet) "Feet and inches. Change to centimetres." else "Centimetres. Change to feet and inches.") { focus.clearFocus(); onChange(draft.withHeightInFeet(!feet)) }
        }, more = {
            if (feet) {
                BigNumberField(draft.heightInchesText, { onChange(draft.copy(heightInchesText = it.take(4))) }, "Height, inches",
                    Modifier.weight(1f, fill = false).width(IntrinsicSize.Max).widthIn(min = 32.dp), ink = ink, cursor = ink, large = size, next = true)
                unit("in")
            }
        }) { onChange(draft.copy(heightText = it.take(6))) }
        line("Age", draft.ageText, "Age, years", last = true, unit = { unit("years") }) { onChange(draft.copy(ageText = it.filter(Char::isDigit).take(3))) }
    }
    Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val age = draft.age()
        val wrong = if (typing) null else draft.bodyError() ?: draft.goalError() ?: "Enter an age from 13 to 110.".takeIf { age == null && draft.ageText.isNotBlank() }
        SegmentedChoice(listOf(ProfileGender.WOMAN to "Woman", ProfileGender.MAN to "Man", ProfileGender.UNSPECIFIED to "Other"),
            draft.gender.let { if (it == ProfileGender.NON_BINARY) ProfileGender.UNSPECIFIED else it }.takeIf { draft.knowsGender },
            // Other is as much as this page needs to know; what the profile says about it already stays.
            { onChange(draft.copy(gender = if (it == ProfileGender.UNSPECIFIED && draft.gender == ProfileGender.NON_BINARY) draft.gender else it, genderSaid = true)) }, Modifier.fillMaxWidth())
        if (wrong != null) Text(wrong, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        else if (age != null && age < GoalPlanner.ADULT) Text("Calorie goals are for adults, so none will be set.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
}
