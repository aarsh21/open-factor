package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale

private const val MONTHS_SHOWN = 3L

/** Where the weight is, where it has been, then every reading with how far it moved. */
@Composable
internal fun WeightHistory(data: AppData, onWeight: (String) -> Unit, onCharts: () -> Unit) {
    val today = rememberToday()
    val pounds = data.preferences.pounds
    val unit = if (pounds) "lb" else "kg"
    val records = remember(data.scaleWeights) { data.scaleWeights.sortedByDescending { it.date } }
    val trend = remember(data.scaleWeights, today) { data.scaleWeights.weightTrend(today) }
    val recent = remember(trend) { trend.lastOrNull()?.date?.minusMonths(MONTHS_SHOWN)?.let { from -> trend.filter { it.date >= from } }.orEmpty() }
    // One precision for the whole column, so the digits line up.
    val factor = if (pounds) 2.2046226218 else 1.0
    val decimals = if (records.any { (it.weightKg * factor).bodyNumber(2) != (it.weightKg * factor).bodyNumber(1) }) 2 else 1
    fun figure(value: Double) = String.format(Locale.US, "%.${decimals}f", value * factor)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = 112.dp)) {
        if (records.isEmpty()) item { EmptyContent("No weigh-ins yet", "Log your weight now and then, and its trend shows up here.", "Log weight", { onWeight("") }, loud = true) }
        trend.lastOrNull()?.let { latest ->
            item(key = "now") {
                Column(Modifier.padding(top = 20.dp)) {
                    BigNumber(latest.averageKg.bodyWeightNumber(pounds, 1), unit)
                    Text("7-day average · ${latest.weightKg.bodyWeightNumber(pounds)} $unit ${latest.date.dayTitle(today).inSentence()}", color = OF.muted)
                    if (recent.size > 1) WeightTrendPlot(recent, pounds, Modifier.padding(top = 12.dp).fillMaxWidth().height(150.dp))
                }
            }
        }
        if (records.isNotEmpty()) {
            item(key = "actions") {
                Row(Modifier.padding(top = 22.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryAction("Log weight", { onWeight("") }, Modifier.weight(1f), icon = Icons.Rounded.Add)
                    QuietAction("View charts", Icons.Rounded.ShowChart, onCharts, Modifier.heightIn(min = 52.dp))
                }
            }
            item(key = "title") { Text("Weigh-ins", Modifier.padding(top = 22.dp, bottom = 6.dp).semantics { heading() }, style = SectionStyle) }
        }
        items(records.size, key = { records[it].id }) { index ->
            val record = records[index]
            val change = records.getOrNull(index + 1)?.let { record.weightKg - it.weightKg }
            HistoryRow(record.date.dayTitle(today), record.bodyFatPercent?.let { "${it.bodyNumber()}% body fat" }.orEmpty(), "Edit weight ${record.date}",
                Modifier.itemMotion(this), { onWeight(record.id) }) {
                // A step up or down is information, not a verdict: no red, no green.
                if (change != null) Text(figure(change).signed(), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                Text("${figure(record.weightKg)} $unit", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
}

@Composable
internal fun MeasurementHistory(data: AppData, onMeasurements: (String) -> Unit, onCharts: () -> Unit) {
    val today = rememberToday()
    val records = remember(data.bodyMeasurements) { data.bodyMeasurements.sortedByDescending { it.date } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = 112.dp)) {
        if (records.isEmpty()) item {
            EmptyContent("No measurements yet", "Keep a tape measurement or two, or your own estimate of body fat.", "Log measurements", { onMeasurements("") }, loud = true)
        } else item(key = "actions") {
            Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryAction("Log measurements", { onMeasurements("") }, Modifier.weight(1f), icon = Icons.Rounded.Add)
                QuietAction("Charts", Icons.Rounded.ShowChart, onCharts, Modifier.heightIn(min = 52.dp))
            }
        }
        items(records, key = { it.id }) { record ->
            val values = listOfNotNull(record.visualBodyFatPercent?.let { "Body fat ${it.bodyNumber()}%" }) +
                BodyMeasurement.entries.filter { it in record.centimeters }.map { "${it.label} ${record.centimeters.getValue(it).bodyNumber()} cm" }
            HistoryRow(record.date.dayTitle(today), values.take(3).joinToString(" · ") + if (values.size > 3) " and ${values.size - 3} more" else "",
                "Edit measurements ${record.date}", Modifier.itemMotion(this), { onMeasurements(record.id) }) {}
        }
    }
}

/** One dated record. The whole row opens it, so no pencil is needed to say so. */
@Composable
private fun HistoryRow(title: String, detail: String, action: String, modifier: Modifier, onClick: () -> Unit, value: @Composable () -> Unit) {
    OpenRows(modifier.actionRow(onClick = onClick).semantics { contentDescription = action }, inset = Gutter) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = Gutter, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title)
                if (detail.isNotEmpty()) Text(detail, color = OF.muted, style = MaterialTheme.typography.bodyMedium)
            }
            value()
        }
    }
}

private fun String.signed(): String = if (none { it in '1'..'9' }) "same" else if (startsWith("-")) "−" + drop(1) else "+$this"
