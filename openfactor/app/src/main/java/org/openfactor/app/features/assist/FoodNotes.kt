package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What the person wants said about their food with every photo and sentence. */
internal class FoodNotes(val all: List<String>, val save: (List<String>) -> Unit)

/** What was said about this meal, then what is always true. */
internal fun spokenNotes(words: String, always: List<String>) = (listOf(words) + always).filter(String::isNotBlank).joinToString(" · ")

/**
 * What a photo cannot show: "my rotis are millet". For one meal, or remembered for all of them. [words] is null where
 * there is no meal and everything written is remembered. A note that is taken away can be put back until this is closed.
 */
@Composable
internal fun FoodNoteSheet(words: String?, remembered: List<String>, action: String, onClose: () -> Unit, onDone: (words: String, remembered: List<String>) -> Unit) = FoodSheet(onClose) {
    var text by rememberSavedText { words.orEmpty() }
    var scope by rememberSaveable { mutableStateOf(if (words == null) NoteScope.ALWAYS else NoteScope.THIS_MEAL) }
    val keep = scope == NoteScope.ALWAYS
    var gone by rememberSaveable { mutableStateOf(listOf<String>()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun done() {
        val typed = text.trim()
        onDone(if (keep) "" else typed, foodNotes(remembered - gone.toSet() + if (keep) listOf(typed) else emptyList()))
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Gutter)) {
        Text(if (words == null) "Your food" else "This meal", Modifier.padding(bottom = 14.dp).semantics { heading() }, style = PosterTitle.copy(fontSize = 40.sp))
        InputField(text, { text = it.replace('\n', ' ').take(if (keep) MAX_FOOD_NOTE else MAX_MEAL_WORDS) }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Note") }, placeholder = { Text(if (remembered.isEmpty()) "My rotis are millet" else "The paneer is tofu") }, maxLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done() })
        if (words != null) Box(Modifier.padding(vertical = 6.dp)) { PreferenceSwitch("Remember for every meal", "", keep) { scope = if (it) NoteScope.ALWAYS else NoteScope.THIS_MEAL } }
        remembered.forEach { note ->
            val off = note in gone
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(note, Modifier.weight(1f).semantics { if (off) stateDescription = "Removed" }, color = if (off) OF.muted else MaterialTheme.colorScheme.onSurface,
                    textDecoration = TextDecoration.LineThrough.takeIf { off }, style = MaterialTheme.typography.bodyLarge)
                IconButton({ gone = if (off) gone - note else gone + note }) { Icon(if (off) Icons.Rounded.Replay else Icons.Rounded.Close, if (off) "Keep $note" else "Remove $note", Modifier.size(20.dp), tint = OF.muted) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    PrimaryAction(action, ::done, Modifier.padding(horizontal = Gutter))
}

private enum class NoteScope { THIS_MEAL, ALWAYS }
