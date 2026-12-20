package app.sonaric.ui

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Liquid-glass surfaces. Every glass layer sits on a dark scrim, so text keeps its contrast whatever the
 * aurora behind it is doing. Ratios are measured in docs/design.md.
 */
object Glass {
    /** Dark base under glass (74% of #101330). */
    val scrim = Color(0xBD101330)
    /** Almost opaque variant for sheets and dialogs. */
    val sheet = Color(0xF2141733)
    /** Light that falls on the top of a glass surface. */
    val sheen: Brush = Brush.verticalGradient(listOf(Color(0x1AFFFFFF), Color(0x0AFFFFFF)))
    /** Extra shine for accent fills (selected chips, primary buttons, the record orb). */
    val gloss: Brush = Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x00FFFFFF)))
    /** Specular rim for decorative surfaces: bright on the lit corner, soft on the far side. */
    val rim: Brush = Brush.linearGradient(listOf(Color(0x80FFFFFF), Color(0x1FFFFFFF), Color(0x40FFFFFF)))
    /** Border of things you tap. Uniform so the edge is never lost (3.9:1 on the panel it sits on). */
    val controlBorder = Color(0x73FFFFFF)
}

/** A glass surface: scrim, sheen, rim, and a thin highlight along the top edge. */
fun Modifier.glass(shape: Shape): Modifier = this
    .clip(shape)
    .background(Glass.scrim)
    .background(Glass.sheen)
    .drawBehind {
        val inset = min(16.dp.toPx(), size.width / 4f)
        drawLine(
            brush = Brush.horizontalGradient(listOf(Color.Transparent, Color(0x66FFFFFF), Color.Transparent)),
            start = Offset(inset, 0.5f),
            end = Offset(size.width - inset, 0.5f),
            strokeWidth = 1.dp.toPx(),
        )
    }
    .border(1.dp, Glass.rim, shape)

/** Glass for a control you tap: same fill, but with the uniform control border. */
fun Modifier.glassControl(shape: Shape): Modifier = this
    .clip(shape)
    .background(Glass.scrim)
    .background(Glass.sheen)
    .border(1.dp, Glass.controlBorder, shape)

/** A solid accent fill with gloss and a light rim. */
fun Modifier.glassAccent(shape: Shape, fill: Brush): Modifier = this
    .clip(shape)
    .background(fill)
    .background(Glass.gloss)
    .border(1.dp, Glass.rim, shape)

private fun DrawScope.blob(color: Color, alpha: Float, cx: Float, cy: Float, radiusFraction: Float) {
    val center = Offset(size.width * cx, size.height * cy)
    val radius = size.maxDimension * radiusFraction
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = center, radius = radius),
        radius = radius,
        center = center,
    )
}

/**
 * The slow aurora that the glass floats over. It drifts for a minute per loop, redraws only itself, and stands
 * still when the person has turned animations off in system settings.
 */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val still = remember {
        try {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (e: Exception) {
            false
        }
    }
    val phase: State<Float> = if (still) {
        remember { mutableStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "aurora").animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart),
            label = "aurora-phase",
        )
    }
    Box(
        modifier
            .fillMaxSize()
            .drawBehind {
                val p = phase.value
                drawRect(Brand.Ink)
                blob(Brand.Violet, 0.22f, 0.15f + 0.07f * sin(p), 0.10f + 0.04f * cos(p), 0.75f)
                blob(Brand.Cyan, 0.13f, 0.95f + 0.05f * cos(p), 0.45f + 0.06f * sin(p), 0.60f)
                blob(Brand.Coral, 0.15f, 0.20f + 0.08f * cos(p), 0.95f + 0.03f * sin(p), 0.70f)
            },
    )
}
