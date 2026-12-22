package org.openfactor.app

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One switch for everything about food, the goals, and where the numbers come from. */
@Composable
internal fun FoodSettingsScreen(preferences: Preferences, onTracking: (Boolean) -> Unit, onGoals: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        PageHeading("Food log", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PreferenceSwitch("Show Food", "Adds a Food tab. Turning it off hides food everywhere and keeps your log.", preferences.foodTracking, onTracking)
            QuietAction("Food goals", Icons.Rounded.Flag, onGoals, Modifier.fillMaxWidth())
            Text("Where the numbers come from", Modifier.semantics { heading() }.padding(top = 8.dp), style = SectionStyle)
            Text("Every food shows its source: tap the info button beside its name. Dishes marked ~ are worked out from a typical recipe, because no laboratory has measured your kitchen. Blank details are unknown, not zero.",
                color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            Text("India’s own food tables (IFCT 2017, National Institute of Nutrition) may not be copied into an app without written permission, so they are not used here.",
                color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            var reading by rememberSaveable { mutableStateOf(false) }
            QuietAction(if (reading) "Hide sources and licenses" else "Sources and licenses", null, { reading = !reading })
            if (reading) SelectionContainer { Text(remember(context) { context.foodNotice() }, color = OF.muted, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

internal fun Context.foodNotice(): String = assets.open("foods/NOTICE.txt").bufferedReader().use { it.readText() }

/** Shown once, at the end of the Dashboard, until either answer. */
@Composable
internal fun FoodInvitation(onTry: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Log food too", Modifier.semantics { heading() }, style = SectionStyle)
        Text("Indian foods in katori, roti and glass, fully offline. Optional, and easy to turn off in Settings.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            QuietButton(onTry, Modifier.heightIn(min = 48.dp)) { Text("Log a food") }
            TextButton(onDismiss) { Text("Not now", color = OF.muted) }
        }
    }
}
