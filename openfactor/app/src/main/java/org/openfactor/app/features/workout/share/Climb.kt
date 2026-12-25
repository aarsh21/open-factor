package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect

/** As much of the way here as fits. Two points are not a climb, and neither is a flat line. */
internal fun List<Double>.climb(): List<Double>? = takeLast(16).takeIf { it.size >= 3 && it.last() > it.first() }

/** The workouts that led here, a [climb], as one solid slope from edge to edge. Today is where it ends. */
@Composable
internal fun Climb(shown: List<Double>, ink: Color, modifier: Modifier = Modifier, built: () -> Float = { 1f }) {
    Canvas(modifier) {
        val low = shown.min()
        val high = shown.max()
        val slope = Path().apply {
            moveTo(0f, size.height)
            shown.forEachIndexed { at, value ->
                lineTo(size.width * at / shown.lastIndex, size.height * (1 - FOOT - (1 - FOOT) * ((value - low) / (high - low)).toFloat()))
            }
            lineTo(size.width, size.height)
            close()
        }
        clipRect(right = size.width * built()) { drawPath(slope, ink) }
    }
}

/** The lowest point still stands on something. */
private const val FOOT = .16f
