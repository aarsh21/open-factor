package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import java.time.LocalDate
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
    val draft = (data.onboarding.profileDraft ?: remember { data.profileSetupDraft() }).on(health.offered)
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val motion = LocalAppMotionEnabled.current
    val feel = LocalFeel.current
    val scope = rememberCoroutineScope()
    var saveError by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val stage = remember { SetupStage(poster) }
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
    fun edit(changed: ProfileSetupDraft) { if (!leaving) persist { commands.editProfileSetup { changed } } }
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
    var window by remember { mutableStateOf(Size.Zero) }
    val measures = with(LocalDensity.current) { StageMeasures(10.dp.toPx(), 4.dp.toPx(), 3.dp.toPx(), LocalLayoutDirection.current == LayoutDirection.Rtl) }
    val planes = HealthPlanes(health.reading.on, if (health.busy) .3f else healthLean, health.week, draft.shares(health).isNotEmpty(), health.workouts?.on == true, health.food?.on == true)
    val reader = (assistant?.state?.collectAsState()?.value as? AiState.On)?.connection
    var connecting by rememberSaveable { mutableStateOf(false) }
    stage.Follow({ practice.held }) { stage.plane?.let { draft.shape(it, window, measures, practice, leaving, planes) } }
    if (connecting && assistant != null) ConnectAiPage(assistant) { connecting = false }
    val content = animateFloatAsState(if (leaving) 0f else 1f, tween(if (motion) AppMotion.Quick else 0), label = "leaving setup")
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { Box(Modifier.fillMaxSize().background(OF.background).onSizeChanged { window = it.toSize() }.setupPlanes(stage, OF.accent, OF.food)) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = content.value }.safeDrawingPadding().imePadding()) {
            SetupHeader(draft.steps(health.offered).let { it.indexOf(draft.step) to it.size }, ::back, ::skip)
            AnimatedContent(
                draft.step, Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { stage.page = Rect(it.positionInRoot(), it.size.toSize()) },
                transitionSpec = {
                    // Only the words change hands; the planes behind them carry the movement.
                    (if (motion) fadeIn(tween(AppMotion.Enter, 90, AppMotion.EaseOut)) togetherWith fadeOut(tween(AppMotion.Quick))
                    else EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false) { _, _ -> tween(0) })
                }, label = "setup step",
            ) { step -> SetupPage(step, step == draft.step, stage, draft, data, practice, health, reader, { connecting = true }, ::edit) }
            Column(Modifier.padding(horizontal = Gutter).padding(top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                val next = draft.moved(1, health.offered)
                fun onward() { if (next == null) finish() else { settle(); edit(next) } }
                // Passed with one touch of its own, so nobody has to connect anything to get on.
                val offers = draft.step == SetupStep.ASSIST && reader == null && assistant != null
                if (offers) {
                    PrimaryAction("Connect", { connecting = true })
                    QuietAction("Not now", null, ::onward, Modifier.fillMaxWidth())
                } else PrimaryAction(when { next != null -> "Continue"; draft.trains -> "Start training"; else -> "Start logging" },
                    ::onward, enabled = draft.canContinue())
            }
        }
    } }
}

@Composable
private fun SetupHeader(at: Pair<Int, Int>, onBack: () -> Unit, onSkip: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(if (at.first > 0) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close, "Back") }
        StepBar(at.first, at.second, Modifier.weight(1f).padding(horizontal = 10.dp))
        TextButton(onSkip) { Text("Skip", color = OF.muted) }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupPage(
    step: SetupStep, current: Boolean, stage: SetupStage, draft: ProfileSetupDraft, data: AppData, practice: Practice,
    health: SetupHealth, reader: AiConnection?, onConnect: () -> Unit, onChange: (ProfileSetupDraft) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val scale = LocalDensity.current.fontScale
    val typing = WindowInsets.isImeVisible && step == SetupStep.WEIGHT
    val words = when (step) { SetupStep.WEEK -> 210.dp; SetupStep.WEIGHT -> if (typing) 150.dp else 190.dp; else -> 116.dp }
    val least = when (step) {
        SetupStep.WEIGHT -> 96.dp
        SetupStep.WEEK -> 170.dp
        SetupStep.HEALTH -> if (draft.shares(health).isEmpty()) 150.dp else 270.dp
        SetupStep.ASSIST -> 240.dp
        else -> 200.dp
    } * scale.coerceIn(1f, 1.8f)
    // The plane takes what the words leave. On a small phone with large type the page scrolls instead of squeezing it.
    val room = maxHeight - words * scale >= least
    if (current) SideEffect { stage.scrolls = !room }
    Column(Modifier.fillMaxSize().then(if (room) Modifier else Modifier.verticalScroll(rememberScrollState()))) {
        val fill = if (room) Modifier.weight(1f).fillMaxWidth() else Modifier.height(least).fillMaxWidth()
        val templates = data.routines.isNotEmpty()
        Column(Modifier.padding(horizontal = Gutter).padding(top = 10.dp, bottom = 16.dp)) {
            FitText(when (step) {
                SetupStep.CHOOSE -> "What will you log?"
                SetupStep.WEEK -> "Pick your days"
                SetupStep.HEALTH -> "Health Connect"
                SetupStep.WEIGHT -> "Your weight"
                SetupStep.ASSIST -> "Log with AI"
                SetupStep.PRACTICE -> if (practice.done(draft)) "That’s it" else "Try it once"
            }, PosterTitle.copy(fontSize = 52.sp), Modifier.semantics { heading() })
            if (!typing) Text(when (step) {
                SetupStep.CHOOSE -> "One or both. Change it any time."
                SetupStep.WEEK -> when (draft.days.size) { 0 -> "Tap the days you can train."; 7 -> "Every day. Rest is allowed, too."; else -> counted(draft.days.size, "workout") + " a week" }
                SetupStep.HEALTH -> "Optional. Change it any time."
                SetupStep.WEIGHT -> "Optional. It starts your chart."
                SetupStep.ASSIST -> if (reader == null) "From a photo or a sentence, with your own key." else "From a photo or a sentence."
                SetupStep.PRACTICE -> when {
                    !practice.done(draft) -> "Just practice. Nothing is saved."
                    draft.trains && draft.eats -> "Swipe a set. Tap a food."
                    draft.trains -> "Every set works like this."
                    else -> "Every food works like this."
                }
            }, Modifier.padding(top = 6.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge)
        }
        when (step) {
            SetupStep.CHOOSE -> ChooseStep(stage, draft, onChange, fill.planeHere(stage, current))
            SetupStep.WEEK -> {
                WeekStep(stage, draft, draft.plan && !templates, onChange, fill)
                if (!templates) Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp)) {
                    PreferenceSwitch(starterWeek(draft.days)?.name ?: "Ready-made workouts", "Workouts to start with. Miss a day and the next one waits for you.", draft.plan) { onChange(draft.copy(plan = it)) }
                }
            }
            SetupStep.HEALTH -> HealthStep(stage, draft, health, fill.planeHere(stage, current))
            SetupStep.WEIGHT -> WeightStep(draft, data, typing, onChange, fill.planeHere(stage, current))
            SetupStep.ASSIST -> AssistStep(reader, fill.planeHere(stage, current), onConnect)
            SetupStep.PRACTICE -> PracticeStep(stage, draft, practice, fill.planeHere(stage, current))
        }
    }
}

/** One number, typed straight onto the plane at the size it will be read. */
@Composable
private fun WeightStep(draft: ProfileSetupDraft, data: AppData, typing: Boolean, onChange: (ProfileSetupDraft) -> Unit, plane: Modifier) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ink = if (draft.trains) MaterialTheme.colorScheme.onPrimary else OF.onFood
    val error = draft.bodyError()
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
