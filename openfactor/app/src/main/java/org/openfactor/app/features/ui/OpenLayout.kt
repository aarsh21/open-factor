package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import kotlin.math.roundToInt

/*
 * The page is the surface. Content is grouped by size, space and a rule, never by a box around it. A fill
 * means "press me", "type here" or "I float above the page"; the one exception is a plane of the accent
 * that runs from edge to edge and shows the person's own data.
 */

/** The page margin every screen starts its text on. */
internal val Gutter = 18.dp

/** Reaches [by] past the padding of the parent on both sides, so rows and pictures can meet the screen edge. */
internal fun Modifier.bleed(by: Dp = Gutter): Modifier = layout { measurable, constraints ->
    val extra = (by * 2).roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra))
    val width = constraints.constrainWidth(placeable.width - extra)
    layout(width, constraints.constrainHeight(placeable.height)) { placeable.placeRelative((width - placeable.width) / 2, 0) }
}

/**
 * A group of rows that bring their own [inset]: the text lands on the page margin and the touch feedback
 * runs past it.
 */
@Composable
internal fun OpenRows(modifier: Modifier = Modifier, inset: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.bleed(inset).then(modifier).fillMaxWidth(), content = content)

/** The only line on a page: it separates neighbours and never encloses them. */
@Composable
internal fun Rule(modifier: Modifier = Modifier) = Spacer(modifier.fillMaxWidth().height(.5.dp).background(OF.line))

/** The box is the line height, so large type can sit close to what it belongs with. */
private val TightLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** One line that gets smaller before it would be cut, on narrow phones and at large font sizes. */
@Composable
internal fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, smallest: Float = .36f) =
    BasicText(text, modifier.fitWidth(smallest), style.copy(color = color), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

/** Measured once at full size and scaled as a layer, so a changing number never lays text out in a search for its size. */
internal fun Modifier.fitWidth(smallest: Float) = layout { measurable, constraints ->
    val room = constraints.maxWidth
    val placeable = measurable.measure(Constraints(maxWidth = if (constraints.hasBoundedWidth) (room / smallest).toInt() else Constraints.Infinity))
    val scale = if (constraints.hasBoundedWidth && placeable.width > room) room.toFloat() / placeable.width else 1f
    val lines = listOf<AlignmentLine>(FirstBaseline, LastBaseline).associateWith { (placeable[it] * scale).roundToInt() }
    layout((placeable.width * scale).roundToInt(), (placeable.height * scale).roundToInt(), lines) {
        placeable.placeRelativeWithLayer(0, 0) {
            scaleX = scale; scaleY = scale
            transformOrigin = TransformOrigin(if (layoutDirection == LayoutDirection.Ltr) 0f else 1f, 0f)
        }
    }
}

/** The number a screen is about, with its unit resting on the same line. */
@Composable
internal fun BigNumber(value: String, unit: String, modifier: Modifier = Modifier, size: TextUnit = 84.sp, color: Color = MaterialTheme.colorScheme.onSurface) =
    Row(modifier) {
        FitText(value, bigFigure(size), Modifier.weight(1f, fill = false).alignByBaseline(), color)
        if (unit.isNotEmpty()) Text(unit, Modifier.alignByBaseline().padding(start = 8.dp), color = OF.muted, fontSize = 18.sp, lineHeight = 24.sp,
            fontWeight = FontWeight.Medium, maxLines = 1)
    }

/** Tabular, tight figures at display size. */
internal fun bigFigure(size: TextUnit) = TextStyle(
    fontFamily = AppFonts.sans, fontWeight = FontWeight.SemiBold, fontSize = size, letterSpacing = (-.055).em, fontFeatureSettings = "tnum",
    lineHeight = .92.em, lineHeightStyle = TightLines,
)

/** A name set large in the display face: the poster's headline. */
internal val PosterTitle = TextStyle(
    fontFamily = AppFonts.serif, fontSize = 92.sp, letterSpacing = (-.04).em, lineHeight = 1.04.em, lineHeightStyle = TightLines,
)

/** A figure and what it counts, for the row of facts under a big number. */
@Composable
internal fun Figure(value: String, label: String, modifier: Modifier = Modifier, unit: String = "", below: @Composable () -> Unit = {}) =
    Column(modifier) {
        Row {
            Text(value, Modifier.alignByBaseline(), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.6).sp,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            if (unit.isNotEmpty()) Text(unit, Modifier.alignByBaseline().padding(start = 2.dp), color = OF.muted, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, softWrap = false)
        }
        Text(label, color = OF.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        below()
    }

/** How far along a short form is: one stretch per step, the way a set ring shows its sets. */
@Composable
internal fun StepBar(step: Int, steps: Int, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().semantics { contentDescription = "Step ${step + 1} of $steps" }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(steps) { Spacer(Modifier.weight(1f).height(3.dp).background(if (it <= step) MaterialTheme.colorScheme.onSurface else OF.line, OF.action)) }
    }
