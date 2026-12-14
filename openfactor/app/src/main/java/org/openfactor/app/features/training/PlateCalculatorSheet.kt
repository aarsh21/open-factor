package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private fun plateText(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString()
    else "%.2f".format(java.util.Locale.US, value).trimEnd('0').trimEnd('.')

/**
 * Plates per side for a bar exercise. Works in the lifter's chosen unit with a standard plate set;
 * nothing is saved, so it never changes a logged set.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlateCalculatorSheet(initialKg: Double?, pounds: Boolean, onDismiss: () -> Unit) {
    val unit = if (pounds) "lb" else "kg"
    val bars = if (pounds) POUND_BARS else KILOGRAM_BARS
    val plates = if (pounds) POUND_PLATES else KILOGRAM_PLATES
    // Two decimals, unlike displayWeight's one, so 61.25 kg or 2.5 lb steps stay exact.
    var text by rememberSaveable(pounds) {
        mutableStateOf(initialKg?.takeIf { it > 0 }?.let { plateText(if (pounds) it * 2.2046226218 else it) }.orEmpty())
    }
    var bar by rememberSaveable(pounds) { mutableDoubleStateOf(bars.first()) }
    val target = text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..5000.0 }
    val load = target?.let { plateLoad(it, bar, plates) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OF.background,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp).testTag("plate-calculator"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Plate calculator", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onDismiss) { Icon(Icons.Rounded.Close, "Close plate calculator") }
            }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(),
                label = { Text("Total weight ($unit)") },
                singleLine = true,
                isError = text.isNotBlank() && target == null,
                supportingText = if (text.isNotBlank() && target == null) { { Text("Enter a weight from 0 to 5000") } } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Text("Bar", color = OF.muted, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                bars.forEach { option ->
                    FilterChip(bar == option, { bar = option }, label = { Text("${plateText(option)} $unit") })
                }
            }
            when {
                load == null -> Text("Enter the total you want on the bar.", color = OF.muted)
                load.belowBar -> Text("That is lighter than the ${plateText(bar)} $unit bar.", color = OF.muted)
                else -> {
                    Text("Each side", style = MaterialTheme.typography.titleMedium)
                    if (load.perSide.isEmpty()) Text("Just the bar.", color = OF.muted)
                    else PlateStack(load.perSide, unit, plates.max())
                    if (load.perSide.isNotEmpty()) Text(
                        load.perSide.groupingBy { it }.eachCount().entries
                            .joinToString(" + ") { (plate, count) -> if (count == 1) "${plateText(plate)}" else "$count × ${plateText(plate)}" }
                            + " $unit per side",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (!load.exact) Text(
                        "Closest without going over: ${plateText(load.loaded)} $unit. These plates can't make exactly ${plateText(load.target)} $unit.",
                        color = OF.muted, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlateStack(perSide: List<Double>, unit: String, heaviest: Double) {
    FlowRow(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "Plates per side: " + perSide.joinToString(", ") { "${plateText(it)} $unit" }
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        perSide.forEach { plate ->
            val height = (36 + 64 * (plate / heaviest)).dp
            // A fixed-height slot centres every plate on the bar's axis, as they sit on a sleeve.
            Box(Modifier.height(100.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.width(30.dp).height(height)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .14f + .5f * (plate / heaviest).toFloat()), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(plateText(plate), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                        color = if (plate / heaviest > .5) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
