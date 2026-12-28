package io.github.ahadgitit.ledger.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One family of line icons on a 24 grid. */
object Ico {
    private fun of(vararg d: String): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        d.forEach { addPath(addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
    }.build()
    val today = of("M4 11 L12 4 L20 11 V19 A1 1 0 0 1 19 20 H5 A1 1 0 0 1 4 19 Z", "M10 20 V14 H14 V20")
    val spending = of("M5 20 V12", "M12 20 V5", "M19 20 V9", "M3 20 H21")
    val entries = of("M8 6 H20", "M8 12 H20", "M8 18 H20", "M4 6 H4.01", "M4 12 H4.01", "M4 18 H4.01")
    val plan = of("M4 17 L9.5 11.5 L13.5 14.5 L20 7", "M15.5 7 H20 V11.5", "M4 21 H20")
    val insights = of("M9 18 H15", "M10 21 H14", "M12 3 A6 6 0 0 0 8.5 13.9 C9 14.4 9 15 9 15.5 H15 C15 15 15 14.4 15.5 13.9 A6 6 0 0 0 12 3 Z")
    val add = of("M12 5 V19", "M5 12 H19")
    val close = of("M6 6 L18 18", "M18 6 L6 18")
    val check = of("M5 12.5 L10 17.5 L19 7.5")
    val settings = of("M4 7 H13", "M17 7 H20", "M4 17 H7", "M11 17 H20", "M15 5 A2 2 0 1 0 15 9 A2 2 0 1 0 15 5", "M9 15 A2 2 0 1 0 9 19 A2 2 0 1 0 9 15")
    val download = of("M12 4 V15", "M7 10.5 L12 15.5 L17 10.5", "M5 20 H19")
    val refresh = of("M20 5 V10 H15", "M19.5 10 A8 8 0 1 0 20 14")
    val search = of("M11 5 A6 6 0 1 0 11 17 A6 6 0 1 0 11 5", "M15.5 15.5 L20 20")
    val left = of("M15 6 L9 12 L15 18")
    val right = of("M9 6 L15 12 L9 18")
    val down = of("M6 9 L12 15 L18 9")
    val trash = of("M5 7 H19", "M10 7 V4 H14 V7", "M7 7 L8 20 H16 L17 7")
    val edit = of("M4 20 L5 16 L16 5 L19 8 L8 19 Z")
    val cloud = of("M7 18 A4 4 0 0 1 7 10 A5.5 5.5 0 0 1 17.6 9.5 A4.3 4.3 0 0 1 17 18 Z")
    val alert = of("M12 4 L21 19.5 H3 Z", "M12 10 V14", "M12 16.8 H12.01")
    val calendar = of("M5 6 H19 V20 H5 Z", "M5 10.5 H19", "M9 4 V7", "M15 4 V7")
    val lock = of("M6 11 H18 V20 H6 Z", "M8.5 11 V8 A3.5 3.5 0 0 1 15.5 8 V11")
}
