package dev.uredo

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * A leaf has two sides. Reading happens on the lit upper side, code lives on the dark underside,
 * where rust fungus actually grows. Orange always means "owns this"; teal is a shared borrow and
 * pink an exclusive one, in the memory views, in the syntax colours and in the lessons alike.
 */
class Side(
    val dark: Boolean,
    val ground: Color, val raised: Color, val vein: Color,
    val ink: Color, val quiet: Color,
    val spore: Color, val sporeText: Color, val onSpore: Color,
    val shared: Color, val excl: Color, val good: Color,
)

val Upper = Side(
    false, Color(0xFFC9DB8C), Color(0xFFDCE9AE), Color(0xFFA9C163),
    Color(0xFF17301F), Color(0xFF3B5534),
    Color(0xFFE2470F), Color(0xFF9A2A04), Color(0xFF1C0C04),
    Color(0xFF07605A), Color(0xFF961563), Color(0xFF1F5B25),
)
val Under = Side(
    true, Color(0xFF0F2118), Color(0xFF193226), Color(0xFF2F4F3B),
    Color(0xFFE4EFC8), Color(0xFF9FB78E),
    Color(0xFFFF7A2A), Color(0xFFFF9A57), Color(0xFF22100A),
    Color(0xFF7FD6C2), Color(0xFFF2A6D8), Color(0xFFA9DB6C),
)

val LocalSide = staticCompositionLocalOf { Upper }
val side: Side @Composable @ReadOnlyComposable get() = LocalSide.current

@Composable fun Leaf(night: Int, content: @Composable () -> Unit) {
    val dark = when (night) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalSide provides if (dark) Under else Upper, content = content)
}
/** Anything that holds code is drawn on the underside, whatever the theme. */
@Composable fun Underside(content: @Composable () -> Unit) = CompositionLocalProvider(LocalSide provides Under, content = content)

@OptIn(ExperimentalTextApi::class)
object Type {
    private fun rec(w: Int, mono: Float, casual: Float, slant: Float = 0f) = Font(
        R.font.recursive, FontWeight(w), if (slant != 0f) FontStyle.Italic else FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("wght", w.toFloat()), FontVariation.Setting("MONO", mono),
            FontVariation.Setting("CASL", casual), FontVariation.Setting("slnt", slant), FontVariation.Setting("CRSV", if (slant != 0f) 1f else 0f),
        ),
    )
    val prose = FontFamily(rec(400, 0f, .45f), rec(700, 0f, .45f), rec(400, 0f, .7f, -12f))
    val code = FontFamily(rec(420, 1f, 0f), rec(700, 1f, 0f), rec(420, 1f, .6f, -12f))

    private val grown = HashMap<Int, FontFamily>()
    /** The display face swells from a sliver to a slab. [m] is mastery, 0 to 1. */
    fun word(m: Float): FontFamily = grown.getOrPut((m.coerceIn(0f, 1f) * 20).toInt()) {
        val t = (m.coerceIn(0f, 1f) * 20).toInt() / 20f
        FontFamily(Font(R.font.anybody, FontWeight.Normal, variationSettings = FontVariation.Settings(
            FontVariation.Setting("wdth", 50 + 92 * t), FontVariation.Setting("wght", 260 + 620 * t))))
    }
    val slab = FontFamily(Font(R.font.anybody, FontWeight.Normal, variationSettings = FontVariation.Settings(
        FontVariation.Setting("wdth", 82f), FontVariation.Setting("wght", 820f))))
}

@Composable fun body(size: TextUnit = 17.sp, color: Color = side.ink) = TextStyle(fontFamily = Type.prose, fontSize = size, lineHeight = 1.5.em, color = color)
@Composable fun code(size: TextUnit = 14.sp, color: Color = side.ink) = TextStyle(fontFamily = Type.code, fontSize = size, lineHeight = 1.5.em, color = color, fontFeatureSettings = "liga 0, calt 0")
@Composable fun label(color: Color = side.quiet, size: TextUnit = 13.sp) = TextStyle(fontFamily = Type.prose, fontSize = size, lineHeight = 1.35.em, color = color)
@Composable fun head(size: TextUnit = 30.sp, color: Color = side.ink) = TextStyle(fontFamily = Type.slab, fontSize = size, lineHeight = 1.05.em, color = color)
