package io.github.ahadgitit.ledger.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahadgitit.ledger.R
import io.github.ahadgitit.ledger.core.Cats

/** The web app's dark palette, so the two read as one thing. */
object C {
    val bg = Color(0xFF111418); val panel = Color(0xFF1C2127); val raise = Color(0xFF252A31); val line = Color(0xFF2F343C); val line2 = Color(0xFF383E47); val grid = Color(0xFF2A3038); val axis = Color(0xFF404854)
    val ink = Color(0xFFF6F7F9); val ink2 = Color(0xFFABB3BF); val muted = Color(0xFF8F99A8); val accent = Color(0xFF4C90F0); val accent2 = Color(0xFF2D72D2); val tint = Color(0xFF1F3147); val tintInk = Color(0xFFB4D2FA)
    val good = Color(0xFF32A467); val warning = Color(0xFFFAB219); val serious = Color(0xFFEC835A); val critical = Color(0xFFE76A6E); val grey = Color(0xFF5F6B7C)
    private val slots = listOf(grey, Color(0xFF3987E5), Color(0xFFD95926), Color(0xFF199E70), Color(0xFFC98500), Color(0xFFD55181), Color(0xFF008300), Color(0xFF9085E9), Color(0xFFE66767))
    fun cat(lower: String) = slots[Cats.slot(lower)]
}
@OptIn(ExperimentalTextApi::class)
private fun family(res: Int) = FontFamily(listOf(400, 500, 600, 700).map { Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Inter = family(R.font.inter)
val Mono = family(R.font.jetbrains_mono)

object T {
    val title = TextStyle(fontFamily = Inter, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp, letterSpacing = (-0.2).sp)
    val head = TextStyle(fontFamily = Inter, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 21.sp)
    val strong = body.copy(fontWeight = FontWeight.SemiBold)
    val small = TextStyle(fontFamily = Inter, fontSize = 13.sp, lineHeight = 18.sp)
    val cap = TextStyle(fontFamily = Inter, fontSize = 12.sp, lineHeight = 16.sp)
    val hero = TextStyle(fontFamily = Mono, fontSize = 40.sp, fontWeight = FontWeight.SemiBold, lineHeight = 46.sp, letterSpacing = (-1.5).sp)
    val fig = TextStyle(fontFamily = Mono, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp, letterSpacing = (-0.5).sp)
    val num = TextStyle(fontFamily = Mono, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp, letterSpacing = (-0.2).sp)
    val numS = num.copy(fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable fun LedgerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent, onPrimary = Color(0xFF08192E), primaryContainer = C.tint, onPrimaryContainer = C.tintInk, secondary = C.accent, onSecondary = Color(0xFF08192E), secondaryContainer = C.tint, onSecondaryContainer = C.tintInk,
            background = C.bg, onBackground = C.ink, surface = C.bg, onSurface = C.ink, surfaceVariant = C.raise, onSurfaceVariant = C.ink2, outline = C.axis, outlineVariant = C.line, error = C.critical, onError = Color.Black,
            surfaceContainerLowest = C.bg, surfaceContainerLow = C.panel, surfaceContainer = C.panel, surfaceContainerHigh = C.raise, surfaceContainerHighest = C.raise, inverseSurface = C.raise, inverseOnSurface = C.ink, inversePrimary = C.accent, surfaceTint = Color.Transparent,
        ),
        typography = Typography(titleLarge = T.title, titleMedium = T.head, bodyLarge = T.body, bodyMedium = T.small.copy(fontSize = 14.sp), bodySmall = T.cap, labelLarge = T.strong.copy(fontSize = 14.sp), labelMedium = T.cap.copy(fontWeight = FontWeight.Medium), labelSmall = T.cap, headlineSmall = T.title),
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(24.dp)),
    ) { CompositionLocalProvider(LocalTextStyle provides T.body, LocalContentColor provides C.ink, content = content) }
}
