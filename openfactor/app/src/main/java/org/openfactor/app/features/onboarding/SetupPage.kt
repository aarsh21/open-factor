package org.openfactor.app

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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize

@Composable
internal fun stageMeasures() = with(LocalDensity.current) { StageMeasures(10.dp.toPx(), 4.dp.toPx(), 3.dp.toPx(), LocalLayoutDirection.current == LayoutDirection.Rtl) }

/** Every question looks like this: a way back, how far along it is, the page, and what comes next at the thumb. The planes lie behind all of it. */
@Composable
internal fun SetupFrame(
    stage: SetupStage, draft: ProfileSetupDraft, at: Pair<Int, Int>, leaving: Boolean, onBack: () -> Unit, onSkip: (() -> Unit)?,
    page: @Composable (SetupStep) -> Unit, actions: @Composable ColumnScope.() -> Unit,
) {
    val motion = LocalAppMotionEnabled.current
    val content = animateFloatAsState(if (leaving) 0f else 1f, tween(if (motion) AppMotion.Quick else 0), label = "leaving setup")
    stage.FollowLine(draft.step == SetupStep.PLAN && !leaving)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { Box(Modifier.fillMaxSize().background(OF.background).onSizeChanged { stage.window = it.toSize() }.setupPlanes(stage, OF.accent, OF.food)) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = content.value }.safeDrawingPadding().imePadding()) {
            SetupHeader(at, onBack, onSkip)
            AnimatedContent(
                draft.step, Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { stage.page = Rect(it.positionInRoot(), it.size.toSize()) },
                transitionSpec = {
                    // Only the words change hands; the planes behind them carry the movement.
                    (if (motion) fadeIn(tween(AppMotion.Enter, 90, AppMotion.EaseOut)) togetherWith fadeOut(tween(AppMotion.Quick))
                    else EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false) { _, _ -> tween(0) })
                }, label = "setup step",
            ) { step -> page(step) }
            Column(Modifier.padding(horizontal = Gutter).padding(top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    } }
}

@Composable
private fun SetupHeader(at: Pair<Int, Int>, onBack: () -> Unit, onSkip: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(if (at.first > 0) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close, "Back") }
        StepBar(at.first, at.second, Modifier.weight(1f).padding(horizontal = 10.dp))
        if (onSkip != null) TextButton(onSkip) { Text("Skip", color = OF.muted) } else Spacer(Modifier.width(18.dp))
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetupPage(
    step: SetupStep, current: Boolean, stage: SetupStage, draft: ProfileSetupDraft, data: AppData, practice: Practice,
    health: SetupHealth?, reader: AiConnection?, onConnect: () -> Unit, onPreview: (ProfileSetupDraft) -> Unit, onChange: (ProfileSetupDraft) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val today = rememberToday()
    val scale = LocalDensity.current.fontScale
    val typing = WindowInsets.isImeVisible && step == SetupStep.WEIGHT
    val words = when (step) { SetupStep.WEEK -> 210.dp; SetupStep.WEIGHT -> if (typing) 150.dp else 190.dp; SetupStep.MOVE -> 214.dp; SetupStep.PLAN -> 190.dp; else -> 116.dp }
    val least = when (step) {
        SetupStep.WEIGHT -> if (draft.planning) 186.dp else 96.dp
        SetupStep.WEEK -> 170.dp
        SetupStep.MOVE -> 124.dp
        // Large letters take most of it, and the edge still needs its own room over them.
        SetupStep.PLAN -> if (scale > 1.6f) 178.dp else 158.dp
        SetupStep.HEALTH -> if (health == null || draft.shares(health).isEmpty()) 150.dp else 270.dp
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
                SetupStep.AIM -> "What’s your goal?"
                SetupStep.WEIGHT -> if (draft.planning) "About you" else "Your weight"
                SetupStep.MOVE -> "Daily steps"
                SetupStep.PLAN -> draft.planTitle(today)
                SetupStep.ASSIST -> "Log with AI"
                SetupStep.PRACTICE -> if (practice.done(draft)) "That’s it" else "Try it once"
            }, PosterTitle.copy(fontSize = 52.sp), Modifier.semantics { heading() })
            if (!typing) Text(when (step) {
                SetupStep.CHOOSE -> "One or both. Change it any time."
                SetupStep.WEEK -> when (draft.days.size) { 0 -> "Tap the days you can train."; 7 -> "Every day. Rest is allowed, too."; else -> counted(draft.days.size, "workout") + " a week" }
                SetupStep.HEALTH -> "Optional. Change it any time."
                SetupStep.AIM -> "Optional. Change it any time."
                SetupStep.WEIGHT -> if (draft.planning) "To work out your calories." else "Optional. It starts your chart."
                SetupStep.MOVE -> data.stepsLately(today) ?: "How far you want to walk."
                SetupStep.PLAN -> draft.planLine(today)
                SetupStep.ASSIST -> "Optional. From a photo or a sentence."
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
            SetupStep.HEALTH -> if (health != null) HealthStep(stage, draft, health, fill.planeHere(stage, current))
            SetupStep.AIM -> AimStep(stage, draft, onChange, fill.planeHere(stage, current))
            SetupStep.WEIGHT -> if (draft.planning) AboutYouStep(draft, typing, onChange, fill.planeHere(stage, current)) else WeightStep(draft, data, typing, onChange, fill.planeHere(stage, current))
            SetupStep.MOVE -> MoveStep(stage, draft, onPreview, onChange, fill.planeHere(stage, current))
            SetupStep.PLAN -> PlanStep(stage, draft, onPreview, onChange, fill.planeHere(stage, current))
            SetupStep.ASSIST -> AssistStep(reader, fill.planeHere(stage, current), onConnect)
            SetupStep.PRACTICE -> PracticeStep(stage, draft, practice, fill.planeHere(stage, current))
        }
    }
}
