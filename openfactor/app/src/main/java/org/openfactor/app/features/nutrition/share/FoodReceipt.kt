package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Only the receipt names the foods. Its type closes up on long days, with a line for the remaining count in each meal. */
@Composable
internal fun FoodReceipt(day: PostedDay, shape: ShareShape, ground: ShareGround) = Ground(ground, NoShade) {
    val paper = AppPalette.MONO.colors(dark = false)
    val ink = paper.content
    val room = shape.height - shape.top - shape.bottom
    val lines = day.receipt.size
    val height = ((room.value - 168f) / lines).coerceAtMost(26f)
    val text = TextStyle(fontFamily = AppFonts.mono, fontSize = (height * .78f).coerceAtMost(15f).sp, lineHeight = height.sp)
    val small = text.copy(fontSize = 11.sp, lineHeight = 15.sp)
    Column(Modifier.receiptSheet(shape, ground.photo != null) { 1f }.drawBehind { receiptPaper(paper.background) }
        .padding(horizontal = 16.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Open Factor", color = ink, style = PosterTitle.copy(fontSize = 36.sp))
        Text(day.date, color = ink, style = small)
        Perforation(ink)
        day.receipt.forEach { line ->
            Row(Modifier.fillMaxWidth().height(height.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                val style = if (line.heading) text.copy(fontWeight = FontWeight.Bold) else text
                Text(line.name, Modifier.weight(1f).padding(start = if (line.heading) 0.dp else 8.dp), ink, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (line.ai) Text("AI estimate", color = ink, style = style.copy(fontSize = text.fontSize * .8f), maxLines = 1)
                line.energy?.let { Text(it, color = ink, style = style) }
            }
        }
        Perforation(ink)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Total", color = ink, style = small)
            FitText("${day.kcal} kcal", bigFigure(28.sp), color = ink)
        }
        day.estimate?.let { Text(it, color = ink, style = small) }
    }
}
