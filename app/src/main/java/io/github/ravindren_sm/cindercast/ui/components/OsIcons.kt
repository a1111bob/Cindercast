package io.github.ravindren_sm.cindercast.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ravindren_sm.cindercast.data.WeatherCondition
import io.github.ravindren_sm.cindercast.nav.Route
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Crisp vector heart icon for favorites (replaces raw Unicode glyph across TV fonts). */
@Composable
fun OsHeartIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.86f)
            cubicTo(w * 0.14f, h * 0.62f, w * 0.06f, h * 0.34f, w * 0.24f, h * 0.20f)
            cubicTo(w * 0.35f, h * 0.11f, w * 0.46f, h * 0.18f, w * 0.5f, h * 0.28f)
            cubicTo(w * 0.54f, h * 0.18f, w * 0.65f, h * 0.11f, w * 0.76f, h * 0.20f)
            cubicTo(w * 0.94f, h * 0.34f, w * 0.86f, h * 0.62f, w * 0.5f, h * 0.86f)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

/** Crisp vector checkmark icon for selected rows/chips (replaces raw Unicode glyph across TV fonts). */
@Composable
fun OsCheckIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.54f)
            lineTo(w * 0.40f, h * 0.78f)
            lineTo(w * 0.84f, h * 0.24f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * Clean 10-foot geometric line icons for the left navigation rail (30 dp default, rounded stroke).
 * Follows the SF Symbols / Lucide convention: airy outline when resting, solid [filled] accent
 * weight when [filled] is true (active destination) for instant glanceability at 3 m.
 */
@Composable
fun OsNavIcon(
    route: Route,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    filled: Boolean = false,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = w * if (filled) 0.088f else 0.072f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (route) {
            Route.HOME -> {
                val roof = Path().apply {
                    moveTo(w * 0.13f, h * 0.45f)
                    lineTo(w * 0.47f, h * 0.17f)
                    quadraticTo(w * 0.50f, h * 0.145f, w * 0.53f, h * 0.17f)
                    lineTo(w * 0.87f, h * 0.45f)
                }
                val body = Path().apply {
                    moveTo(w * 0.22f, h * 0.41f)
                    lineTo(w * 0.50f, h * 0.18f)
                    lineTo(w * 0.78f, h * 0.41f)
                    lineTo(w * 0.78f, h * 0.79f)
                    quadraticTo(w * 0.78f, h * 0.85f, w * 0.72f, h * 0.85f)
                    lineTo(w * 0.28f, h * 0.85f)
                    quadraticTo(w * 0.22f, h * 0.85f, w * 0.22f, h * 0.79f)
                    close()
                }
                if (filled) {
                    drawPath(body, tint)
                    drawPath(roof, tint, style = stroke)
                    // Knock-out doorway using translucent contrast is avoided since canvas bg varies;
                    // use a crisp subtle inner roof cap instead of punching alpha holes.
                } else {
                    drawPath(body, tint, style = stroke)
                    drawPath(roof, tint, style = stroke)
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.42f, h * 0.58f),
                        size = Size(w * 0.16f, h * 0.27f),
                        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                        style = stroke,
                    )
                }
            }
            Route.LIVE_TV -> {
                val rectTop = h * 0.27f
                val rectH = h * 0.50f
                if (filled) {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.11f, rectTop),
                        size = Size(w * 0.78f, rectH),
                        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    )
                } else {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.11f, rectTop),
                        size = Size(w * 0.78f, rectH),
                        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                        style = stroke,
                    )
                }
                drawLine(tint, Offset(w * 0.35f, h * 0.13f), Offset(w * 0.50f, rectTop), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.65f, h * 0.13f), Offset(w * 0.50f, rectTop), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.33f, h * 0.87f), Offset(w * 0.67f, h * 0.87f), strokeWidth, StrokeCap.Round)
            }
            Route.TV_GUIDE -> {
                if (filled) {
                    drawRoundRect(
                        color = tint.copy(alpha = 0.26f),
                        topLeft = Offset(w * 0.12f, h * 0.18f),
                        size = Size(w * 0.76f, h * 0.64f),
                        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    )
                }
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.12f, h * 0.40f), Offset(w * 0.88f, h * 0.40f), strokeWidth)
                drawLine(tint, Offset(w * 0.38f, h * 0.40f), Offset(w * 0.38f, h * 0.82f), strokeWidth)
                drawLine(tint, Offset(w * 0.12f, h * 0.61f), Offset(w * 0.88f, h * 0.61f), strokeWidth)
            }
            Route.SPORTS -> {
                val cup = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.72f, h * 0.18f)
                    lineTo(w * 0.72f, h * 0.43f)
                    cubicTo(w * 0.72f, h * 0.60f, w * 0.60f, h * 0.68f, w * 0.50f, h * 0.68f)
                    cubicTo(w * 0.40f, h * 0.68f, w * 0.28f, h * 0.60f, w * 0.28f, h * 0.43f)
                    close()
                }
                val handles = Path().apply {
                    moveTo(w * 0.28f, h * 0.28f)
                    lineTo(w * 0.16f, h * 0.28f)
                    cubicTo(w * 0.14f, h * 0.42f, w * 0.20f, h * 0.50f, w * 0.28f, h * 0.50f)
                    moveTo(w * 0.72f, h * 0.28f)
                    lineTo(w * 0.84f, h * 0.28f)
                    cubicTo(w * 0.86f, h * 0.42f, w * 0.80f, h * 0.50f, w * 0.72f, h * 0.50f)
                    moveTo(w * 0.50f, h * 0.68f)
                    lineTo(w * 0.50f, h * 0.84f)
                    moveTo(w * 0.34f, h * 0.84f)
                    lineTo(w * 0.66f, h * 0.84f)
                }
                if (filled) drawPath(cup, tint) else drawPath(cup, tint, style = stroke)
                drawPath(handles, tint, style = stroke)
            }
            Route.MOVIES -> {
                val frame = Path().apply {
                    moveTo(w * 0.43f, h * 0.45f)
                    lineTo(w * 0.64f, h * 0.58f)
                    lineTo(w * 0.43f, h * 0.71f)
                    close()
                }
                if (filled) {
                    drawRoundRect(
                        color = tint.copy(alpha = 0.24f),
                        topLeft = Offset(w * 0.13f, h * 0.33f),
                        size = Size(w * 0.74f, h * 0.50f),
                        cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                    )
                    drawPath(frame, tint)
                } else {
                    drawPath(frame, tint, style = stroke)
                }
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.13f, h * 0.33f),
                    size = Size(w * 0.74f, h * 0.50f),
                    cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.33f), Offset(w * 0.83f, h * 0.18f), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, h * 0.29f), Offset(w * 0.44f, h * 0.21f), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.58f, h * 0.24f), Offset(w * 0.68f, h * 0.16f), strokeWidth, StrokeCap.Round)
            }
            Route.SHOWS -> {
                if (filled) {
                    drawRoundRect(
                        color = tint.copy(alpha = 0.24f),
                        topLeft = Offset(w * 0.13f, h * 0.30f),
                        size = Size(w * 0.74f, h * 0.52f),
                        cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                    )
                }
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.13f, h * 0.30f),
                    size = Size(w * 0.74f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.24f, h * 0.18f), Offset(w * 0.76f, h * 0.18f), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.31f, h * 0.50f), Offset(w * 0.69f, h * 0.50f), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.31f, h * 0.66f), Offset(w * 0.56f, h * 0.66f), strokeWidth, StrokeCap.Round)
            }
            Route.SEARCH -> {
                val c = Offset(w * 0.43f, h * 0.43f)
                if (filled) drawCircle(tint.copy(alpha = 0.24f), radius = w * 0.26f, center = c)
                drawCircle(tint, radius = w * 0.26f, center = c, style = stroke)
                drawLine(tint, Offset(w * 0.62f, h * 0.62f), Offset(w * 0.85f, h * 0.85f), strokeWidth, StrokeCap.Round)
            }
            Route.SAVED -> {
                val p = Path().apply {
                    moveTo(w * 0.25f, h * 0.22f)
                    quadraticTo(w * 0.25f, h * 0.16f, w * 0.31f, h * 0.16f)
                    lineTo(w * 0.69f, h * 0.16f)
                    quadraticTo(w * 0.75f, h * 0.16f, w * 0.75f, h * 0.22f)
                    lineTo(w * 0.75f, h * 0.84f)
                    lineTo(w * 0.50f, h * 0.66f)
                    lineTo(w * 0.25f, h * 0.84f)
                    close()
                }
                if (filled) drawPath(p, tint) else drawPath(p, tint, style = stroke)
            }
            Route.FAVORITES -> {
                val p = Path().apply {
                    moveTo(w * 0.5f, h * 0.82f)
                    cubicTo(w * 0.16f, h * 0.58f, w * 0.08f, h * 0.32f, w * 0.26f, h * 0.20f)
                    cubicTo(w * 0.36f, h * 0.13f, w * 0.46f, h * 0.20f, w * 0.5f, h * 0.30f)
                    cubicTo(w * 0.54f, h * 0.20f, w * 0.64f, h * 0.13f, w * 0.74f, h * 0.20f)
                    cubicTo(w * 0.92f, h * 0.32f, w * 0.84f, h * 0.58f, w * 0.5f, h * 0.82f)
                    close()
                }
                if (filled) drawPath(p, tint) else drawPath(p, tint, style = stroke)
            }
            Route.SETTINGS -> {
                val cx = w * 0.5f
                val cy = h * 0.5f
                if (filled) drawCircle(tint.copy(alpha = 0.24f), radius = w * 0.30f, center = Offset(cx, cy))
                drawCircle(tint, radius = w * 0.14f, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = w * 0.30f, center = Offset(cx, cy), style = stroke)
                for (i in 0 until 8) {
                    val ang = i * (PI / 4.0)
                    val x1 = cx + (cos(ang) * w * 0.30f).toFloat()
                    val y1 = cy + (sin(ang) * h * 0.30f).toFloat()
                    val x2 = cx + (cos(ang) * w * 0.41f).toFloat()
                    val y2 = cy + (sin(ang) * h * 0.41f).toFloat()
                    drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth, StrokeCap.Round)
                }
            }
            else -> {
                if (filled) drawCircle(tint.copy(alpha = 0.24f), radius = w * 0.28f, center = Offset(w * 0.5f, h * 0.5f))
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
            }
        }
    }
}

/**
 * Minimal vector weather icon. Optional gentle cloud drift runs ONLY when [animate] is true
 * (used on the Ambient Idle Weather screen — never running behind scrolling lists or video).
 */
@Composable
fun OsWeatherIcon(
    condition: WeatherCondition,
    tint: Color,
    accentTint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    animate: Boolean = false,
) {
    val driftFraction = if (animate) {
        val transition = rememberInfiniteTransition(label = "weatherDrift")
        val v by transition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 8_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cloudOffset",
        )
        v
    } else 0f

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = (w * 0.068f).coerceAtLeast(1.8f)
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cloudDx = driftFraction * w * 0.045f

        fun drawCloud(cx: Float, cy: Float, scale: Float, color: Color) {
            val p = Path().apply {
                moveTo(cx - 0.30f * w * scale, cy + 0.14f * h * scale)
                cubicTo(
                    cx - 0.42f * w * scale, cy + 0.14f * h * scale,
                    cx - 0.42f * w * scale, cy - 0.08f * h * scale,
                    cx - 0.20f * w * scale, cy - 0.08f * h * scale,
                )
                cubicTo(
                    cx - 0.16f * w * scale, cy - 0.28f * h * scale,
                    cx + 0.16f * w * scale, cy - 0.28f * h * scale,
                    cx + 0.20f * w * scale, cy - 0.06f * h * scale,
                )
                cubicTo(
                    cx + 0.42f * w * scale, cy - 0.06f * h * scale,
                    cx + 0.42f * w * scale, cy + 0.14f * h * scale,
                    cx + 0.28f * w * scale, cy + 0.14f * h * scale,
                )
                close()
            }
            drawPath(p, color, style = stroke)
        }

        fun drawSun(cx: Float, cy: Float, radius: Float) {
            drawCircle(accentTint, radius = radius, center = Offset(cx, cy), style = stroke)
            for (i in 0 until 8) {
                val ang = i * (PI / 4.0) + driftFraction * 0.12
                val r1 = radius * 1.45f
                val r2 = radius * 1.95f
                drawLine(
                    accentTint,
                    Offset(cx + (cos(ang) * r1).toFloat(), cy + (sin(ang) * r1).toFloat()),
                    Offset(cx + (cos(ang) * r2).toFloat(), cy + (sin(ang) * r2).toFloat()),
                    strokeWidth,
                    StrokeCap.Round,
                )
            }
        }

        fun drawMoon(cx: Float, cy: Float, r: Float) {
            val moon = Path().apply {
                moveTo(cx + r * 0.25f, cy - r * 0.90f)
                cubicTo(cx - r * 0.85f, cy - r * 0.78f, cx - r * 0.90f, cy + r * 0.78f, cx + r * 0.28f, cy + r * 0.90f)
                cubicTo(cx - r * 0.26f, cy + r * 0.56f, cx - r * 0.24f, cy - r * 0.52f, cx + r * 0.25f, cy - r * 0.90f)
                close()
            }
            drawPath(moon, accentTint, style = stroke)
        }

        when (condition) {
            WeatherCondition.CLEAR_DAY -> drawSun(w * 0.50f, h * 0.50f, w * 0.18f)
            WeatherCondition.CLEAR_NIGHT -> drawMoon(w * 0.52f, h * 0.50f, w * 0.30f)
            WeatherCondition.PARTLY_CLOUDY -> {
                drawMoon(w * 0.62f, h * 0.36f, w * 0.22f)
                drawCloud(w * 0.46f + cloudDx, h * 0.60f, 0.88f, tint)
            }
            WeatherCondition.CLOUDY -> {
                drawCloud(w * 0.50f + cloudDx, h * 0.54f, 0.95f, tint)
            }
            WeatherCondition.FOG -> {
                drawCloud(w * 0.50f + cloudDx, h * 0.44f, 0.86f, tint)
                drawLine(tint, Offset(w * 0.20f, h * 0.70f), Offset(w * 0.80f, h * 0.70f), strokeWidth, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, h * 0.84f), Offset(w * 0.72f, h * 0.84f), strokeWidth, StrokeCap.Round)
            }
            WeatherCondition.RAIN -> {
                drawCloud(w * 0.50f + cloudDx, h * 0.42f, 0.88f, tint)
                listOf(0.32f, 0.50f, 0.68f).forEach { fx ->
                    drawLine(accentTint, Offset(w * fx, h * 0.66f), Offset(w * (fx - 0.05f), h * 0.82f), strokeWidth, StrokeCap.Round)
                }
            }
            WeatherCondition.SNOW -> {
                drawCloud(w * 0.50f + cloudDx, h * 0.42f, 0.88f, tint)
                listOf(0.32f, 0.50f, 0.68f).forEachIndexed { idx, fx ->
                    val fy = if (idx == 1) 0.80f else 0.72f
                    drawCircle(tint, radius = w * 0.045f, center = Offset(w * fx, h * fy))
                }
            }
            WeatherCondition.STORM -> {
                drawCloud(w * 0.50f + cloudDx, h * 0.40f, 0.88f, tint)
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.58f)
                    lineTo(w * 0.42f, h * 0.73f)
                    lineTo(w * 0.52f, h * 0.73f)
                    lineTo(w * 0.44f, h * 0.89f)
                }
                drawPath(bolt, accentTint, style = stroke)
            }
        }
    }
}

/** Calm 3-bar audio indicator for Live Player Audio-Only / Dim Screen mode. */
@Composable
fun OsAudioWaveIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.14f).coerceAtLeast(2f)
        drawLine(tint, Offset(w * 0.24f, h * 0.36f), Offset(w * 0.24f, h * 0.64f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.76f, h * 0.32f), Offset(w * 0.76f, h * 0.68f), stroke, StrokeCap.Round)
    }
}

/**
 * Clean geometric vector emblems for Live Sports cards on Home (zero bitmap/network cost, API 25+).
 * Matches common league/sport labels and falls back to a minimal trophy silhouette.
 */
@Composable
fun OsSportIcon(
    leagueOrTitle: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
) {
    val label = leagueOrTitle.lowercase()
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val sw = (w * 0.055f).coerceAtLeast(2f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when {
            "soccer" in label || "mls" in label || "epl" in label || "premier" in label || "uefa" in label || "fifa" in label || "la liga" in label || "serie a" in label || "bundesliga" in label -> {
                val r = w * 0.38f
                drawCircle(tint, radius = r, center = Offset(cx, cy), style = stroke)
                val pent = Path().apply {
                    for (i in 0 until 5) {
                        val a = -PI / 2.0 + i * (2.0 * PI / 5.0)
                        val px = cx + (cos(a) * r * 0.42f).toFloat()
                        val py = cy + (sin(a) * r * 0.42f).toFloat()
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                        drawLine(tint, Offset(px, py), Offset(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat()), sw * 0.85f, StrokeCap.Round)
                    }
                    close()
                }
                drawPath(pent, tint, style = stroke)
            }
            "cricket" in label || "ipl" in label || "test" in label || "odi" in label || "t20" in label -> {
                // Three stumps + bails + small ball
                listOf(0.28f, 0.46f, 0.64f).forEach { fx ->
                    drawLine(tint, Offset(w * fx, h * 0.24f), Offset(w * fx, h * 0.84f), sw, StrokeCap.Round)
                }
                drawLine(tint, Offset(w * 0.25f, h * 0.23f), Offset(w * 0.45f, h * 0.23f), sw, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.47f, h * 0.23f), Offset(w * 0.67f, h * 0.23f), sw, StrokeCap.Round)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.78f, h * 0.64f), style = stroke)
            }
            "basketball" in label || "nba" in label || "wnba" in label || "ncaa" in label -> {
                val r = w * 0.38f
                drawCircle(tint, radius = r, center = Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx - r, cy), Offset(cx + r, cy), sw, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy - r), Offset(cx, cy + r), sw, StrokeCap.Round)
                drawArc(tint, startAngle = -55f, sweepAngle = 110f, useCenter = false, topLeft = Offset(cx - r * 1.15f, cy - r * 0.82f), size = Size(r * 1.1f, r * 1.64f), style = stroke)
                drawArc(tint, startAngle = 125f, sweepAngle = 110f, useCenter = false, topLeft = Offset(cx + r * 0.05f, cy - r * 0.82f), size = Size(r * 1.1f, r * 1.64f), style = stroke)
            }
            "nfl" in label || "football" in label -> {
                val oval = Path().apply {
                    moveTo(w * 0.16f, h * 0.76f)
                    cubicTo(w * 0.10f, h * 0.34f, w * 0.38f, h * 0.10f, w * 0.84f, h * 0.24f)
                    cubicTo(w * 0.90f, h * 0.66f, w * 0.62f, h * 0.90f, w * 0.16f, h * 0.76f)
                    close()
                }
                drawPath(oval, tint, style = stroke)
                drawLine(tint, Offset(w * 0.38f, h * 0.62f), Offset(w * 0.62f, h * 0.38f), sw, StrokeCap.Round)
                for (t in listOf(0.42f, 0.50f, 0.58f)) {
                    drawLine(tint, Offset(w * (t - 0.06f), h * (1f - t - 0.06f)), Offset(w * (t + 0.06f), h * (1f - t + 0.06f)), sw * 0.85f, StrokeCap.Round)
                }
            }
            "baseball" in label || "mlb" in label -> {
                val r = w * 0.38f
                drawCircle(tint, radius = r, center = Offset(cx, cy), style = stroke)
                drawArc(tint, startAngle = -60f, sweepAngle = 120f, useCenter = false, topLeft = Offset(cx - r * 1.25f, cy - r * 0.85f), size = Size(r * 1.05f, r * 1.7f), style = stroke)
                drawArc(tint, startAngle = 120f, sweepAngle = 120f, useCenter = false, topLeft = Offset(cx + r * 0.2f, cy - r * 0.85f), size = Size(r * 1.05f, r * 1.7f), style = stroke)
            }
            "hockey" in label || "nhl" in label -> {
                // Crossed hockey sticks + puck
                val stick1 = Path().apply { moveTo(w * 0.22f, h * 0.20f); lineTo(w * 0.64f, h * 0.76f); lineTo(w * 0.82f, h * 0.76f) }
                val stick2 = Path().apply { moveTo(w * 0.78f, h * 0.20f); lineTo(w * 0.36f, h * 0.76f); lineTo(w * 0.18f, h * 0.76f) }
                drawPath(stick1, tint, style = stroke)
                drawPath(stick2, tint, style = stroke)
                drawRoundRect(tint, topLeft = Offset(w * 0.42f, h * 0.76f), size = Size(w * 0.16f, h * 0.09f), cornerRadius = CornerRadius(w * 0.04f, w * 0.04f))
            }
            "tennis" in label || "atp" in label || "wta" in label -> {
                val r = w * 0.38f
                drawCircle(tint, radius = r, center = Offset(cx, cy), style = stroke)
                drawArc(tint, startAngle = -45f, sweepAngle = 90f, useCenter = false, topLeft = Offset(cx - r * 1.2f, cy - r * 0.9f), size = Size(r * 1.0f, r * 1.8f), style = stroke)
                drawArc(tint, startAngle = 135f, sweepAngle = 90f, useCenter = false, topLeft = Offset(cx + r * 0.2f, cy - r * 0.9f), size = Size(r * 1.0f, r * 1.8f), style = stroke)
            }
            "f1" in label || "formula" in label || "motor" in label || "nascar" in label || "racing" in label -> {
                // Checkered flag silhouette
                drawLine(tint, Offset(w * 0.24f, h * 0.18f), Offset(w * 0.24f, h * 0.84f), sw, StrokeCap.Round)
                drawRoundRect(tint, topLeft = Offset(w * 0.24f, h * 0.22f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.04f, w * 0.04f), style = stroke)
                drawLine(tint, Offset(w * 0.24f, h * 0.40f), Offset(w * 0.80f, h * 0.40f), sw * 0.8f)
                drawLine(tint, Offset(w * 0.42f, h * 0.22f), Offset(w * 0.42f, h * 0.58f), sw * 0.8f)
                drawLine(tint, Offset(w * 0.61f, h * 0.22f), Offset(w * 0.61f, h * 0.58f), sw * 0.8f)
            }
            else -> {
                // Minimal trophy fallback
                val cup = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.72f, h * 0.18f)
                    lineTo(w * 0.72f, h * 0.44f)
                    cubicTo(w * 0.72f, h * 0.60f, w * 0.60f, h * 0.68f, w * 0.50f, h * 0.68f)
                    cubicTo(w * 0.40f, h * 0.68f, w * 0.28f, h * 0.60f, w * 0.28f, h * 0.44f)
                    close()
                    moveTo(w * 0.50f, h * 0.68f)
                    lineTo(w * 0.50f, h * 0.84f)
                    moveTo(w * 0.34f, h * 0.84f)
                    lineTo(w * 0.66f, h * 0.84f)
                }
                drawPath(cup, tint, style = stroke)
            }
        }
    }
}
