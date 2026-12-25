package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private const val WEEK = 7
private const val OpenDay = .18f

/** The month as a wall, weeks from Monday. The days that were trained fill in one after another. */
@Composable
internal fun MonthBricks(month: PostedMonth, ink: Color, modifier: Modifier = Modifier, built: () -> Float = { 1f }) = Canvas(modifier) {
    val before = month.month.atDay(1).dayOfWeek.value - 1
    val length = month.month.lengthOfMonth()
    val weeks = (before + length + WEEK - 1) / WEEK
    val gap = 6.dp.toPx()
    val brick = Size((size.width - gap * (WEEK - 1)) / WEEK, ((size.height - gap * (weeks - 1)) / weeks).coerceAtLeast(1f).coerceAtMost((size.width - gap * (WEEK - 1)) / WEEK))
    val round = CornerRadius(4.dp.toPx())
    val upTo = built() * length
    for (day in 1..length) {
        val at = before + day - 1
        val place = Offset(at % WEEK * (brick.width + gap), at / WEEK * (brick.height + gap))
        val laid = if (day in month.days) (upTo - day + 1).coerceIn(0f, 1f) else 0f
        drawRoundRect(ink.copy(alpha = OpenDay + (1 - OpenDay) * laid), place, brick, round)
    }
}
