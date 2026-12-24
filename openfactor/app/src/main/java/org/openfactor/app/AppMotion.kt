package org.openfactor.app

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** One timing vocabulary. State changes never wait for their visual acknowledgement. */
internal object AppMotion {
    const val Quick = 100
    const val State = 150
    const val Step = 190
    const val Enter = 230
    /** Palette and light/dark cross-fade: rare, deliberate, quick. */
    const val Palette = 250
    /** Sheets, docks and toasts: larger surfaces travel further, so they may take longer. */
    const val Surface = 320
    /** Entering and leaving: fast where the eye is looking, then settling. */
    val EaseOut = CubicBezierEasing(.16f, 1f, .3f, 1f)
    /** Something already on screen moving to another place. */
    val EaseInOut = CubicBezierEasing(.77f, 0f, .175f, 1f)
    /** The platform drawer curve. */
    val Drawer = CubicBezierEasing(.32f, .72f, 0f, 1f)
    const val PressScale = .97f
}

internal val LocalAppMotionEnabled = staticCompositionLocalOf { true }
internal val LocalAppWindowRevealed = staticCompositionLocalOf { true }

/** Told while a page only says that the app is still starting. The first frame waits for one that says more. */
internal val LocalStillStarting = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

@Composable
internal fun StillStarting() {
    val tell = LocalStillStarting.current
    DisposableEffect(tell) { tell(true); onDispose { tell(false) } }
}

/** Updates while visible as well as after returning from Android accessibility settings. */
@Composable
internal fun rememberAppMotionEnabled(): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun readEnabled() = ValueAnimator.areAnimatorsEnabled() &&
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    var enabled by remember(context) { mutableStateOf(readEnabled()) }
    DisposableEffect(context, owner) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { enabled = readEnabled() }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        val lifecycle = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = readEnabled()
        }
        owner.lifecycle.addObserver(lifecycle)
        onDispose {
            context.contentResolver.unregisterContentObserver(observer)
            owner.lifecycle.removeObserver(lifecycle)
        }
    }
    return enabled
}

/** One interaction source for the ripple and press. Scrolling away cancels both. */
@Composable
internal fun Modifier.actionRow(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressFeedback(source, enabled).clickable(
        source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick,
    )
}

/** Uses the component's own interactions: native ripple, cancellation and hit bounds survive. */
@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource, enabled: Boolean = true): Modifier {
    val pressed by source.collectIsPressedAsState()
    val motion = LocalAppMotionEnabled.current
    val touch = LocalInputModeManager.current.inputMode == InputMode.Touch
    val pressScale = animateFloatAsState(
        if (enabled && motion && touch && pressed) AppMotion.PressScale else 1f,
        tween(when {
            !motion -> 0
            pressed -> 70
            else -> AppMotion.State
        }, easing = AppMotion.EaseOut),
        label = "press acknowledgement",
    )
    // A draw transform, rather than a layout-layer transform, leaves the actual touch region
    // unchanged even for a 48dp icon button. The existing ripple belongs to the same drawing.
    return drawWithContent { scale(pressScale.value) { this@drawWithContent.drawContent() } }
}

/**
 * Something the person just added settles into place from where it was created. Anything that
 * was already there when the screen appeared (restored, recreated, re-selected) renders still.
 */
@Composable
internal fun Modifier.arrival(fresh: Boolean): Modifier {
    val motion = LocalAppMotionEnabled.current
    val animate = remember { fresh && motion }
    if (!animate || !motion) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(AppMotion.State, easing = AppMotion.EaseOut)) }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * -8.dp.toPx()
    }
}

/** Neighbours glide to their new place instead of jumping when content above them grows or shrinks. */
@Composable
internal fun Modifier.settleSize(): Modifier =
    if (LocalAppMotionEnabled.current) animateContentSize(tween(AppMotion.State, easing = AppMotion.EaseOut)) else this

/** Rows in user-ordered lists slide to their new slot on reorder/delete instead of teleporting. */
@Composable
internal fun Modifier.itemMotion(item: LazyItemScope): Modifier {
    val motion = LocalAppMotionEnabled.current
    return with(item) {
        this@itemMotion.animateItem(
            fadeInSpec = if (motion) tween(AppMotion.State, easing = AppMotion.EaseOut) else null,
            placementSpec = if (motion) tween(AppMotion.State, easing = AppMotion.EaseOut) else null,
            fadeOutSpec = if (motion) tween(AppMotion.Quick) else null,
        )
    }
}
