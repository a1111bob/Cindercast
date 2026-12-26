package io.github.ravindren_sm.cindercast.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ravindren_sm.cindercast.data.ThemePreset

data class ColorPalette(
    val bgCanvas: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val surfaceEmpty: Color,
    val focusRing: Color,
    val accentPrimary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val statusSuccess: Color,
    val statusWarning: Color,
    val statusError: Color,
)

val ClassicSlatePalette = ColorPalette(
    bgCanvas = Color(0xFF0B0E14),
    surface1 = Color(0xFF141923),
    surface2 = Color(0xFF1D2432),
    surface3 = Color(0xFF283142),
    surfaceEmpty = Color(0xFF10141C),
    focusRing = Color(0xFFF8FAFC),
    accentPrimary = Color(0xFF38BDF8),
    textPrimary = Color(0xFFF3F6FA),
    textSecondary = Color(0xFFA6B3C6),
    statusSuccess = Color(0xFF34D399),
    statusWarning = Color(0xFFFBBF24),
    statusError = Color(0xFFF87171),
)

val EmberCinemaPalette = ColorPalette(
    bgCanvas = Color(0xFF121110),
    surface1 = Color(0xFF1B1917),
    surface2 = Color(0xFF262320),
    surface3 = Color(0xFF332F2B),
    surfaceEmpty = Color(0xFF161412),
    focusRing = Color(0xFFE7E2DA),
    accentPrimary = Color(0xFFF59E0B),
    textPrimary = Color(0xFFEAE5DD),
    textSecondary = Color(0xFFA8A29E),
    statusSuccess = Color(0xFF34D399),
    statusWarning = Color(0xFFFBBF24),
    statusError = Color(0xFFF87171),
)

val WarmSlatePalette = ColorPalette(
    bgCanvas = Color(0xFF141518),
    surface1 = Color(0xFF1C1E23),
    surface2 = Color(0xFF252830),
    surface3 = Color(0xFF30343E),
    surfaceEmpty = Color(0xFF17191D),
    focusRing = Color(0xFFECE9E2),
    accentPrimary = Color(0xFFF59E0B),
    textPrimary = Color(0xFFF0EDE6),
    textSecondary = Color(0xFFA6ABB5),
    statusSuccess = Color(0xFF34D399),
    statusWarning = Color(0xFFFBBF24),
    statusError = Color(0xFFF87171),
)

val OledWarmPalette = ColorPalette(
    bgCanvas = Color(0xFF0D0C0B),
    surface1 = Color(0xFF161412),
    surface2 = Color(0xFF201D1A),
    surface3 = Color(0xFF2C2824),
    surfaceEmpty = Color(0xFF12100E),
    focusRing = Color(0xFFEAE4DA),
    accentPrimary = Color(0xFFEAB308),
    textPrimary = Color(0xFFEDE8DF),
    textSecondary = Color(0xFFA39D93),
    statusSuccess = Color(0xFF34D399),
    statusWarning = Color(0xFFFBBF24),
    statusError = Color(0xFFF87171),
)

fun paletteFor(preset: ThemePreset): ColorPalette = when (preset) {
    ThemePreset.EMBER_CINEMA -> EmberCinemaPalette
    ThemePreset.WARM_SLATE -> WarmSlatePalette
    ThemePreset.OLED_WARM -> OledWarmPalette
    ThemePreset.CLASSIC_SLATE -> ClassicSlatePalette
}

/*
 * Design tokens for the 10-foot UI. Backed by Compose snapshot state so switching Appearance
 * presets (Ember Cinema / Warm Slate / OLED Warm / Classic Slate) or fonts updates every screen
 * immediately without restarting the app. Defaults match ClassicSlatePalette for existing tests.
 */
object Tokens {
    private var activePalette: ColorPalette by mutableStateOf(ClassicSlatePalette)
    private var activeFontFamily: FontFamily by mutableStateOf(FontFamily.Default)

    fun apply(preset: ThemePreset, fontFamily: FontFamily) {
        activePalette = paletteFor(preset)
        activeFontFamily = fontFamily
    }

    fun resetDefaults() {
        activePalette = ClassicSlatePalette
        activeFontFamily = FontFamily.Default
    }

    // Color: dark TV system, about 60% canvas, 30% surfaces, 10% accent.
    val BgCanvas: Color get() = activePalette.bgCanvas
    val Surface1: Color get() = activePalette.surface1       // resting cards, rails, settings panes
    val Surface2: Color get() = activePalette.surface2       // selected categories, populated cells
    val Surface3: Color get() = activePalette.surface3       // focused row/card
    val SurfaceEmpty: Color get() = activePalette.surfaceEmpty   // "No information" cells, skeletons
    val FocusRing: Color get() = activePalette.focusRing      // 3 dp, visible at 3 m
    val AccentPrimary: Color get() = activePalette.accentPrimary  // nav underline, progress, "now" line
    val TextPrimary: Color get() = activePalette.textPrimary
    val TextSecondary: Color get() = activePalette.textSecondary
    val StatusSuccess: Color get() = activePalette.statusSuccess  // always paired with a text label
    val StatusWarning: Color get() = activePalette.statusWarning
    val StatusError: Color get() = activePalette.statusError

    private val letterSpacingForActiveFont
        get() = if (activeFontFamily == FontFamily.Default) 0.sp else 0.3.sp

    // Type scale: nothing below 24 sp for body text.
    val Display: TextStyle
        get() = TextStyle(fontFamily = activeFontFamily, fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold, letterSpacing = letterSpacingForActiveFont)
    val TitleLarge: TextStyle
        get() = TextStyle(fontFamily = activeFontFamily, fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = letterSpacingForActiveFont)
    val TitleMedium: TextStyle
        get() = TextStyle(fontFamily = activeFontFamily, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = letterSpacingForActiveFont)
    val BodyLarge: TextStyle
        get() = TextStyle(fontFamily = activeFontFamily, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = letterSpacingForActiveFont)
    val Body: TextStyle
        get() = TextStyle(fontFamily = activeFontFamily, fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.Normal, letterSpacing = letterSpacingForActiveFont)
    /** Channel numbers, clocks, timecodes: tabular figures so digits do not jitter. */
    val Mono = TextStyle(
        fontFamily = FontFamily.Monospace, fontSize = 24.sp, lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
    )
}

/** 8 dp grid and TV overscan margins (2.5% of 1920 x 1080). */
object Spacing {
    val SafeHorizontal = 48.dp
    val SafeVertical = 27.dp
    val S1 = 8.dp    // icon-to-label gap, badge spacing
    val S2 = 16.dp   // card padding, dense list gap
    val S3 = 24.dp   // grid gutters, button groups
    val S4 = 32.dp   // shelf spacing, column gutters
    /**
     * Inner padding of a horizontal row of cards. A focused card grows by [FocusStyle.CardScale] (about 7 dp each side on a
     * 220 dp tile); without room on every side, including the start, the first card is cut off at the row's edge.
     */
    val CardRow = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 16.dp)
}

object Radii {
    val Sm = 8.dp    // badges, guide cells
    val Md = 12.dp   // cards, buttons
    val Lg = 16.dp   // modals, panels
}

/** Focus visuals shared by every focusable component. */
object FocusStyle {
    val RingWidth = 3.dp
    const val CardScale = 1.06f
}

/** WCAG 2.x contrast ratio between two opaque 0xRRGGBB colors. Pure math, unit-tested. */
object Contrast {
    fun ratio(a: Long, b: Long): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(rgb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((rgb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}
