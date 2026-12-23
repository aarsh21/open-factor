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
    onReady: (ProfileSetupDraft) -> Unit,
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
    var saveError by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val practice = remember { Practice() }
    fun persist(action: () -> Unit): Boolean {
        saveError = null
        return runPersistenceAction(action).also { saved ->
            if (!saved) saveError = "Couldn't save setup. Free up storage and try again."
        }
    }
    LaunchedEffect(Unit) { persist { commands.ensureProfileSetup() } }
    LaunchedEffect(data.healthConnect.lastSyncedAtMillis) {
        if (data.healthConnect.lastSyncedAtMillis != null) persist { commands.editProfileSetup { it.refreshWeight(data.scaleWeights) } }
    }
    fun edit(changed: ProfileSetupDraft) {
        if (leaving) return
        stage.live = changed
        if (!persist { commands.editProfileSetup { changed } }) stage.live = null
    }
    fun settle() { focus.clearFocus(); keyboard?.hide() }
    fun skip() { settle(); persist { commands.skipProfileSetup(); onReady(draft.copy(eats = data.preferences.foodTracking)) } }
    fun back() { settle(); draft.moved(-1, health.offered)?.let(::edit) ?: skip() }
    fun finish() {
        settle()
        if (leaving) return
        leaving = true
        stage.scrolls = false
        feel.play(Touch.FINISHED)
        scope.launch {
            // The colour takes the whole window, and the first page is found underneath it.
            if (motion) delay(AppMotion.Surface.toLong())
            persist { saveError = commands.completeProfileSetup() }
            if (saveError == null) onReady(draft) else leaving = false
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
        if (draft.step != SetupStep.PRACTICE || !motion) return@LaunchedEffect
        delay(700)
        if (practice.held || practice.set || practice.food) return@LaunchedEffect
        practice.setPull = .13f; practice.foodPull = .13f; practice.released++
        delay(260)
        if (!practice.held) { practice.setPull = 0f; practice.foodPull = 0f; practice.released++ }
    }
    val measures = stageMeasures()
    val planes = HealthPlanes(health.reading.on, if (health.busy) .3f else healthLean, health.week, draft.shares(health).isNotEmpty(), health.workouts?.on == true, health.food?.on == true)
    val reader = (assistant?.state?.collectAsState()?.value as? AiState.On)?.connection
    var connecting by rememberSaveable { mutableStateOf(false) }
    stage.Follow({ practice.held || stage.held }) { stage.plane?.let { draft.shape(it, stage.window, measures, practice, leaving, planes, stage.pull ?: stepShare(draft.steps)) } }
    if (connecting && assistant != null) ConnectAiPage(assistant) { connecting = false }
    val next = draft.moved(1, health.offered)
    fun onward() { if (next == null) finish() else { settle(); edit(next) } }
    SetupFrame(stage, draft, draft.steps(health.offered).let { it.indexOf(draft.step) to it.size }, leaving, ::back, ::skip,
        page = { step -> SetupPage(step, step == draft.step, stage, draft, data, practice, health, reader, { connecting = true }, { stage.live = it }, ::edit) }) {
        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        // Passed with one touch of its own, so nobody has to connect anything, or name a goal, to get on.
        if (draft.step == SetupStep.ASSIST && reader == null && assistant != null) {
            PrimaryAction("Connect", { connecting = true })
            QuietAction("Not now", null, ::onward, Modifier.fillMaxWidth())
        } else if (draft.step == SetupStep.AIM && draft.aim == null) QuietAction("Not now", null, ::onward, Modifier.fillMaxWidth())
        else PrimaryAction(when { next != null -> "Continue"; draft.trains -> "Start training"; else -> "Start logging" }, ::onward, enabled = draft.canContinue())
    }
}

/** Shared with Profile, so choices remain easy to find and change after first run. */
@Composable
internal fun ProfileTrainingFields(draft: ProfileSetupDraft, onChange: (ProfileSetupDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Text("Weekly workout goal", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledIconButton({ onChange(draft.copy(weeklyGoal = draft.weeklyGoal - 1)) }, Modifier.size(56.dp), enabled = draft.weeklyGoal > 1, colors = QuietIconColors) {
                Icon(Icons.Rounded.Remove, "Fewer workouts per week")
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Weekly workout goal: ${draft.weeklyGoal}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${draft.weeklyGoal}", style = bigFigure(64.sp))
                Text(if (draft.weeklyGoal == 1) "workout per week" else "workouts per week", style = MaterialTheme.typography.bodyMedium, color = OF.muted, textAlign = TextAlign.Center)
            }
            FilledIconButton({ onChange(draft.copy(weeklyGoal = draft.weeklyGoal + 1)) }, Modifier.size(56.dp), enabled = draft.weeklyGoal < 7, colors = QuietIconColors) {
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
