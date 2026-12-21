package org.openfactor.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun SessionRestBar(
    data: AppData,
    workout: Workout,
    clock: LongState,
    resting: Boolean,
    /** The keypad has taken the dock's place, so the running timer moves up here. */
    compact: Boolean,
    vm: WorkoutViewModel,
    onRestSettings: () -> Unit,
) {
    val restUntil = workout.restUntil
    val motion = LocalAppMotionEnabled.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 18.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data.preferences.showWorkoutTimer || workout.pausedAt != null) {
            SessionElapsedText(workout, clock)
        }
        Spacer(Modifier.weight(1f))
        AnimatedContent(
            resting && compact,
            transitionSpec = {
                (if (motion) fadeIn(tween(AppMotion.Quick, easing = AppMotion.EaseOut)) else EnterTransition.None)
                    .togetherWith(if (motion) fadeOut(tween(AppMotion.Quick - 30)) else ExitTransition.None)
                    .using(SizeTransform(clip = false) { _, _ -> snap() })
            },
            contentAlignment = Alignment.CenterEnd,
            label = "rest controls",
        ) { isResting ->
            if (isResting) Row(verticalAlignment = Alignment.CenterVertically) {
                val settings = remember { MutableInteractionSource() }
                Surface(
                    onClick = { onRestSettings() },
                    modifier = Modifier.heightIn(min = 40.dp).pressFeedback(settings).semantics { contentDescription = "Rest timer settings" },
                    shape = RoundedCornerShape(50),
                    color = OF.elevated,
                    interactionSource = settings,
                ) {
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Timer, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        RestCountdownText(restUntil, clock)
                    }
                }
                val extend = remember { MutableInteractionSource() }
                TextButton({ runPersistenceAction { vm.commands.extendRest(30) } }, Modifier.pressFeedback(extend), interactionSource = extend) { Text("+30s") }
                val skip = remember { MutableInteractionSource() }
                TextButton({ runPersistenceAction { vm.commands.clearRest() } }, Modifier.pressFeedback(skip), interactionSource = skip) { Text("Skip") }
            } else TextButton({ onRestSettings() }) {
                Icon(Icons.Rounded.Timer, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Rest timer")
            }
        }
    }
}
