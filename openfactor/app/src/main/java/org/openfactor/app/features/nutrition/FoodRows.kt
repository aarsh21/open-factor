package org.openfactor.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal val ExpandMoreIcon: ImageVector get() = Icons.Rounded.ExpandMore
internal val CheckIcon: ImageVector get() = Icons.Rounded.Check

@Composable
internal fun FoodListTitle(text: String) = Eyebrow(text, Modifier.padding(horizontal = 18.dp).padding(top = 18.dp, bottom = 6.dp).semantics { heading() })

/** The plus logs what the row shows; the row itself opens the amount. */
@Composable
internal fun FoodRow(food: Food, amount: FoodAmount, onOpen: () -> Unit, addLabel: String = "Log", onAdd: () -> Boolean) {
    val serving = remember(food, amount) { amount.serving() }
    FoodListRow(
        title = food.name, tag = food.brand.ifEmpty { if (food.state == "raw" && food.category !in eatenRaw) "raw" else "" },
        detail = "${serving.amountNote()}${weightNote(amount)}", kcal = serving.kcalShort,
        spoken = serving.nutrients.kcal.kcalText(), addLabel = "$addLabel ${serving.amountLabel()} ${food.name}", onOpen = onOpen, onAdd = onAdd,
    )
}

/** Nobody needs telling that a banana is raw; for rice or chicken it changes every number. */
private val eatenRaw = setOf("Fruit", "Dry fruit & nuts", "Fats", "Spices", "Sugar & sweeteners")

/** Home measures always say what they weigh, unless the measure already does. */
internal fun weightNote(amount: FoodAmount): String =
    if (amount.measure.isPlainWeight || amount.count == 1.0 && " ml" in amount.measure.label || amount.measure.label.contains(amount.grams.foodNumber() + " " + amount.food.unit)) ""
    else " · ${amount.grams.foodNumber()} ${amount.food.unit}"

@Composable
internal fun ServingRow(serving: FoodServing, addLabel: String = "Log", onAdd: () -> Boolean) = FoodListRow(serving.name, "", serving.amountNote(), serving.kcalShort,
    serving.nutrients.kcal.kcalText(), "$addLabel ${serving.name}", { onAdd() }, onAdd)

@Composable
internal fun SavedMealRow(meal: SavedMeal, onOpen: () -> Unit, onAdd: () -> Boolean) {
    val total = meal.items.sumOf { it.nutrients.kcal }
    FoodListRow(meal.name, "", meal.items.joinToString { it.name }, total.wholeNumber(), total.kcalText(), "Log ${meal.name}", onOpen, onAdd)
}

@Composable
private fun FoodListRow(
    title: String, tag: String, detail: String, kcal: String, spoken: String, addLabel: String, onOpen: () -> Unit, onAdd: () -> Boolean,
) {
    Row(Modifier.fillMaxWidth().actionRow(onClick = onOpen).heightIn(min = 64.dp).padding(start = 18.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(if (tag.isEmpty()) detail else "$tag · $detail", color = OF.muted, style = MaterialTheme.typography.bodySmall,
                maxLines = if (LocalDensity.current.fontScale > 1.4f) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.padding(horizontal = 6.dp).clearAndSetSemantics { contentDescription = spoken }, horizontalAlignment = Alignment.End) {
            Text(kcal, style = MaterialTheme.typography.bodyLarge)
            Text("kcal", color = OF.muted, style = MaterialTheme.typography.labelSmall)
        }
        AddButton(addLabel, onAdd)
    }
}

/** A check answers the tap where the finger is, then the plus returns for another. */
@Composable
private fun AddButton(label: String, onAdd: () -> Boolean) {
    var taps by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    val motion = LocalAppMotionEnabled.current
    LaunchedEffect(taps) { if (taps > 0) { done = true; delay(1_100); done = false } }
    val press = remember { MutableInteractionSource() }
    IconButton({ if (onAdd()) taps++ }, Modifier.size(48.dp).pressFeedback(press).semantics { contentDescription = label }, interactionSource = press) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(OF.elevated), contentAlignment = Alignment.Center) {
            AnimatedContent(done, transitionSpec = {
                if (!motion) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                else (fadeIn(tween(AppMotion.State)) + scaleIn(tween(AppMotion.State, easing = AppMotion.EaseOut), .8f)) togetherWith fadeOut(tween(AppMotion.Quick))
            }, label = "added") { added ->
                if (added) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = OF.complete)
                else Icon(Icons.Rounded.Add, null, Modifier.size(20.dp), tint = OF.foodMark)
            }
        }
    }
}

@Composable
internal fun FoodActionRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().actionRow(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(OF.elevated), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), tint = OF.foodMark) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, color = OF.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
