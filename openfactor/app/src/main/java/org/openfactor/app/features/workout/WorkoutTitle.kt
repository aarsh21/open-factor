package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp

/** The name of a saved workout. Tapped, it is written over where it stands, and kept when the person moves on. */
@Composable
internal fun WorkoutTitle(name: String, ink: Color, modifier: Modifier = Modifier, full: Float = FULL,
    /** Every letter is kept as it is typed, on a page that has a draft of its own to keep it in. */
    live: Boolean = false, onRename: ((String) -> Unit)?) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (!editing || onRename == null) {
        FitText(name, PosterTitle.copy(fontSize = full.sp), modifier.then(if (onRename == null) Modifier else Modifier
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Rename workout") { editing = true }).semantics { heading() }, ink)
        return
    }
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    val before = rememberSaveable { name } // Another phone may rename it meanwhile, which only what was typed here replaces.
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun keep() {
        if (!editing) return
        editing = false
        if (typed.text.isNotBlank() && typed.text.trim() != before.trim()) onRename(typed.text)
    }
    BackHandler { keep() }
    // A keyboard with a real Enter key sends a new line here, which means the name is finished.
    fun write(next: TextFieldValue) {
        if ('\n' in next.text && next.text.length == typed.text.length + 1) return keep()
        // A longer name can come from another app, and then it may only get shorter.
        if (next.text.length > WORKOUT_NAME_LIMIT && next.text.length >= typed.text.length && next.text != typed.text) return
        val changed = next.text != typed.text
        typed = if ('\n' in next.text) next.copy(text = next.text.replace('\n', ' ')) else next
        if (live && changed) onRename(typed.text.trim().let { if (it.isEmpty() || it == before.trim()) before else it })
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // As large as the name was before it was tapped, until it no longer fits on one line.
        val style = remember(typed.text, constraints.maxWidth) {
            val width = measurer.measure(typed.text, PosterTitle.copy(fontSize = full.sp), maxLines = 1, softWrap = false).size.width
            PosterTitle.copy(fontSize = (full * (constraints.maxWidth - 8f) / width.coerceAtLeast(1)).coerceIn(minOf(LEAST, full), full).sp)
        }
        BasicTextField(
            typed, ::write,
            Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Workout name" }
                .onFocusChanged { if (it.isFocused) focused = true else if (focused) keep() },
            textStyle = style.copy(color = ink), cursorBrush = SolidColor(ink), maxLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keep() }),
        )
        // Beside the field: out there it can run before the field has been laid out.
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

private const val FULL = 72f
private const val LEAST = 40f
