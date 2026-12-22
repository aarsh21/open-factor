package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val LONGEST_NAME = 60

/** The program's own poster, filled in directly: type the name where it will be read, then give it a colour and a mark. */
@Composable
fun ProgramSetup(program: TrainingProgram, vm: WorkoutViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    var name by rememberSaveable(program.id) { mutableStateOf(program.name) }
    val focus = LocalFocusManager.current
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(OF.background).imePadding()) {
        PageHeading("New program", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val plane = Color(program.color)
            val ink = if (plane.luminance() > .2f) Color.Black else Color.White
            Column(Modifier.fillMaxWidth().background(plane).padding(horizontal = Gutter, vertical = 22.dp)) {
                Icon(programIcon(program.icon), null, Modifier.size(28.dp), tint = ink)
                Spacer(Modifier.height(56.dp))
                val title = PosterTitle.copy(fontSize = if (name.length <= 12) 52.sp else 36.sp, color = ink)
                BasicTextField(
                    name,
                    {
                        name = it.take(LONGEST_NAME)
                        runPersistenceAction { vm.commands.editProgramDraft { p -> p.copy(name = name) } }
                    },
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics { contentDescription = "Program name" },
                    textStyle = title, cursorBrush = SolidColor(ink), maxLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                ) { field ->
                    Box {
                        if (name.isEmpty()) Text("Name it", Modifier.clearAndSetSemantics { }, style = title.copy(color = ink.copy(alpha = .5f)))
                        field()
                    }
                }
            }
            Column(Modifier.padding(horizontal = Gutter, vertical = 22.dp)) {
                ProgramColorChoices(program.color, program.icon) { color ->
                    runPersistenceAction { vm.commands.editProgramDraft { it.copy(color = color) } }
                }
                Spacer(Modifier.height(18.dp))
                ProgramIconChoices(program.icon) { icon ->
                    runPersistenceAction { vm.commands.editProgramDraft { it.copy(icon = icon) } }
                }
            }
        }
        PrimaryAction("Add days", { focus.clearFocus(); onNext() }, Modifier.padding(18.dp), enabled = name.isNotBlank())
    }
}
