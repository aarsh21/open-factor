package org.openfactor.app

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** What can be done on the page of a meal that is not logged yet. */
internal class MealActions(
    val back: () -> Unit, val stop: () -> Unit, val again: () -> Unit, val note: () -> Unit, val connection: () -> Unit, val search: () -> Unit,
    val open: (MealItem) -> Unit, val add: () -> Unit, val meal: (Meal) -> Unit, val log: () -> Unit,
)

/**
 * The wait and the answer are one page: what was shown or said stays on top, and the foods take their places under it as
 * they are recognised. Nothing on it counts as eaten until the button is pressed.
 */
@Composable
internal fun MealScreen(draft: MealDraft, picture: ImageBitmap?, destination: String?, notes: List<String>, on: MealActions) = Column(Modifier.fillMaxSize()) {
    val reading = draft.phase == MealPhase.READING
    BoxWithConstraints(Modifier.weight(1f)) {
        val tall = maxHeight
        LazyColumn(Modifier.fillMaxSize().testTag("Meal"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "asked") { if (draft.photo) Plate(picture, reading && draft.items.isEmpty(), tall, on.back) else Sentence(draft.words, draft.phase != MealPhase.READING && draft.items.isEmpty(), on.back) }
            if (draft.phase != MealPhase.FAILED && (reading || draft.items.isNotEmpty())) item(key = "ribbon") { MealRibbon(draft.items, reading, Modifier.padding(top = if (draft.photo) 0.dp else 18.dp)) }
            item(key = "answer") { Answer(draft, notes, on.note) }
            items(draft.items, key = { it.id }) { item -> MealRow(item, Modifier.itemMotion(this).arrival(reading)) { on.open(item) } }
            if (!reading && draft.items.isNotEmpty()) item(key = "add") { FoodActionRow(Icons.Rounded.Add, "Add a food", "Something it missed", on.add) }
            if (draft.phase == MealPhase.DONE && draft.photo) item(key = "note") { FoodActionRow(Icons.Rounded.EditNote, if (draft.words.isEmpty()) "Add a note" else "Change the note", destination?.let { "$it reads the photo again" } ?: "Connect a provider", on.note) }
        }
    }
    Foot(draft, destination, on)
}

/** The photo fills the page while it is being read and makes room for the first food. */
@Composable
private fun Plate(picture: ImageBitmap?, waiting: Boolean, page: Dp, onBack: () -> Unit) {
    val height by animateDpAsState(if (waiting) (page - 170.dp).coerceAtLeast(page * .5f) else page * .32f,
        if (LocalAppMotionEnabled.current) tween(AppMotion.Surface, easing = AppMotion.Drawer) else snap(), label = "photo")
    Box(Modifier.fillMaxWidth().height(height).background(OF.elevated)) {
        if (picture != null) Image(picture, "Your photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        IconButton(onBack, Modifier.padding(10.dp).clip(CircleShape).background(OF.background)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
    }
}

@Composable
private fun Sentence(words: String, aside: Boolean, onBack: () -> Unit) = Column {
    IconButton(onBack, Modifier.padding(start = 6.dp, top = 10.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
    // Once there is something else to say, it is only what that is about.
    val size = when { aside -> 22.sp; words.length <= 40 -> 40.sp; words.length <= 120 -> 30.sp; else -> 22.sp }
    Text(words, Modifier.padding(horizontal = Gutter).padding(top = 6.dp), color = if (aside) OF.muted else MaterialTheme.colorScheme.onSurface, style = PosterTitle.copy(fontSize = size, lineHeight = 1.14.em), maxLines = 8, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Answer(draft: MealDraft, notes: List<String>, onNote: () -> Unit) {
    val who = draft.by.ifEmpty { "the provider" }
    val problem = draft.problem.takeIf { draft.phase == MealPhase.FAILED }
    val waiting = draft.phase == MealPhase.READING
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 16.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        val told = spokenNotes(if (draft.photo) draft.words else "", notes)
        if (told.isNotEmpty()) Text("“$told”", (if (draft.photo && draft.phase == MealPhase.DONE) Modifier.clickable(onClickLabel = "Change the note", onClick = onNote) else Modifier).padding(bottom = 10.dp), style = PosterTitle.copy(fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = 0.em), maxLines = 2, overflow = TextOverflow.Ellipsis)
        when {
            problem != null -> Said(problem.title(who).replaceFirstChar(Char::uppercase), problem.detail(who))
            draft.items.isNotEmpty() && draft.ready.isEmpty() -> Said("Choose the food", "")
            draft.ready.isNotEmpty() -> {
                val totals = NutrientTotals(draft.ready)
                val motion = LocalAppMotionEnabled.current
                val shown by animateFloatAsState(draft.kcal.toFloat(), if (motion) tween(AppMotion.Surface, easing = AppMotion.EaseOut) else snap(), label = "meal total")
                BigNumber(shown.toDouble().wholeNumber(), "kcal", Modifier.clearAndSetSemantics { contentDescription = draft.kcal.kcalText() })
                Text(listOf(Nutrient.PROTEIN to "protein", Nutrient.CARBS to "carbs", Nutrient.FAT to "fat").joinToString(", ") { (nutrient, name) ->
                    if (totals.missing(nutrient)) "$name not stated"
                    else "${totals[nutrient].wholeNumber()} g${if (totals.unknownIn(nutrient) > 0) "+" else ""} $name"
                }, color = OF.muted, style = MaterialTheme.typography.bodyLarge)
                Text(if (draft.photo) "$who judged the amounts from your photo" else "$who read your words", Modifier.padding(top = 2.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                draft.problem?.let { Text("${it.title(who).replaceFirstChar(Char::uppercase)}. These are from before your note.", Modifier.padding(top = 2.dp), color = OF.foodMark, style = MaterialTheme.typography.bodyMedium) }
                val unsure = draft.items.count { it.doubtful }
                if (!waiting && (unsure > 0 || draft.cut)) Text(listOfNotNull("${counted(unsure, "food")} to check".takeIf { unsure > 0 }, "The answer broke off, so a food may be missing".takeIf { draft.cut }).joinToString(". "),
                    Modifier.padding(top = 2.dp), color = OF.foodMark, style = MaterialTheme.typography.bodyMedium)
            }
            waiting -> Said("Reading", if (draft.by.isEmpty()) "" else "Sent to ${draft.by}")
            else -> Said("No food found", "")
        }
    }
}

@Composable
private fun Said(title: String, detail: String) {
    Text(title, Modifier.semantics { heading() }, style = PosterTitle.copy(fontSize = 44.sp))
    // Always there, so the line appearing never moves the title.
    Text(detail, Modifier.padding(top = 4.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun MealRow(item: MealItem, modifier: Modifier, onOpen: () -> Unit) {
    val serving = item.serving
    Row(modifier.fillMaxWidth().actionRow(onClick = onOpen).heightIn(min = 64.dp).padding(horizontal = Gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(serving?.name ?: item.guess.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.doubtful) Text(if (serving == null) "Choose the food" else "Not sure", color = OF.foodMark, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                if (serving != null) Text(serving.amountNote(), color = OF.muted, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(serving?.kcalShort ?: "–", Modifier.semantics { contentDescription = serving?.nutrients?.kcal?.kcalText() ?: "Not counted" }, style = MaterialTheme.typography.titleMedium)
    }
}

/** One loud button, or a quiet way to stop while there is nothing to accept yet. */
@Composable
private fun Foot(draft: MealDraft, destination: String?, on: MealActions) = Column(Modifier.padding(horizontal = Gutter).padding(top = 10.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val ready = draft.ready.size
    when {
        draft.phase == MealPhase.READING -> QuietAction("Stop", null, on.stop, Modifier.fillMaxWidth().heightIn(min = 52.dp))
        draft.phase == MealPhase.FAILED -> {
            val fix = draft.problem?.takeIf { it.inSettings }
            when (fix) {
                null -> if (destination == null) PrimaryAction("Connect a provider", on.connection) else {
                    Text("Send to $destination", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                    PrimaryAction("Try again", on.again)
                }
                AiProblem.KEY, AiProblem.LOST_KEY -> PrimaryAction("Change the key", on.connection)
                else -> PrimaryAction("Choose a model", on.connection)
            }
            QuietAction("Search instead", null, on.search, Modifier.fillMaxWidth())
        }
        draft.items.isEmpty() -> PrimaryAction("Search instead", on.search)
        else -> {
            // With large type the button has the line to itself, so it stays one line.
            val large = LocalDensity.current.fontScale > 1.3f
            if (large) MealMenu(draft.meal, on.meal)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!large) MealMenu(draft.meal, on.meal, Modifier.padding(end = 6.dp))
                if (ready > 0) PrimaryAction(if (ready < draft.items.size) "Log $ready of ${draft.items.size}" else "Log · ${draft.kcal.kcalText()}", on.log, Modifier.weight(1f))
            }
        }
    }
}
