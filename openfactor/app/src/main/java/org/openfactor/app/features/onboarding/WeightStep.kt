package org.openfactor.app

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** One number, typed straight onto the plane at the size it will be read. */
@Composable
internal fun WeightStep(draft: ProfileSetupDraft, data: AppData, typing: Boolean, onChange: (ProfileSetupDraft) -> Unit, plane: Modifier) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ink = if (draft.trains) MaterialTheme.colorScheme.onPrimary else OF.onFood
    val error = draft.asked().bodyError()
    val field = remember { FocusRequester() }
    // The whole plane is the field: touching it anywhere starts typing.
    Box(plane.pointerInput(Unit) { detectTapGestures { field.requestFocus(); keyboard?.show() } }.padding(horizontal = Gutter, vertical = 8.dp), contentAlignment = Alignment.BottomStart) {
        Row {
            BigNumberField(draft.weightText, { onChange(draft.copy(weightText = it, weightEdited = true)) }, "Profile weight",
                Modifier.weight(1f, fill = false).width(IntrinsicSize.Max).widthIn(min = 48.dp).alignByBaseline().focusRequester(field), ink = ink, cursor = ink)
            Text(if (draft.pounds) "lb" else "kg", Modifier.alignByBaseline().padding(start = 10.dp), color = ink, style = MaterialTheme.typography.headlineSmall)
        }
    }
    Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        val short = LocalDensity.current.fontScale > 1.6f
        SegmentedChoice(listOf(false to if (short) "kg" else "Kilograms", true to if (short) "lb" else "Pounds"), draft.pounds, { focus.clearFocus(); onChange(draft.withPounds(it)) }, Modifier.fillMaxWidth(), enabled = error == null)
        if (!typing && !draft.weightEdited && draft.weightSourceDate != null && data.scaleWeights.any { it.id == draft.weightSourceId && it.healthConnectOrigin != null })
            Text("From Health Connect, weighed ${LocalDate.parse(draft.weightSourceDate).dayTitle(rememberToday()).inSentence()}", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
}
