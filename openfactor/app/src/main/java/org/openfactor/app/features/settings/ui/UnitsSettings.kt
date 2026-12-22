package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun UnitsSettings(p: Preferences, vm: WorkoutViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(OF.background)) {
        PageHeading("Units", onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 112.dp)) {
            SettingsSection("Weight units") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("Kilograms (kg)", !p.pounds) { runPersistenceAction { vm.commands.settings { it.copy(pounds = false) } } }
                    PreferenceChoice("Pounds (lb)", p.pounds) { runPersistenceAction { vm.commands.settings { it.copy(pounds = true) } } }
                }
            }
            SettingsSection("Height units") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("Centimeters", !p.heightInFeet) { runPersistenceAction { vm.commands.settings { it.copy(heightInFeet = false) } } }
                    PreferenceChoice("Feet and Inches", p.heightInFeet) { runPersistenceAction { vm.commands.settings { it.copy(heightInFeet = true) } } }
                }
                Text("Applies to profile height. Body circumferences remain in centimeters.",
                    Modifier.padding(16.dp), color = OF.muted)
            }
            SettingsSection("Clock units") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("12 Hour", !p.clock24Hour) { runPersistenceAction { vm.commands.settings { it.copy(clock24Hour = false) } } }
                    PreferenceChoice("24 Hour", p.clock24Hour) { runPersistenceAction { vm.commands.settings { it.copy(clock24Hour = true) } } }
                }
                Text("Workout start times use this format.", Modifier.padding(16.dp), color = OF.muted)
            }
            SettingsSection("Distance") {
                Column(Modifier.selectableGroup()) {
                    PreferenceChoice("Kilometers and Meters", !p.distanceImperial) { runPersistenceAction { vm.commands.settings { it.copy(distanceImperial = false) } } }
                    PreferenceChoice("Miles and Yards", p.distanceImperial) { runPersistenceAction { vm.commands.settings { it.copy(distanceImperial = true) } } }
                }
            }
        }
    }
}
