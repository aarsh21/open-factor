package org.openfactor.app

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.VibrationEffect.Composition.PRIMITIVE_TICK
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * What the hand is told. Each has one meaning everywhere, so a set and a roti land the same way:
 * the phone confirms the record, and nobody has to look twice.
 */
internal enum class Touch {
    /** A key or a step on a stepper. */
    KEY,
    /** Picked up, and held until the finger lets go. */
    LIFTED,
    /** Logged: a light touch, then a firm one, like a weight set down. */
    LOGGED,
    /** Taken back: the light half only. */
    UNDONE,
    /** The camera read a barcode. */
    FOUND,
    /** The workout is finished. */
    FINISHED,
}

internal fun interface Feel { fun play(touch: Touch) }

/** Silent by default, so previews and tests never vibrate. */
internal val LocalFeel = staticCompositionLocalOf { Feel { } }

/** Compose's own gesture ticks follow the same switch in Settings. */
internal object NoHaptics : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit }

@Composable
internal fun rememberFeel(enabled: Boolean): Feel {
    val context = LocalContext.current
    val view = LocalView.current
    return remember(context, view, enabled) { if (enabled) PhoneFeel(context.applicationContext, view) else Feel { } }
}

/** Follows the phone's touch vibration setting; phones without a fine motor get the closest plain effect. */
private class PhoneFeel(private val context: Context, private val view: View) : Feel {
    private val vibrator: Vibrator? = (if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java))?.takeIf { it.hasVibrator() }

    private val fine = Build.VERSION.SDK_INT >= 30 && vibrator?.areAllPrimitivesSupported(PRIMITIVE_CLICK, PRIMITIVE_TICK) == true
    private val effects = HashMap<Touch, VibrationEffect>()

    override fun play(touch: Touch) {
        // Keys are the system's own: people already know how their keyboard feels.
        if (touch == Touch.KEY) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); return }
        if (touch == Touch.LIFTED) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); return }
        val motor = vibrator ?: return
        // A phone that refuses to vibrate must never cost anyone the record they just made.
        runCatching {
            val effect = effects.getOrPut(touch) { if (fine) composed(touch) else plain(touch) }
            when {
                Build.VERSION.SDK_INT >= 33 -> motor.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
                !touchVibrationIsOn() -> Unit
                else -> @Suppress("DEPRECATION") motor.vibrate(effect,
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun touchVibrationIsOn() = Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    @androidx.annotation.RequiresApi(30)
    private fun composed(touch: Touch): VibrationEffect = VibrationEffect.startComposition().apply {
        when (touch) {
            Touch.LOGGED -> addPrimitive(PRIMITIVE_TICK, .5f).addPrimitive(PRIMITIVE_CLICK, 1f, 60)
            Touch.FOUND -> addPrimitive(PRIMITIVE_CLICK, .8f).addPrimitive(PRIMITIVE_CLICK, .8f, 90)
            Touch.FINISHED -> addPrimitive(PRIMITIVE_TICK, .6f).addPrimitive(PRIMITIVE_CLICK, .6f, 110).addPrimitive(PRIMITIVE_CLICK, 1f, 130)
            Touch.UNDONE, Touch.KEY, Touch.LIFTED -> addPrimitive(PRIMITIVE_TICK, .7f)
        }
    }.compose()

    private fun plain(touch: Touch): VibrationEffect = when {
        touch == Touch.FINISHED -> VibrationEffect.createWaveform(longArrayOf(0, 14, 110, 18, 120, 30), intArrayOf(0, 90, 0, 150, 0, 255), -1)
        touch == Touch.FOUND -> VibrationEffect.createWaveform(longArrayOf(0, 16, 90, 16), intArrayOf(0, 200, 0, 200), -1)
        Build.VERSION.SDK_INT >= 29 -> VibrationEffect.createPredefined(if (touch == Touch.LOGGED) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_TICK)
        touch == Touch.LOGGED -> VibrationEffect.createOneShot(26, 230)
        else -> VibrationEffect.createOneShot(12, 110)
    }
}
