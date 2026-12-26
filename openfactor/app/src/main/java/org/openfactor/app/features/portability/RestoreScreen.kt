package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.util.Locale

/** What the chosen file holds. A whole backup can take the place of the app; parts of any file are added to it. */
@Composable
internal fun RestoreScreen(
    file: BackupContents,
    changes: List<RestoreChange>,
    /** Whether anything would be lost by replacing the app. */
    empty: Boolean,
    under: Dp,
    onReplace: () -> Unit,
    onAdd: (List<RestoreChange>) -> Unit,
    onClose: () -> Unit,
) {
    // The file does not outlive the page, so what was chosen from it must not either: the next file would get it.
    var choosing by remember(file) { mutableStateOf(!file.whole) }
    val back = { if (choosing && file.whole) choosing = false else onClose() }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        PageHeading(if (choosing && file.whole) "Choose what to restore" else "Restore", back)
        if (choosing) ChooseRestore(file, changes, empty, under, onAdd, onClose) else WholeRestore(file, empty, under, onReplace) { choosing = true }
    }
}

@Composable
private fun WholeRestore(file: BackupContents, empty: Boolean, under: Dp, onReplace: () -> Unit, onChoose: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxSize().padding(bottom = under)) {
        Column(Modifier.weight(1f).fillMaxWidth().background(OF.accent).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp)) {
            FitText("Everything", PosterTitle.copy(fontSize = if (roomy()) 76.sp else 60.sp), color = ink)
            Spacer(Modifier.heightIn(min = if (roomy()) 20.dp else 10.dp))
            (remember(file) { file.data.whatIsSaved() } + "Goals and settings").forEach { Text(it, Modifier.padding(vertical = 3.dp), color = ink, style = MaterialTheme.typography.titleLarge) }
        }
        Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (empty) PrimaryAction("Restore", onReplace) else {
                Text("This replaces everything in the app now, food and photos too.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                HoldToConfirm("Hold to replace all", "Replace everything", onReplace)
            }
            QuietAction("Choose what to restore", null, onChoose, Modifier.fillMaxWidth())
        }
    }
}

/** The list is the picture: what will come back stands in full ink. */
@Composable
private fun ChooseRestore(file: BackupContents, changes: List<RestoreChange>, empty: Boolean, under: Dp, onAdd: (List<RestoreChange>) -> Unit, onClose: () -> Unit) {
    val (news, others) = remember(changes) { changes.partition { it.any } }
    val here = others.filter { it.left == 0 }; val left = changes.mapNotNull { it.leftOut() }
    // A file somebody put together themselves is wanted as it is. From a whole one they came for something in particular.
    var chosen by remember(file) { mutableStateOf(if (file.whole) emptySet() else news.mapTo(HashSet<RestorePart>()) { it.part }.toSet()) }
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxSize().padding(bottom = under)) {
        Column(Modifier.weight(1f).fillMaxWidth().background(OF.accent).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 14.dp)) {
            if (news.isEmpty()) FitText(if (left.isEmpty() && file.stranded.isEmpty()) "All here" else "Nothing new", PosterTitle.copy(fontSize = if (roomy()) 76.sp else 60.sp), color = ink)
            news.forEach { change ->
                val on = change.part in chosen
                val shade = if (on) ink else ink.copy(alpha = .72f)
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + change.part else chosen - change.part }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(change.name, color = shade, style = PosterTitle.copy(fontSize = 34.sp, letterSpacing = (-.02).em))
                        change.said()?.let { Text(it, color = shade, style = MaterialTheme.typography.bodyMedium) }
                    }
                    Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(28.dp), tint = shade)
                }
            }
            listOfNotNull(
                "Already in the app: ${here.map { it.inSentence() }.inWords()}".takeIf { here.isNotEmpty() },
                "Stays out: ${left.joinToString("; ")}".takeIf { left.isNotEmpty() },
                file.stranded.takeIf { it.isNotEmpty() }?.inWordsWithoutWorkouts(),
            ).forEach { Text(it, Modifier.padding(vertical = 10.dp), color = ink, style = MaterialTheme.typography.bodyLarge) }
        }
        Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (news.isEmpty()) PrimaryAction("Done", onClose)
            else {
                if (!empty) Text("Added to what is in the app. Nothing is removed.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                if (chosen.isNotEmpty()) PrimaryAction("Restore", { onAdd(news.filter { it.part in chosen }) })
            }
        }
    }
}

private val OneOfAKind = setOf(RestorePart.FOOD_GOALS, RestorePart.PROFILE, RestorePart.SETTINGS, RestorePart.EXERCISE_SETTINGS)

/** What is not simply new. */
private fun RestoreChange.said(): String? = when {
    replaced == 0 && (part in OneOfAKind || added == total) -> null
    part in OneOfAKind -> "Replaces yours"
    else -> listOfNotNull("%,d new".format(Locale.ROOT, added).takeIf { added > 0 }, "%,d replaced".format(Locale.ROOT, replaced).takeIf { replaced > 0 }).joinToString(", ")
}

/** What the file has that the app will not take, and why. Somebody may delete the file after reading this page. */
private fun RestoreChange.leftOut(): String? = when {
    left == 0 -> null
    part == RestorePart.WORKOUTS -> left.counted("workout", "workouts") + ", because you are editing it"
    part == RestorePart.SETTINGS -> left.counted("food note", "food notes") + ", because the app keeps $MAX_FOOD_NOTES"
    part == RestorePart.PHOTOS -> left.counted("photo", "photos") + ", because that pose has one that day"
    part == RestorePart.WEIGHT -> left.counted("weigh-in", "weigh-ins") + ", because that day has one"
    else -> left.counted("day of steps", "days of steps") + " from more than a month ago"
}

/** As it reads in the middle of a sentence. */
internal fun RestoreChange.inSentence() = name.replaceFirstChar(Char::lowercase)
