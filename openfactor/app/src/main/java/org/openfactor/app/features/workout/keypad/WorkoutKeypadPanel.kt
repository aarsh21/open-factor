package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Sits below the session list, so the list's viewport (not an overlay) shrinks by the keypad height. */
@Composable
internal fun WorkoutKeypadPanel(
    keypad: WorkoutKeypad,
    /** One quiet thing beside the name of what is typed. */
    beside: @Composable (KeypadTarget) -> Unit = {},
    onHide: () -> Unit,
) {
    val open = keypad.open
    BackHandler(open, onHide)
    val margin = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(keypad.target) {
        val node = keypad.active() ?: return@LaunchedEffect
        // One frame lets the list adopt its shorter viewport before revealing the focused field.
        withFrameNanos { }
        val size = node.coordinates?.takeIf { it.isAttached }?.size ?: return@LaunchedEffect
        node.view.bringIntoView(Rect(0f, -margin, size.width.toFloat(), size.height + margin))
    }
    val motion = LocalAppMotionEnabled.current
    AnimatedVisibility(
        open,
        enter = if (motion) slideInVertically(tween(AppMotion.Step, easing = AppMotion.EaseOut)) { it } +
            fadeIn(tween(AppMotion.Step, easing = AppMotion.EaseOut)) else EnterTransition.None,
        exit = if (motion) slideOutVertically(tween(AppMotion.Quick, easing = AppMotion.EaseOut)) { it } +
            fadeOut(tween(AppMotion.Quick, easing = AppMotion.EaseOut)) else ExitTransition.None,
        label = "workout keypad",
    ) {
        keypad.shown?.let { KeypadKeys(keypad, it, onHide, beside) }
    }
}

@Composable
private fun KeypadKeys(keypad: WorkoutKeypad, node: KeypadFieldNode, onHide: () -> Unit, beside: @Composable (KeypadTarget) -> Unit) {
    val feel = LocalFeel.current
    val tick = { feel.play(Touch.KEY) }
    fun stepField(key: KeypadKey) {
        if (keypad.active() !== node) return
        tick()
        keypad.press(key)
    }
    val metric = node.target.metric
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    // At most ~42% of the window (header and gaps included), so landscape and large text keep the list visible.
    val keyHeight = ((windowHeight * .42f - 70.dp) / 4).coerceIn(36.dp, 54.dp)
    val step = keypadNumber(metric.keypadStep(node.pounds))
    val unit = node.unit.lowercase()
    val hasNext = keypad.next != null
    Surface(
        Modifier.fillMaxWidth().testTag("Workout keypad"),
        color = OF.card,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (node.countingPartials) "Partial reps" else node.unit, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = OF.muted)
                    beside(node.target)
                    val hide = remember { MutableInteractionSource() }
                    IconButton({ tick(); onHide() }, Modifier.focusProperties { canFocus = false }.pressFeedback(hide), interactionSource = hide) {
                        Icon(Icons.Rounded.KeyboardHide, "Hide keypad")
                    }
                }
                val digit: @Composable RowScope.(Int) -> Unit = { d ->
                    KeypadButton("$d", keyHeight, onClick = { tick(); keypad.press(KeypadKey.Digit(d)) }) {
                        Text("$d", fontSize = 24.sp, fontWeight = FontWeight.Medium)
                    }
                }
                KeyRow {
                    digit(1); digit(2); digit(3)
                    KeypadButton("Increase by $step $unit", keyHeight, tone = KeyTone.Function,
                        repeatOwner = RepeatOwner.Field(node), repeat = { stepField(KeypadKey.Increase) }) { KeyLabel("+$step") }
                }
                KeyRow {
                    digit(4); digit(5); digit(6)
                    KeypadButton("Decrease by $step $unit", keyHeight, tone = KeyTone.Function,
                        repeatOwner = RepeatOwner.Field(node), repeat = { stepField(KeypadKey.Decrease) }) { KeyLabel("−$step") }
                }
                KeyRow {
                    digit(7); digit(8); digit(9)
                    // While correcting, Done has a key of its own.
                    if (keypad.correcting && !hasNext) Spacer(Modifier.weight(1f))
                    else KeypadButton(if (hasNext) "Next field" else "Done", keyHeight, tone = KeyTone.Function,
                        onClick = { tick(); if (!keypad.advance()) onHide() }) { KeyLabel(if (hasNext) "Next" else "Done") }
                }
                KeyRow {
                    // Reps have no decimals: their key counts what came after the full ones, written "8+3".
                    if (metric.isReps) KeypadButton("Add partial reps", keyHeight, tone = KeyTone.Function,
                        onClick = { tick(); keypad.press(KeypadKey.Partial) }) { KeyLabel("+ Partial") }
                    else KeypadButton("Decimal point", keyHeight, enabled = metric.keypadDecimal,
                        onClick = { tick(); keypad.press(KeypadKey.Decimal) }) {
                        Text(".", fontSize = 24.sp, fontWeight = FontWeight.Medium)
                    }
                    digit(0)
                    KeypadButton("Delete", keyHeight, tone = KeyTone.Function,
                        onClick = { tick(); keypad.press(KeypadKey.Backspace) }) {
                        Icon(Icons.AutoMirrored.Rounded.Backspace, null, Modifier.size(22.dp))
                    }
                    val logged = node.completed
                    if (keypad.correcting && (logged || !node.canLog)) KeypadButton("Done", keyHeight, tone = KeyTone.Primary, onClick = { tick(); onHide() }) { KeyLabel("Done") }
                    else KeypadButton(if (logged) "Set logged" else "Log set", keyHeight, tone = KeyTone.Primary,
                        enabled = !logged && node.canLog, onClick = { if (!keypad.log()) onHide() }) {
                        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            // Large text: the label matters more than the icon on a quarter-width key.
                            if (LocalDensity.current.fontScale <= 1.15f) {
                                Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            KeyLabel(if (logged) "Logged" else "Log set")
                        }
                    }
                }
            }
        }
    }
}

internal enum class KeyTone { Digit, Function, Primary }

@Composable
internal fun KeyRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

@Composable
internal fun KeyLabel(text: String) = FitText(
    text, LocalTextStyle.current.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), Modifier.padding(horizontal = 4.dp), LocalContentColor.current,
)

/**
 * Keys never take input focus (the field keeps it) and only acknowledge presses with the shared
 * press feedback; values change instantly. [repeat] fires on press and repeats while held.
 */
@Composable
internal fun RowScope.KeypadButton(
    description: String,
    height: Dp,
    tone: KeyTone = KeyTone.Digit,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    repeatOwner: RepeatOwner? = null,
    repeat: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    val container = when {
        tone == KeyTone.Primary && enabled -> MaterialTheme.colorScheme.primary
        tone == KeyTone.Function -> OF.background
        else -> OF.elevated
    }
    val foreground = when {
        !enabled -> OF.muted.copy(alpha = .55f)
        tone == KeyTone.Primary -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val scope = rememberCoroutineScope()
    val repeatAction by rememberUpdatedState(repeat)
    val owner by rememberUpdatedState(repeatOwner)
    // Keys are pressed 100+ times a session: an instant tint, not an expanding ripple that stacks.
    val pressed by source.collectIsPressedAsState()
    val input = if (repeat != null) Modifier
        .pointerInput(enabled, repeatOwner) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val press = PressInteraction.Press(down.position)
                source.tryEmit(press)
                val pressedOwner = owner
                repeatAction?.invoke()
                // Gentle acceleration: 400ms hold, then 160ms easing down to 60ms between steps.
                val job = scope.launch {
                    delay(400)
                    var interval = 160L
                    while (isActive && owner == pressedOwner) {
                        repeatAction?.invoke()
                        delay(interval)
                        interval = (interval * 85 / 100).coerceAtLeast(60)
                    }
                }
                // Also stops if the gesture itself is cancelled (pointerInput restarted, key detached),
                // so a held step can never keep firing at another field.
                var up: PointerInputChange? = null
                try { up = waitForUpOrCancellation() } finally {
                    job.cancel()
                    up?.consume()
                    source.tryEmit(if (up != null) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                }
            }
        }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (enabled) onClick { repeatAction?.invoke(); true }
        }
    else Modifier.clickable(source, null, enabled = enabled, role = Role.Button) { onClick?.invoke() }
    Box(
        Modifier.weight(1f).height(height)
            .pressFeedback(source, enabled)
            .clip(shape)
            .background(if (tone == KeyTone.Primary && !enabled) OF.elevated.copy(alpha = .6f)
                else if (pressed && enabled) lerp(container, foreground, .16f) else container)
            .focusProperties { canFocus = false }
            .then(input)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground) { content() }
    }
}

internal sealed interface RepeatOwner {
    data class Field(val node: KeypadFieldNode) : RepeatOwner
    data class Portion(val foodId: String) : RepeatOwner
}
