package com.privateai.gallery.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.privateai.gallery.ui.theme.KnitTheme
import kotlin.math.sqrt

/**
 * "Weave-in" loader (Option A from preview.html).
 * Twelve V-shaped stitches draw in one by one, left-to-right top-to-bottom.
 * Designed for full-page states: model checking, model loading, splash.
 */
@Composable
fun WeaveInLoader(modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "weave-in")
    // Single linear clock drives all 12 stitches with arithmetic offsets.
    val clock by inf.animateFloat(
        initialValue = 0f,
        targetValue = 2400f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "weave-clock",
    )

    val plum = KnitTheme.colors.brandPrimary
    val peach = KnitTheme.colors.brandAccent

    // (x1,y1, x2,y2, x3,y3, isAccent, delayMs) — SVG coords with translate(10,10) applied.
    // Row 1 y=20..40, Row 2 y=50..70, Row 3 y=80..100, Row 4 y=110..130; each col 30px wide.
    val stitches = arrayOf(
        floatArrayOf(10f,20f,25f,40f,40f,20f, 0f, 0f),
        floatArrayOf(40f,20f,55f,40f,70f,20f, 0f, 100f),
        floatArrayOf(70f,20f,85f,40f,100f,20f, 0f, 200f),
        floatArrayOf(10f,50f,25f,70f,40f,50f, 0f, 300f),
        floatArrayOf(40f,50f,55f,70f,70f,50f, 0f, 400f),
        floatArrayOf(70f,50f,85f,70f,100f,50f, 0f, 500f),
        floatArrayOf(10f,80f,25f,100f,40f,80f, 0f, 600f),
        floatArrayOf(40f,80f,55f,100f,70f,80f, 1f, 700f),  // accent
        floatArrayOf(70f,80f,85f,100f,100f,80f, 0f, 800f),
        floatArrayOf(10f,110f,25f,130f,40f,110f, 0f, 900f),
        floatArrayOf(40f,110f,55f,130f,70f,110f, 0f, 1000f),
        floatArrayOf(70f,110f,85f,130f,100f,110f, 0f, 1100f),
    )

    Canvas(modifier) {
        // SVG usable area is 110×140 (viewBox 120×160 minus the 10,10 translate).
        val sx = size.width / 110f
        val sy = size.height / 140f
        // V-leg geometry: Δx=15, Δy=20 in SVG → actual leg length in canvas px.
        val legPx = sqrt(225f * sx * sx + 400f * sy * sy)
        val pathLen = 2f * legPx
        val dashArr = floatArrayOf(pathLen + 2f, pathLen + 2f)

        for (s in stitches) {
            val isAccent = s[6] != 0f
            val delayMs = s[7]
            val localMs = (clock + delayMs) % 2400f

            // Keyframes: 0–960ms draw in (phase: pathLen→0), 960–1920 hold, 1920–2400 draw out.
            val phase = when {
                localMs < 960f   -> pathLen - pathLen * (localMs / 960f)
                localMs < 1920f  -> 0f
                else             -> pathLen * ((localMs - 1920f) / 480f)
            }

            val path = Path().apply {
                moveTo(s[0] * sx, s[1] * sy)
                lineTo(s[2] * sx, s[3] * sy)
                lineTo(s[4] * sx, s[5] * sy)
            }
            drawPath(
                path = path,
                color = if (isAccent) peach else plum,
                style = Stroke(
                    width = 4f * minOf(sx, sy).coerceAtLeast(1f),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(dashArr, phase),
                ),
            )
        }
    }
}

/**
 * "Inline loop" loader (Option C from preview.html).
 * Two stitches draw in and counter-draw in a continuous loop.
 * Designed to sit inside the assistant's chat bubble while the model generates.
 */
@Composable
fun InlineLoopLoader(modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "inline-loop")
    val clock by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1400f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "loop-clock",
    )

    val plum = KnitTheme.colors.brandPrimary
    val peach = KnitTheme.colors.brandAccent

    // Two stitches: (x1,y1,x2,y2,x3,y3, delayMs) in SVG coords (viewBox 100×80).
    val stitches = arrayOf(
        floatArrayOf(15f, 25f, 35f, 55f, 55f, 25f, 0f),
        floatArrayOf(45f, 25f, 65f, 55f, 85f, 25f, 700f),
    )

    Canvas(modifier) {
        val sx = size.width / 100f
        val sy = size.height / 80f
        // Leg geometry: Δx=20, Δy=30 in SVG.
        val legPx = sqrt(400f * sx * sx + 900f * sy * sy)
        val pathLen = 2f * legPx
        val dashArr = floatArrayOf(pathLen + 2f, pathLen + 2f)

        stitches.forEachIndexed { i, s ->
            val delayMs = s[6]
            val localMs = (clock + delayMs) % 1400f
            val progress = localMs / 1400f

            // CSS: dashoffset 80→0→-80 → phase pathLen→0→-pathLen → wraps via mod.
            val rawPhase = pathLen - 2f * pathLen * progress
            val finalPhase = ((rawPhase % (2f * pathLen)) + 2f * pathLen) % (2f * pathLen)

            val path = Path().apply {
                moveTo(s[0] * sx, s[1] * sy)
                lineTo(s[2] * sx, s[3] * sy)
                lineTo(s[4] * sx, s[5] * sy)
            }
            drawPath(
                path = path,
                color = if (i == 0) plum else peach,
                style = Stroke(
                    width = 6f * minOf(sx, sy).coerceAtLeast(1f),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(dashArr, finalPhase),
                ),
            )
        }
    }
}
