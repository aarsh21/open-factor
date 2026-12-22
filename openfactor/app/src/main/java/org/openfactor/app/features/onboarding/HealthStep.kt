package org.openfactor.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * What comes in stands on top and what goes out lies under it. Each is its own touch and its own Android question.
 * Once connected, the top plane carries the person's own number and the tops of its strips are their last seven days.
 */
@Composable
internal fun HealthStep(stage: SetupStage, draft: ProfileSetupDraft, health: SetupHealth, modifier: Modifier) {
    val feel = LocalFeel.current
    val onTraining = MaterialTheme.colorScheme.onPrimary
    fun touch(half: HealthHalf) { feel.play(Touch.KEY); half.touch?.invoke() }
    Column(modifier) {
        val reading = health.reading
        PlaneRow(stage::trainingPlane, onTraining, "", "Weight and steps", reading.detail, Icons.Rounded.Add, Icons.Rounded.Check, reading.on,
            Modifier.weight(HEALTH_READING)
                .then(if (reading.touch == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { touch(reading) })
                .semantics(mergeDescendants = true) { stateDescription = if (reading.on) "Connected" else "Not connected"; liveRegion = LiveRegionMode.Polite },
            headline = { ink -> health.headline?.let { HealthNumber(it, ink) } ?: ReadingName(ink) })
        val shares = draft.shares(health)
        if (shares.isNotEmpty()) Row(Modifier.weight(1f - HEALTH_READING)) {
            @Composable
            fun share(name: String, half: HealthHalf, plane: () -> Rect, ink: Color) {
                val touched = Modifier.weight(1f).fillMaxHeight().toggleable(half.on, remember { MutableInteractionSource() }, null, role = Role.Checkbox) { touch(half) }
                if (shares.size == 1) PlaneRow(plane, ink, "", name, half.detail, Icons.Rounded.Add, Icons.Rounded.Check, half.on, touched, { ShareName(name, it) })
                else PlaneCell(plane, ink, name, half, touched)
            }
            if (draft.trains) health.workouts?.let { share("Workouts", it, { stage.share.value }, onTraining) }
            if (draft.eats) health.food?.let { share("Food", it, { stage.food.value }, OF.onFood) }
        }
    }
}

/** What this person logs is what they can share. */
internal fun ProfileSetupDraft.shares(health: SetupHealth): List<HealthHalf> = listOfNotNull(health.workouts.takeIf { trains }, health.food.takeIf { eats })

@Composable
private fun smallPhone() = LocalConfiguration.current.screenHeightDp < 720

/** The page's main offer, so it is set over two lines and stands taller than the shares below it. */
@Composable
private fun ReadingName(ink: Color) = Column(Modifier.clearAndSetSemantics { text = AnnotatedString("Weight and steps") }.fitWidth(.36f)) {
    val style = PosterTitle.copy(fontSize = if (smallPhone()) 48.sp else 66.sp, lineHeight = .94.em, color = ink)
    BasicText("Weight", style = style, maxLines = 1, softWrap = false)
    BasicText("and steps", style = style, maxLines = 1, softWrap = false)
}

@Composable
private fun HealthNumber(said: HealthHeadline, ink: Color) = if (said.unit.isEmpty()) FitText(said.number, PosterTitle.copy(fontSize = 68.sp), color = ink) else Row {
    FitText(said.number, bigFigure(if (smallPhone()) 76.sp else 108.sp), Modifier.weight(1f, fill = false).alignByBaseline(), ink)
    Text(said.unit, Modifier.alignByBaseline().padding(start = 8.dp), color = ink, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
}

@Composable
private fun ShareName(name: String, ink: Color) = FitText(name, PosterTitle.copy(fontSize = if (LocalConfiguration.current.screenWidthDp < 360) 31.sp else 44.sp), color = ink)

/** Half a row wide: the mark stands above the name instead of beside it. */
@Composable
private fun PlaneCell(plane: () -> Rect, onPlane: Color, name: String, half: HealthHalf, modifier: Modifier) =
    OnPlane(plane, onPlane, MaterialTheme.colorScheme.onSurface, modifier) { ink ->
        Box(Modifier.fillMaxSize().padding(start = 24.dp, end = 10.dp).padding(vertical = 14.dp)) {
            Icon(if (half.on) Icons.Rounded.Check else Icons.Rounded.Add, null, Modifier.align(Alignment.TopEnd).size(28.dp), tint = ink)
            Column(Modifier.align(Alignment.BottomStart)) {
                ShareName(name, ink)
                Text(half.detail, color = ink, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
