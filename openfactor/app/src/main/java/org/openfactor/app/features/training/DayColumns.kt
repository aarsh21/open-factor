package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private const val WeekLong = 7

/**
 * One column per day across the whole width of its parent, each as tall as that day against the best one. A
 * day without sets is a line on the floor, not a zero-height bar. The numbers are announced by whatever holds
 * the picture, so it stays out of the accessibility tree.
 */
@Composable
internal fun DayColumns(days: List<Pair<LocalDate, Int>>, modifier: Modifier = Modifier, height: Dp = 96.dp) {
    if (days.isEmpty()) return
    val today = rememberToday()
    val most = days.maxOf { it.second }.coerceAtLeast(1)
    val lit = OF.accent
    val floor = OF.line
    val ink = MaterialTheme.colorScheme.onPrimary
    val measurer = rememberTextMeasurer()
    val figure = MaterialTheme.typography.titleMedium.copy(color = ink, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val short = days.size <= WeekLong
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val gap = if (short) 3.dp.toPx() else 2.dp.toPx()
            val slot = (size.width + gap) / days.size
            val corner = CornerRadius((if (short) 4.dp else 2.dp).toPx())
            days.forEachIndexed { index, (_, sets) ->
                val at = if (layoutDirection == LayoutDirection.Ltr) index else days.lastIndex - index
                val tall = if (sets == 0) 3.dp.toPx() else (size.height * sets / most).coerceAtLeast(8.dp.toPx())
                val place = Offset(at * slot, size.height - tall)
                drawRoundRect(if (sets == 0) floor else lit, place, Size(slot - gap, tall), corner)
                if (short && sets > 0) {
                    val label = measurer.measure(sets.toString(), figure, maxLines = 1)
                    // Drawn only where it fits whole: the big number above has the total either way.
                    if (label.size.height + 8.dp.toPx() < tall && label.size.width < slot - gap)
                        drawText(label, topLeft = Offset(place.x + (slot - gap - label.size.width) / 2, place.y + 6.dp.toPx()))
                }
            }
        }
        if (short) Row(Modifier.fillMaxWidth()) {
            days.forEach { (date, _) ->
                val now = date == today
                Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center,
                    color = if (now) MaterialTheme.colorScheme.onSurface else OF.muted, fontSize = 12.sp, lineHeight = 16.sp,
                    fontWeight = if (now) FontWeight.Bold else FontWeight.Medium)
            }
        } else Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(days.first(), days[days.size / 2], days.last()).forEach { (date, _) ->
                Text(date.dayOfMonth.toString(), color = OF.muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
