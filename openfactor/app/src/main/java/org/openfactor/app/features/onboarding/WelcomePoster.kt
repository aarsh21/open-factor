package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The first thing anyone sees: what the app is, in its own two colours, and one way in. */
@Composable
internal fun WelcomePoster(onStart: () -> Unit, onSignIn: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxSize().background(OF.background)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(OF.accent).statusBarsPadding().padding(horizontal = 24.dp).padding(top = 18.dp, bottom = 26.dp)) {
            // Large text on a small phone: say less, so the headline still fits whole.
            val short = maxHeight / LocalDensity.current.fontScale < 240.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(22.dp), tint = ink)
                    Text("Open Factor", color = ink, style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                        listOf("Every set.", "Every roti.").forEach { FitText(it, PosterTitle.copy(fontSize = 84.sp), color = ink) }
                    }
                    Text(if (short) "Free, and works without a network." else "A training log and a food log in one. Free, open source, and it works without a network.",
                        Modifier.padding(top = if (short) 6.dp else 16.dp), color = ink, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Text("Your data stays on this phone, unless you turn on sync.", Modifier.fillMaxWidth().background(OF.food).padding(horizontal = 24.dp, vertical = 18.dp),
            color = OF.onFood, style = MaterialTheme.typography.titleMedium)
        Column(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(top = 18.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PrimaryAction("Get started", onStart)
            TextButton(onSignIn, Modifier.padding(top = 4.dp)) { Text("Sign in to sync", color = OF.muted) }
        }
    }
}
