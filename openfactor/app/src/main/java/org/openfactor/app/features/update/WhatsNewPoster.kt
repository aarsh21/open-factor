package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The first look at a version that has just been installed. It comes once, and it is the only page that is all one colour. */
@Composable
internal fun WhatsNewPoster(news: List<Release>, from: AppVersion?, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val ink = MaterialTheme.colorScheme.onPrimary
    val changes = remember(news) { news.flatMap { it.changes } }
    val motion = LocalAppMotionEnabled.current
    var seen by rememberSaveable { mutableStateOf(false) }
    // One clock for the whole list: each line waits its turn, and the last one is never waited for long.
    val clock = remember { Animatable(if (seen || !motion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!seen && motion) { delay(560); clock.animateTo(1f, tween(620)) }
        seen = true
    }
    Column(Modifier.fillMaxSize().background(OF.accent).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("What’s new").padding(horizontal = 24.dp).padding(top = 22.dp, bottom = 24.dp)) {
            Text("What’s new", color = ink, style = MaterialTheme.typography.titleMedium)
            RollingVersion(from, news.first().version, ink, Modifier.padding(top = 10.dp, bottom = 6.dp))
            val step = .5f / changes.size.coerceAtLeast(1)
            Changes(changes, ink, ink) { at ->
                Modifier.graphicsLayer {
                    val here = AppMotion.EaseOut.transform(((clock.value - at * step) / .5f).coerceIn(0f, 1f))
                    alpha = here
                    translationY = (1 - here) * 14.dp.toPx()
                }
            }
        }
        val press = remember { MutableInteractionSource() }
        Button(onDone, Modifier.padding(horizontal = 24.dp, vertical = 14.dp).fillMaxWidth().heightIn(min = 54.dp).pressFeedback(press), interactionSource = press, shape = OF.action,
            colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = OF.accent)) { Text("Done", style = MaterialTheme.typography.titleMedium) }
    }
}
