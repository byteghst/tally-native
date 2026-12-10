package dev.byteghst.tally

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.sin

// ---------------------------------------------------------------------------
// The Tally mark: four white bars and one orange slash, on black.
// Reference geometry is a 1254 x 1254 canvas; this file uses the tight viewport around the mark
// (x 247-1007, y 315-927), so the mark is 760 x 612 units and starts at 0,0.
// The same shapes exist as vector drawables (ic_tally_logo, ic_launcher_*, ic_stat_tally, avd_splash).
// ---------------------------------------------------------------------------

object Brand {
    val Orange = Color(0xFFFF5016)
    val Black = Color(0xFF000000)
    val White = Color(0xFFFFFFFF)
}

private object LogoGeo {
    const val W = 760f
    const val H = 612f
    const val CY = 306f

    /** x ranges of the bars as (left, right) pairs, in tight coordinates. */
    val barX = floatArrayOf(129f, 221f, 268f, 357f, 404f, 492f, 540f, 632f)

    /** Half of the gap (measured straight down) that keeps the slash apart from the bars in single colour. */
    const val GAP_V = 32.7f

    // Timeline in milliseconds, the same as avd_splash: bars rise 70 ms apart, then the slash sweeps, then a settle.
    const val BAR_STAGGER = 70f
    const val BAR_DUR = 280f
    const val SLASH_AT = 380f
    const val SLASH_DUR = 300f
    const val SETTLE_AT = 680f
    const val SETTLE_DUR = 200f
    const val TOTAL = 880f

    // The looping version holds the finished mark, fades it out and starts over.
    const val LOOP = 1800f
    const val FADE_AT = 1500f
}

private fun slashPath(grow: Float = 0f): Path = Path().apply {
    moveTo(0f, 387f - grow)
    lineTo(760f, 59f - grow)
    lineTo(760f, 160f + grow)
    lineTo(0f, 486f + grow)
    close()
}

private val Slash = slashPath()
private val SlashGap = slashPath(LogoGeo.GAP_V)

/** True unless the system "remove animations" setting (animator duration scale 0) is on. */
fun animationsEnabled(ctx: Context): Boolean = try {
    Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
} catch (e: Exception) {
    true
}

@Composable
fun rememberAnimationsEnabled(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) { animationsEnabled(ctx) }
}

private fun DrawScope.drawBars(t: Float, color: Color) {
    for (i in 0..3) {
        val p = EaseOutCubic.transform(((t - i * LogoGeo.BAR_STAGGER) / LogoGeo.BAR_DUR).coerceIn(0f, 1f))
        if (p > 0f) {
            val x0 = LogoGeo.barX[2 * i]
            val x1 = LogoGeo.barX[2 * i + 1]
            drawRect(color, Offset(x0, LogoGeo.H * (1f - p)), Size(x1 - x0, LogoGeo.H * p))
        }
    }
}

private fun DrawScope.drawSlash(t: Float, color: Color, sweep: Path) {
    val local = ((t - LogoGeo.SLASH_AT) / LogoGeo.SLASH_DUR).coerceIn(0f, 1f)
    if (local <= 0f) return
    if (local >= 1f) {
        drawPath(Slash, color)
        return
    }
    // A slanted edge (perpendicular to the slash) sweeps right to left, so the slash enters from the upper right.
    val x = 760f - (760f + 300f) * FastOutSlowInEasing.transform(local)
    sweep.reset()
    sweep.moveTo(x, 0f)
    sweep.lineTo(1400f, 0f)
    sweep.lineTo(1400f, LogoGeo.H)
    sweep.lineTo(x + 264f, LogoGeo.H)
    sweep.close()
    clipPath(sweep) { drawPath(Slash, color) }
}

private fun DrawScope.drawTally(t: Float, fade: Float, bars: Color, slash: Color, single: Boolean, sweep: Path) {
    val k = size.width / LogoGeo.W
    scale(k, k, pivot = Offset.Zero) {
        val settle = ((t - LogoGeo.SETTLE_AT) / LogoGeo.SETTLE_DUR).coerceIn(0f, 1f)
        val pop = 1f + 0.045f * sin(PI.toFloat() * settle)
        scale(pop, pop, pivot = Offset(LogoGeo.W / 2f, LogoGeo.CY)) {
            val bc = bars.copy(alpha = bars.alpha * fade)
            val sc = slash.copy(alpha = slash.alpha * fade)
            if (single) {
                clipPath(SlashGap, ClipOp.Difference) { drawBars(t, bc) }
            } else {
                drawBars(t, bc)
            }
            drawSlash(t, sc, sweep)
        }
    }
}

/**
 * The Tally logo, drawn on a Canvas. [size] is the width; the height follows the mark's proportions.
 *
 * - [tint] null: brand colours (bars follow the theme's text colour, the slash is always #FF5016).
 *   Otherwise a flat single colour silhouette, with a small gap between the slash and the bars.
 * - [animated]: plays the entrance (bars rise, slash sweeps, settle) once. With [loop] it repeats gently,
 *   which is what loading states use.
 * - Honours the system "remove animations" setting: with it on, the finished mark is drawn straight away.
 */
@Composable
fun TallyLogo(
    size: Dp,
    animated: Boolean = false,
    tint: Color? = null,
    modifier: Modifier = Modifier,
    loop: Boolean = false,
    contentDescription: String? = null
) {
    val motionOk = rememberAnimationsEnabled()
    val run = animated && motionOk
    val barColor = tint ?: MaterialTheme.colorScheme.onSurface
    val slashColor = tint ?: Brand.Orange
    val sweep = remember { Path() }

    val clock = remember { Animatable(if (run) 0f else LogoGeo.TOTAL) }
    LaunchedEffect(run, loop) {
        if (run && !loop) {
            clock.snapTo(0f)
            clock.animateTo(LogoGeo.TOTAL, tween(LogoGeo.TOTAL.toInt(), easing = LinearEasing))
        } else {
            clock.snapTo(LogoGeo.TOTAL)
        }
    }
    val looping = if (run && loop) {
        rememberInfiniteTransition(label = "logoLoop").animateFloat(
            initialValue = 0f,
            targetValue = LogoGeo.LOOP,
            animationSpec = infiniteRepeatable(tween(LogoGeo.LOOP.toInt(), easing = LinearEasing)),
            label = "logoLoopTime"
        )
    } else {
        null
    }

    val semanticsMod = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Canvas(modifier.size(size, size * (LogoGeo.H / LogoGeo.W)).then(semanticsMod)) {
        val loopT = looping?.value
        val t = loopT ?: clock.value
        val fade = if (loopT != null) 1f - ((loopT - LogoGeo.FADE_AT) / (LogoGeo.LOOP - LogoGeo.FADE_AT)).coerceIn(0f, 1f) else 1f
        drawTally(t, fade, barColor, slashColor, tint != null, sweep)
    }
}

/** The logo as a looping loading indicator. */
@Composable
fun LoadingLogo(size: Dp, modifier: Modifier = Modifier, tint: Color? = null) {
    TallyLogo(size, animated = true, tint = tint, modifier = modifier, loop = true, contentDescription = "Loading")
}
