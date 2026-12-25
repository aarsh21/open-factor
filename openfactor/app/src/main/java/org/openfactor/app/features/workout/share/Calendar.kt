package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.sqrt

private const val WEEK = 7
/** A day without a weight is as large as most: nobody knows how much it was. */
private const val UNKNOWN = .5

/** The month as a calendar, weeks from Monday. A trained day is a full circle, the larger the more was lifted; what has not come yet is barely there. */
@Composable
internal fun CalendarCard(month: PostedMonth, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground, FullShade) {
    val story = shape == ShareShape.STORY
    val measurer = rememberTextMeasurer(cacheSize = 80)
    Column(Modifier.fillMaxSize().padding(top = shape.top, bottom = if (story) shape.bottom else 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Signature("${month.workouts} workouts", ground.ink)
        FitText(month.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), PosterTitle.copy(fontSize = if (story) 124.sp else 100.sp), Modifier.padding(horizontal = 16.dp).padding(top = if (story) 10.dp else 0.dp), ground.figure)
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).padding(top = if (story) 14.dp else 4.dp)) { days(month, ground, measurer, built()) }
    }
}

private fun DrawScope.days(month: PostedMonth, ground: ShareGround, measurer: TextMeasurer, built: Float) {
    val before = month.month.atDay(1).dayOfWeek.value - 1
    val length = month.month.lengthOfMonth()
    val weeks = (before + length + WEEK - 1) / WEEK
    val column = size.width / WEEK
    val row = (size.height / weeks).coerceAtMost(column * 1.35f)
    val type = WordStyle.copy(fontSize = 18.sp, lineHeight = 22.sp, fontFeatureSettings = "tnum")
    val paper = if (ground.photo != null) ground.colour else ground.plane.colour
    for (day in 1..length) {
        val centre = Offset((before + day - 1) % WEEK * column + column / 2, (before + day - 1) / WEEK * row + row / 2)
        val trained = day in month.days
        if (trained) {
            val much = sqrt(month.days[day] ?: UNKNOWN).toFloat()
            val radius = (column * (.33f + .19f * much)).coerceAtMost(row * .54f)
            drawCircle(ground.figure, radius * arrived(built, day, length), centre)
        }
        val number = measurer.measure("$day", if (trained) type.copy(fontWeight = FontWeight.Bold) else type.copy(fontWeight = FontWeight.Medium))
        val ink = if (trained) paper else ground.ink.copy(alpha = if (day < month.today) .5f else .2f)
        drawText(number, ink, Offset(centre.x - number.size.width / 2f, centre.y - number.size.height / 2f))
    }
}
