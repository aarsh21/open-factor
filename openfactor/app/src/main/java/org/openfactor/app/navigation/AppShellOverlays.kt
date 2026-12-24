package org.openfactor.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppShellOverlays(ctx: AppShellContext) {
    val navigator = ctx.navigator
    val vm = ctx.vm
    val data = ctx.data
    val ui = ctx.ui
    when (val sheet = navigator.destination) {
        is MeasurementEntry -> key(sheet.entryId) {
            BodyMeasurementEditor(
                data.bodyMeasurements.find { it.id == sheet.entryId },
                { navigator.back(sheet) },
                { vm.commands.saveBodyMeasurements(it); ui.bodyDataTab = 1; navigator.navigate(AppScreen.BodyData) },
                { vm.commands.deleteBodyMeasurements(sheet.entryId); ui.bodyDataTab = 1; navigator.navigate(AppScreen.BodyData) },
                visibility = data.preferences.dataVisibility,
            )
        }
        is PhotoEntry -> key(sheet.entryId) {
            ProgressPhotoEditor(data.progressPhotos.find { it.id == sheet.entryId }, vm,
                { navigator.back(sheet) }, { ui.bodyDataTab = 2; navigator.navigate(AppScreen.BodyData) })
        }
        is AppScreen -> Unit
    }
    if (navigator.programExitRequested)
        AlertDialog(
            onDismissRequest = { navigator.cancelProgramExit() },
            title = { Text("Leave program draft?") },
            text = {
                Text(
                    "Keep the draft to continue later, or discard these unsaved changes. Saved programs stay unchanged."
                )
            },
            confirmButton = {
                TextButton({
                    navigator.leaveProgramDraft()
                }) {
                    Text("Keep draft")
                }
            },
            dismissButton = {
                TextButton({
                    runPersistenceAction {
                        vm.commands.discardProgramDraft()
                        navigator.leaveProgramDraft()
                    }
                }) {
                    Text("Discard draft")
                }
            },
        )
    if (ui.overlay == ShellOverlay.GOALS) FoodGoals(ctx) { ui.overlay = ShellOverlay.NONE }
    if (ui.overlay == ShellOverlay.UPDATES) UpdateScreen(vm.updates) { ui.overlay = ShellOverlay.NONE }
    else UpdateOffer(vm.updates, mayAsk = ui.overlay == ShellOverlay.NONE && data.active == null && navigator.destination is AppScreen.Root) { ui.overlay = ShellOverlay.UPDATES }
    if (ui.overlay == ShellOverlay.WORKOUT)
        WorkoutSettings(data.preferences, vm) { ui.overlay = ShellOverlay.NONE }
    if (ui.overlay == ShellOverlay.EDIT_SHORTCUTS)
        ModalBottomSheet(onDismissRequest = { ui.overlay = ShellOverlay.NONE },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OF.background) {
            ShortcutEditor(data.preferences.shortcuts, { ui.overlay = ShellOverlay.NONE }) { changed ->
                runPersistenceAction {
                    vm.commands.settings { it.copy(shortcuts = changed) }
                    ui.overlay = ShellOverlay.NONE
                }
            }
        }
    if (ui.overlay == ShellOverlay.SHORTCUTS)
        ShortcutSheet(data, { ui.overlay = ShellOverlay.NONE }, {
            ui.overlay = ShellOverlay.NONE
            ui.overlay = ShellOverlay.EDIT_SHORTCUTS
        }) { shortcut ->
            ui.overlay = ShellOverlay.NONE
            when (shortcut) {
                WorkoutShortcut.WEIGHT -> { ui.overlay = ShellOverlay.WEIGHT }
                WorkoutShortcut.MEASUREMENTS -> {
                    ui.bodyDataTab = 1; navigator.navigate(MeasurementEntry("", navigator.contentScreen))
                }
                WorkoutShortcut.PHOTOS -> {
                    ui.bodyDataTab = 2; navigator.navigate(AppScreen.BodyData)
                }
                WorkoutShortcut.HISTORY -> navigator.navigate(AppScreen.History)
                WorkoutShortcut.EMPTY_WORKOUT -> {
                    runPersistenceAction { navigator.prepareOrResumeWorkout(ctx.navigationWorkouts) }
                }
                WorkoutShortcut.NEW_PROGRAM -> navigator.editTemplate(null, newId())
                WorkoutShortcut.FOOD -> navigator.logFood()
                WorkoutShortcut.NEW_WORKOUT -> navigator.editTemplate(null, newId())
            }
        }
}
