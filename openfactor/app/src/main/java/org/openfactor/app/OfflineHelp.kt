package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Local product guidance. No network, account, or source-app support service is required. */
private val helpArticles = linkedMapOf(
    "Keep a complete backup" to
        "1. Open Settings → Back up and export.\n2. Tap Save to a file.\n3. Choose a private folder and save.\n\nThe file holds everything: workouts, templates and programs, your food log, own foods, meals and goals, weight, measurements, steps, progress photos and settings. It never holds your sync sign-in or your AI key. Treat the file like the original photos. No account or cloud upload is required. Copy it to another device or private storage before uninstalling the app or clearing app data.",
    "Restore on another device" to
        "Restore replaces local data. Records absent from the backup are removed. An older backup without photos also removes local photo records.\n\n1. Copy a complete backup to the other device.\n2. Open Settings → Restore backup.\n3. Select the JSON file and review the replacement warning.\n4. Choose Restore only if you intend to replace the device's data.\n\nThe app validates the document and photo attachments before replacement. Cancel or Back leaves your saved data unchanged. A file saved with Choose what to include holds only part of your data and cannot be restored.",
    "Export only the data you need" to
        "Open Settings → Back up and export → Choose what to include. Everything is chosen to begin with, food and steps too. Leave out what you don't need, pick the dates and tap Save to a file. Cancel or Back creates no export in the app.\n\nDate boundaries are inclusive in the device time zone. Last 7 days means today and the previous six dates. This month ends today. Last month includes the whole previous month. All time includes all saved dates, including future-dated records. Libraries and settings are current snapshots. Photos and drafts are excluded. Hidden measurements still export. These files are for analysis, not Restore backup.",
    "Hide a metric without losing it" to
        "Open Settings → Data visibility. Turn off an unused measurement or photo position. Visibility changes the Dashboard and new-entry editors, not history, charts, exports or original photo files. Editing an existing record preserves hidden values. Turn the field on again to use it in new entries.\n\nScale weight and visual body fat remain available by default.",
    "Read body charts" to
        "Open Body data, then Body charts. Choose a metric and a calendar range. Tap a saved entry or a dot to inspect its exact date and value. Each reading remains separate, including readings on the same date. Blank fields are omitted, not plotted as zero. A recorded 0% body-fat value is retained.\n\nCharts keep the original readings. Weight trend adds a trailing seven-day mean of available readings; missing dates are not zero-filled. Body-fat values are recorded, never estimated here. Use the help icon on Body charts at any time. Settings → Tutorials → Reset tutorials makes the chart introduction appear on the next chart visit.",
    "Log a workout offline" to
        "Start an empty workout or start a saved routine from Workouts. Add exercises, enter the actual values for each set and mark completed sets. Target values are separate from performed values. You can pause a session and continue later. Finish the workout to add it to history.\n\nMachine taken? Open the exercise's menu → Swap exercise… and pick a suggested alternative or Search all. Sets you already completed stay with the original exercise. Workouts started from a template or program day ask whether to swap just for today or also update the plan; Undo on the confirmation restores everything.\n\nTapping a weight or reps field opens the workout keypad. The first key replaces the value; −/+ step it (hold to repeat), Next moves to the following field or unfinished set and Log set completes the set. Back or Hide keypad closes it. Turn it off in Workout settings → Workout keypad to use the system keyboard.\n\nSwipe a set row right (left in right-to-left languages) to log it, or the other way to delete it; Undo on the message brings the set back exactly as it was until you change something else. Sets with missing values spring back instead of logging, and swiping a logged set never unlogs it — use its check button.\n\nProgress photos imported through Android's picker are copied into private app storage. The app keeps the original bytes; it does not upload them. Reference exercise media is separate from your private photos.",
    "Log what you eat" to
        "Open Settings → Food log and turn it on, or tap + → Log food. Food then has its own tab. Search in English, Hindi or your own language, choose the amount and tap Log. Before you type, search shows what you logged recently. Undo takes back the last one.\n\nMeasures are home ones: a katori is 150 ml and a roti is about 40 g unless the food says otherwise. Tap the grams to weigh instead. For a packet, tap the barcode button and point the camera at it, or type its name. If the app does not know the barcode, copy the label once and the next scan finds it. With Log with AI connected, Photograph the pack copies it for you to check. Scanning works offline and keeps no pictures.\n\n~ means an estimate from a typical recipe. Your kitchen may differ by a third, mostly because of oil and ghee, so set more or less of it. Tap ⓘ for the recipe and the source. A value the source does not give stays blank and is never counted as zero.\n\nMissing a dish? New recipe adds up your own ingredients, New food copies a label, and Quick add takes only calories. Logged it under the wrong meal? Hold it and drag it to the right one.\n\nGoals are optional. Set a goal works out calories and protein from your weight, height, age, steps and pace, and ⓘ shows the sum. It is an estimate for adults, so follow your doctor’s number if you have one. Turning the food log off hides it and keeps your entries.",
    "Log a meal with AI" to
        "Open Settings → Log with AI, pick a company you have an account with, tap Get a key, copy it and paste it. Then photograph your plate with the camera button on the Food page, or write the whole meal in the food search, such as “2 rotis, dal and a katori of rice”, and tap Read this meal.\n\nNothing is logged until you tap Log. Tap a food to change its amount, swap it or remove it. Not sure means the AI had doubts. The AI names the foods and judges the amounts; the calories come from the app’s own food list. If a food is not in it, the AI’s numbers are used and marked AI estimate. Amounts judged from a photo are rough, because oil and depth cannot be seen.\n\nTap Add a note to say what a photo cannot show, such as “The roti is millet”. Turn on Remember for every meal and it is sent with every meal. Change or remove those under Settings → Log with AI → Notes about your food.\n\nFor a packet the app does not know, scan it and tap Photograph the pack: first the front, then the nutrition table. Check the numbers against the photo and tap Save. A line that could not be read stays blank.\n\nThe photo or the words go straight from this phone to the company you picked, which may charge your account there for each one. Your history, weight and name are not sent, and the photo’s place and time are removed. The app deletes the photo once the meal is logged or you leave it.\n\nYour key is encrypted on this phone and is not in backups, so a new phone asks for it again. Remove key deletes it. To stop it from working anywhere, delete it in your account there too.",
    "Read weight and steps from Health Connect" to
        "Touch Weight and steps on the Health Connect page of the first setup, or open Settings → Health Connect and tap Connect. Android asks what you allow. Open Factor then reads your weight, scale body fat and steps from the last 30 days, and again each time you open the app.\n\nA weight you type always wins over one that was read. Days nobody counted stay empty. Readings are kept on this phone. Reading never turns on sharing.\n\nIf you refused twice, Android stops asking and opens its own settings instead: choose App permissions → Open Factor there. Health Connect is part of Android 14 and newer. Android 9 to 13 need it from Google Play, and Android 8 cannot use it.",
    "Share workouts and food with Health Connect" to
        "Touch Workouts or Food on the Health Connect page of the first setup, or open Settings → Health Connect and turn on Share workouts, Share food or both. Android asks for permission for each. Share food is there once the food log is on.\n\nA finished workout shares its name, start time and length, less any time paused. Sets, weights and notes stay here. Calories burned are left out because Open Factor doesn’t measure them. A food shares its meal, calories, protein, carbs, fat and any other nutrients it gives. A nutrient that isn’t known is left out, not sent as zero.\n\nSharing starts with today. Tap Share earlier workouts too, or earlier foods, if you want the rest. Changing, removing or undoing something here does the same there. If you turn sharing off, what was shared stays until you tap Remove them from Health Connect. Open Factor never touches what other apps wrote.\n\nSharing happens while the app is open. If it fails, everything is still saved here and the app tries again later.",
    "Rate your effort" to
        "When you move on from an exercise, Open Factor asks how many more reps you could have done on its last set. Moving to another exercise, adding one or tapping Finish all count as moving on; when the app advances for you after a set, the question waits until the rest timer ends or you skip it. Done saves the rating, Skip (or swiping the sheet away) dismisses it for that set, and you are not asked again unless you log a new last set. Rate last set under a finished exercise corrects it at any time.\n\nTo be asked right after the last set instead, open Workout settings → Rate effort after exercise and choose Right after the last set. Turn the switch off to never be asked.",
    "Use exercise notes" to
        "A workout can show up to three kinds of note under an exercise. The pin is the exercise's own note and shows every time you do it; set it in the exercise's settings. The list icon is a template note: it shows only when the workout was started from that template, so Upper A and Upper B can say different things. Edit it in the template's targets or from the exercise menu → Template note during a workout started from that template; saving updates the template.\n\nWhen today's exercise has no note yet, the clock line shows your most recent note for it from history, labelled Last time with its date. It is not copied into today's workout. Tap it to write today's note (it starts empty). Swipe it aside or use its close button to hide it for this workout; the old note stays in its workout. Long notes show a few lines; tap to read the rest.",
    "Troubleshoot files and missing data" to
        "If Save fails, choose another local folder and check free storage. A document provider may require its own network access; local app features do not. If Restore rejects a file, keep the original and check that it was saved with Save to a file under Everything, not Choose what to include. Do not edit backup attachment hashes.\n\nIf a field disappeared, check Data visibility. If a chart is empty, choose a wider range and check the record date. Hiding a metric never deletes its saved history.\n\nIf the problem persists, include the app version, Android version, steps and error text in a repository issue using Settings → Source code. Review everything before sharing. Never attach a complete backup, progress photos or private logs to a public issue.",
)

@Composable
internal fun OfflineHelpScreen() {
    var query by rememberSavedText { "" }
    var expanded by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp).padding(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        InputField(query, { query = it }, label = { Text("Search help") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val matches = helpArticles.filter { (title, body) -> title.contains(query.trim(), true) || body.contains(query.trim(), true) }
        if (matches.isEmpty()) Text("No matching articles. Try backup, photos, export, visibility or charts.")
        matches.forEach { (title, body) ->
            Column {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { expanded = if (expanded == title) "" else title },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(if (expanded == title) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        if (expanded == title) "Collapse article" else "Expand article")
                }
                if (expanded == title) Text(body, Modifier.padding(bottom = 16.dp))
                HorizontalDivider()
            }
        }
    }
}

@Composable
internal fun TutorialsScreen(p: Preferences, vm: WorkoutViewModel, snackbar: SnackbarHostState) {
    var reset by remember { mutableStateOf(false) }
    var reading by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp).padding(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Review the body-chart introduction here or use the help icon on Body charts. Reset makes it appear again on the next chart visit.")
        Text(if ("bodyCharts" in p.dismissedTutorials) "Body charts introduction: already dismissed" else "Body charts introduction: appears on the next visit", color = OF.muted)
        QuietButton({ reading = !reading }, Modifier.fillMaxWidth()) { Text(if (reading) "Close introduction" else "Read body charts introduction") }
        if (reading) Text(helpArticles.getValue("Read body charts"))
        Button({ reset = true }, Modifier.fillMaxWidth()) { Text("Reset tutorials") }
        Text("Reset changes only tutorial dismissal. It does not reset workouts, onboarding, preferences, visibility or body records. This introduction explains reading and inspecting your saved body data.", color = OF.muted)
    }
    if (reset) ConfirmDialog(
        "Reset tutorials?", "The body-chart introduction will appear on your next chart visit. Your saved data and other preferences will not change.",
        "Reset", { reset = false }, {
            runPersistenceAction {
                vm.commands.settings { it.copy(dismissedTutorials = it.dismissedTutorials - "bodyCharts") }
                reset = false
                scope.launch { snackbar.showSnackbar("Tutorials reset · open Body charts to see the introduction") }
            }
        },
    )
}
