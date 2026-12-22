package org.openfactor.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Bars in a viewfinder. The Material set only has the square code, which is not what a pack carries. */
internal val ScanIcon: ImageVector by lazy {
    ImageVector.Builder("Scan", 24.dp, 24.dp, 24f, 24f).apply {
        val ink = SolidColor(Color.Black)
        path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(3f, 7.5f); verticalLineTo(5.5f); arcTo(2f, 2f, 0f, false, true, 5f, 3.5f); horizontalLineTo(7f)
            moveTo(17f, 3.5f); horizontalLineTo(19f); arcTo(2f, 2f, 0f, false, true, 21f, 5.5f); verticalLineTo(7.5f)
            moveTo(21f, 16.5f); verticalLineTo(18.5f); arcTo(2f, 2f, 0f, false, true, 19f, 20.5f); horizontalLineTo(17f)
            moveTo(7f, 20.5f); horizontalLineTo(5f); arcTo(2f, 2f, 0f, false, true, 3f, 18.5f); verticalLineTo(16.5f)
        }
        path(stroke = ink, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round) {
            moveTo(7.4f, 8f); verticalLineTo(16f)
            moveTo(13.6f, 8f); verticalLineTo(16f)
            moveTo(16.6f, 8f); verticalLineTo(16f)
        }
        path(stroke = ink, strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round) { moveTo(10.4f, 8.4f); verticalLineTo(15.6f) }
    }.build()
}
