package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The first run: a few questions, each answered by touching the thing itself, on one picture that starts as the
 * welcome poster and ends as the app's own page. Every answer is saved as it is given.
 */
@Composable
internal fun QuickStartScreen(
    data: AppData,
    commands: WorkoutCommands,
    poster: PosterPlanes? = null,
    health: SetupHealth = rememberSetupHealth(data, data.onboarding.profileDraft?.pounds ?: data.preferences.pounds, commands::importHealthConnectSync),
    assistant: MealAssistant? = null,
    /** With the half to open on: true for food. */
    onReady: (Boolean) -> Unit,
) {
    val stage = remember { SetupStage(poster) }
    val saved = data.onboarding.profileDraft ?: remember { data.profileSetupDraft() }
    // What a finger is still moving is shown before it is saved.
    val draft = (stage.live ?: saved).on(health.offered)
    LaunchedEffect(saved) { if (stage.live == saved) stage.live = null }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val motion = LocalAppMotionEnabled.current
    val feel = LocalFeel.current
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf<SetupStatus>(SetupStatus.Editing) }
    val leaving = setup is SetupStatus.Leaving
    val toFood = (setup as? SetupStatus.Leaving)?.food == true
    fun persist(action: () -> Unit): Boolean {
        if (setup is SetupStatus.Failed) setup = SetupStatus.Editing
        return runPersistenceAction(action).also { saved ->
            if (!saved) setup = SetupStatus.Failed("Couldn't save setup. Free up storage and try again.")
        }
    }
    LaunchedEffect(Unit) { persist { commands.ensureProfileSetup() } }
    LaunchedEffect(data.healthConnect.lastSyncedAtMillis) {
        if (data.healthConnect.lastSyncedAtMillis != null) persist { commands.editProfileSetup { it.refreshWeight(data.scaleWeights) } }
    }
    fun edit(changed: ProfileSetupDraft) {
        if (setup is SetupStatus.Leaving) return
        stage.live = changed
        if (!persist { commands.editProfileSetup { changed } }) stage.live = null
    }
    fun settle() { focus.clearFocus(); keyboard?.hide() }
    fun skip() { if (setup is SetupStatus.Leaving) return; settle(); persist { commands.skipProfileSetup(); onReady(data.preferences.foodTracking && !draft.trains) } }
    fun back() { settle(); draft.moved(-1, health.offered)?.let(::edit) ?: skip() }
    fun finish(food: Boolean = !draft.trains) {
        settle()
        if (setup is SetupStatus.Leaving) return
        setup = SetupStatus.Leaving(food)
        stage.scrolls = false
        scope.launch {
            // The colour takes the whole window, and the first page is found underneath it.
            if (motion) delay(AppMotion.Surface.toLong())
            persist { commands.completeProfileSetup()?.let { setup = SetupStatus.Failed(it) } }
            if (setup is SetupStatus.Leaving) {
                feel.play(Touch.FINISHED)
                onReady(food)
            } else stage.scrolls = true
        }
    }
    // A lambda, not ::back: a reference to a local function equals the one before it, and Back would keep the first answers.
    BackHandler { back() }
    // The stripe leans out once to say which way it goes. A finger always wins.
    var healthLean by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(draft.step) {
        healthLean = 0f
        if (draft.step == SetupStep.HEALTH && motion) {
            delay(700)
            healthLean = .13f
            delay(260)
            healthLean = 0f
        }
    }
    val measures = stageMeasures()
    val planes = HealthPlanes(health.reading.on, if (health.busy) .3f else healthLean, health.week, draft.shares(health).isNotEmpty(), health.workouts?.on == true, health.food?.on == true)
    val reader = (assistant?.state?.collectAsState()?.value as? AiState.On)?.connection
    var connecting by rememberSaveable { mutableStateOf(false) }
    stage.Follow({ stage.held }) { stage.plane?.let { draft.shape(it, stage.window, measures, leaving, planes, stage.pull ?: stepShare(draft.steps), toFood) } }
    if (connecting && assistant != null) ConnectAiPage(assistant) { connecting = false }
    val next = draft.moved(1, health.offered)
    fun onward() { if (next == null) finish() else { settle(); edit(next) } }
    SetupFrame(stage, draft, draft.steps(health.offered).let { it.indexOf(draft.step) to it.size }, leaving, ::back, ::skip,
        page = { step -> SetupPage(step, step == draft.step, stage, draft, data, health, reader, { connecting = true }, { stage.live = it }, ::edit, ::finish) }) {
        (setup as? SetupStatus.Failed)?.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        // Passed with one touch of its own, so nobody has to connect anything, or name a goal, to get on.
        if (draft.step == SetupStep.ASSIST && reader == null && assistant != null) {
            PrimaryAction("Connect", { connecting = true })
            QuietAction("Not now", null, ::onward, Modifier.fillMaxWidth())
        } else if (draft.step == SetupStep.AIM && draft.aim == null) QuietAction("Not now", null, ::onward, Modifier.fillMaxWidth())
        else if (draft.step != SetupStep.WEEK || draft.days.isNotEmpty()) PrimaryAction(when { next != null -> "Continue"; draft.trains -> "Start training"; else -> "Start logging" }, ::onward, enabled = draft.canContinue())
        if (draft.step == SetupStep.WEEK) QuietAction("Not now", null, { settle(); draft.withoutWeek().moved(1, health.offered)?.let(::edit) }, Modifier.fillMaxWidth())
    }
}

/** Shared with Profile, so choices remain easy to find and change after first run. */
@Composable
internal fun ProfileTrainingFields(draft: ProfileSetupDraft, onChange: (ProfileSetupDraft) -> Unit) {
    val goal = if (draft.days.isEmpty()) 0 else draft.weeklyGoal
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Text("Weekly workout goal", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (goal == 0) Spacer(Modifier.size(56.dp)) else FilledIconButton({ onChange(draft.withWeeklyGoal(goal - 1)) }, Modifier.size(56.dp), colors = QuietIconColors) {
                Icon(Icons.Rounded.Remove, "Fewer workouts per week")
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Weekly workout goal: ${if (goal == 0) "none" else "$goal"}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (goal == 0) "None" else "$goal", style = bigFigure(64.sp), maxLines = 1)
                Text(if (goal == 1) "workout per week" else "workouts per week", style = MaterialTheme.typography.bodyMedium, color = OF.muted, textAlign = TextAlign.Center)
            }
            if (goal == 7) Spacer(Modifier.size(56.dp)) else FilledIconButton({ onChange(draft.withWeeklyGoal(goal + 1)) }, Modifier.size(56.dp), colors = QuietIconColors) {
                Icon(Icons.Rounded.Add, "More workouts per week")
            }
        }
        HorizontalDivider(color = OF.line)
        ProfileSetupSwitch("Rate effort after exercise", draft.rateEffort) { onChange(draft.copy(rateEffort = it)) }
        ProfileSetupSwitch("Automatic rest timer", draft.autoRest) { onChange(draft.copy(autoRest = it)) }
        if (draft.autoRest) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Rest duration", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IconButton({ onChange(draft.copy(restSeconds = (draft.restSeconds - 15).coerceAtLeast(0))) }, enabled = draft.restSeconds > 0) {
                    Icon(Icons.Rounded.Remove, "Shorter rest timer")
                }
                Text("${draft.restSeconds}s", Modifier.widthIn(min = 44.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                IconButton({ onChange(draft.copy(restSeconds = (draft.restSeconds + 15).coerceAtMost(1800))) }, enabled = draft.restSeconds < 1800) {
                    Icon(Icons.Rounded.Add, "Longer rest timer")
                }
            }
        }
    }
}

@Composable
private fun ProfileSetupSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onCheckedChange = null)
    }
}

private val QuietIconColors @Composable get() = IconButtonDefaults.filledIconButtonColors(containerColor = OF.card, contentColor = MaterialTheme.colorScheme.onSurface, disabledContainerColor = OF.card.copy(alpha = .4f))


private sealed interface SetupStatus {
    data object Editing : SetupStatus
    data class Leaving(val food: Boolean) : SetupStatus
    data class Failed(val message: String) : SetupStatus
}
