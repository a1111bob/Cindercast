package io.github.ravindren_sm.cindercast.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import io.github.ravindren_sm.cindercast.R
import io.github.ravindren_sm.cindercast.data.AppearanceSettings
import io.github.ravindren_sm.cindercast.data.FontPreset

private val PlusJakartaFontFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
            Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
            Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
        )
    }.getOrDefault(FontFamily.Default)
}

private val AtkinsonFontFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font(R.font.atkinson_hyperlegible_regular, FontWeight.Normal),
            Font(R.font.atkinson_hyperlegible_bold, FontWeight.SemiBold),
            Font(R.font.atkinson_hyperlegible_bold, FontWeight.Bold),
        )
    }.getOrDefault(FontFamily.Default)
}

fun fontFamilyFor(preset: FontPreset): FontFamily = when (preset) {
    FontPreset.PLUS_JAKARTA -> PlusJakartaFontFamily
    FontPreset.ATKINSON -> AtkinsonFontFamily
    FontPreset.SYSTEM -> FontFamily.Default
}

/** Width of the canvas the design tokens are written for (the prototype's 1920 x 1080). */
const val DESIGN_WIDTH_PX = 1920f

/**
 * Pixels per dp so that 1 dp = 1 pixel of the design canvas, on any screen.
 *
 * Why: the tokens (48 px margins, 24 px body text, 3 px focus ring) are pixel values for a
 * 1920-pixel-wide screen. Android TV reports 320 dpi for a 1080p interface, which makes 1 dp two
 * pixels (a 960 x 540 dp screen), so unscaled token values come out twice too big. Measured on the
 * Fire TV Stick 4K Plus: 1920x1080 interface at 320 dpi; at that size the tab bar overflowed.
 */
fun designDensity(screenWidthPx: Float): Float = screenWidthPx / DESIGN_WIDTH_PX

@Composable
fun CindercastTheme(
    appearance: AppearanceSettings? = null,
    content: @Composable () -> Unit,
) {
    if (appearance != null) {
        Tokens.apply(appearance.theme, fontFamilyFor(appearance.font))
    }
    val bgCanvas = Tokens.BgCanvas
    val accentPrimary = Tokens.AccentPrimary
    val display = Tokens.Display
    val colors = remember(bgCanvas, accentPrimary) {
        darkColorScheme(
            primary = Tokens.AccentPrimary,
            onPrimary = Tokens.BgCanvas,
            background = Tokens.BgCanvas,
            onBackground = Tokens.TextPrimary,
            surface = Tokens.Surface1,
            onSurface = Tokens.TextPrimary,
            surfaceVariant = Tokens.Surface2,
            onSurfaceVariant = Tokens.TextSecondary,
            error = Tokens.StatusError,
            onError = Tokens.BgCanvas,
            border = Tokens.FocusRing,
        )
    }
    val typography = remember(display) {
        Typography(
            displaySmall = Tokens.Display,
            headlineMedium = Tokens.TitleLarge,
            headlineSmall = Tokens.TitleMedium,
            titleMedium = Tokens.BodyLarge,
            bodyLarge = Tokens.Body,
        )
    }
    val res = LocalContext.current.resources
    val fallbackWidthPx = LocalConfiguration.current.screenWidthDp * LocalDensity.current.density
    val widthPx = res.displayMetrics.widthPixels.toFloat().takeIf { it > 0f } ?: fallbackWidthPx
    val baseFontScale = res.configuration.fontScale.takeIf { it > 0f } ?: LocalDensity.current.fontScale
    val scale = appearance?.textScale?.scale ?: 1.0f
    // Read raw platform metrics so nested CindercastTheme calls remain idempotent (never double-scaling 320 dpi).
    val design = Density(density = designDensity(widthPx), fontScale = baseFontScale * scale)
    CompositionLocalProvider(LocalDensity provides design) {
        MaterialTheme(colorScheme = colors, typography = typography, content = content)
    }
}
