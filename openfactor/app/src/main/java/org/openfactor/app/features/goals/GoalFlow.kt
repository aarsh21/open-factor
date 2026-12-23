package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.json.JSONObject

/** The first run's own questions about a goal, for whenever someone wants another one. Nothing is saved until the end. */
@Composable
internal fun GoalFlow(data: AppData, onOwn: () -> Unit, onClose: () -> Unit, /** False when it could not be saved. */ onSave: (ProfileSetupDraft) -> Boolean) = FullPage(onClose, inset = false) {
    var kept by rememberSaveable { mutableStateOf(data.profileSetupDraft().copy(step = SetupStep.AIM, eats = true, 
        // Someone who said they train still does, whether or not a workout is saved yet.
        trains = data.nutrition.goals.plan?.let { it.workouts > 0 } == true || data.history.isNotEmpty() || data.routines.isNotEmpty()).json().toString()) }
    val stage = remember { SetupStage(null) }
    val draft = stage.live ?: remember(kept) { ProfileSetupDraft.fromJson(JSONObject(kept)) }
    val practice = remember { Practice() }
    val measures = stageMeasures()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var failed by remember { mutableStateOf(false) }
    val asked = draft.steps(false).filter { it in GoalSteps }
    fun edit(changed: ProfileSetupDraft) { kept = changed.json().toString(); stage.live = null }
    fun go(by: Int) { focus.clearFocus(); keyboard?.hide(); asked.getOrNull(asked.indexOf(draft.step) + by)?.let { edit(draft.copy(step = it)) } ?: if (by < 0) onClose() else Unit }
    BackHandler { go(-1) }
    stage.Follow({ stage.held }) { stage.plane?.let { draft.shape(it, stage.window, measures, practice, leaving = false, steps = stage.pull ?: stepShare(draft.steps)) } }
    SetupFrame(stage, draft, asked.indexOf(draft.step) to asked.size, leaving = false, onBack = { go(-1) }, onSkip = null,
        page = { step -> SetupPage(step, step == draft.step, stage, draft, data, practice, null, null, {}, { stage.live = it }, ::edit) }) {
        if (failed) Text("Couldn't save the goal. Free up storage and try again.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        when {
            draft.step == SetupStep.AIM && draft.aim == null -> QuietAction("Type my own", null, onOwn, Modifier.fillMaxWidth())
            draft.step == asked.last() && draft.calorieGoal() == null -> PrimaryAction("Done", { if (data.nutrition.goals.plan == null) onClose() else failed = !onSave(draft) }, enabled = draft.canContinue())
            draft.step == asked.last() -> PrimaryAction("Set this goal", { failed = !onSave(draft) })
            else -> PrimaryAction("Continue", { go(1) }, enabled = draft.canContinue())
        }
    }
}
