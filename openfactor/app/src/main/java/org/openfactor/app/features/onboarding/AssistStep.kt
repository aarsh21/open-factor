package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** One plane, one touch. What it takes to connect is asked on a page of its own, and only after that touch. */
@Composable
internal fun AssistStep(stage: SetupStage, assistant: MealAssistant?, reader: AiConnection?, modifier: Modifier) {
    val feel = LocalFeel.current
    var connecting by rememberSaveable { mutableStateOf(false) }
    val size = if (LocalConfiguration.current.screenHeightDp < 720) 48.sp else 66.sp
    Box(modifier) {
        PlaneRow({ stage.food.value }, OF.onFood, "", reader?.label ?: "A photo or a sentence", reader?.model?.name ?: "Uses your own key from OpenAI, Gemini, Claude and others",
            Icons.Rounded.Add, Icons.Rounded.Check, reader != null,
            Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { feel.play(Touch.KEY); connecting = true }
                .semantics(mergeDescendants = true) { stateDescription = if (reader != null) "Connected" else "Not connected"; liveRegion = LiveRegionMode.Polite },
            headline = if (reader != null) null else { ink ->
                Column(Modifier.clearAndSetSemantics { text = AnnotatedString("A photo or a sentence") }.fitWidth(.36f)) {
                    val style = PosterTitle.copy(fontSize = size, lineHeight = .94.em, color = ink)
                    BasicText("A photo or", style = style, maxLines = 1, softWrap = false)
                    BasicText("a sentence", style = style, maxLines = 1, softWrap = false)
                }
            })
    }
    if (connecting && assistant != null) ConnectAiPage(assistant) { connecting = false }
}
