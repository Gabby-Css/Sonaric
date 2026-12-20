package app.sonaric.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.max

enum class Glyph {
    Mic, Pause, Play, Stop, Flag, Music, Tune, Library, Trash, Share, Edit, Sparkle,
    Next, Prev, Headphones, Speaker, Plus, Close, Check, Search,
}

/** Hand-drawn 24-unit icons: no icon library, crisp at any size. */
@Composable
fun GlyphIcon(glyph: Glyph, modifier: Modifier = Modifier, tint: Color = Brand.Text, iconSize: Dp = 24.dp) {
    Canvas(modifier.size(iconSize)) {
        val s = this.size.minDimension / 24f
        drawGlyph(glyph, tint, s)
    }
}

private fun stroke(s: Float, w: Float = 1.8f) = Stroke(width = w * s, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.ln(c: Color, s: Float, x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 1.8f) {
    drawLine(c, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), strokeWidth = w * s, cap = StrokeCap.Round)
}

private fun poly(s: Float, vararg p: Float): Path {
    val path = Path()
    path.moveTo(p[0] * s, p[1] * s)
    var i = 2
    while (i < p.size) {
        path.lineTo(p[i] * s, p[i + 1] * s)
        i += 2
    }
    path.close()
    return path
}

private fun DrawScope.dot(c: Color, s: Float, x: Float, y: Float, r: Float) {
    drawCircle(c, radius = r * s, center = Offset(x * s, y * s))
}

private fun DrawScope.drawGlyph(g: Glyph, c: Color, s: Float) {
    when (g) {
        Glyph.Mic -> {
            drawRoundRect(c, Offset(9f * s, 3f * s), Size(6f * s, 11f * s), CornerRadius(3f * s))
            drawArc(
                color = c, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(6f * s, 5f * s), size = Size(12f * s, 12f * s), style = stroke(s),
            )
            ln(c, s, 12f, 17f, 12f, 21f)
            ln(c, s, 8.5f, 21f, 15.5f, 21f)
        }
        Glyph.Pause -> {
            drawRoundRect(c, Offset(6.5f * s, 5f * s), Size(4f * s, 14f * s), CornerRadius(1.2f * s))
            drawRoundRect(c, Offset(13.5f * s, 5f * s), Size(4f * s, 14f * s), CornerRadius(1.2f * s))
        }
        Glyph.Play -> {
            val p = poly(s, 8f, 5.5f, 19f, 12f, 8f, 18.5f)
            drawPath(p, c, style = Fill)
            drawPath(p, c, style = stroke(s, 2f))
        }
        Glyph.Stop -> drawRoundRect(c, Offset(6f * s, 6f * s), Size(12f * s, 12f * s), CornerRadius(2.5f * s))
        Glyph.Flag -> {
            ln(c, s, 6.5f, 3.5f, 6.5f, 21f)
            drawPath(poly(s, 6.5f, 4f, 18.5f, 4f, 15f, 8.5f, 18.5f, 13f, 6.5f, 13f), c, style = Fill)
        }
        Glyph.Music -> {
            dot(c, s, 8f, 17.5f, 3f)
            ln(c, s, 11f, 17.5f, 11f, 5.5f)
            drawPath(poly(s, 11f, 4.5f, 18f, 3f, 18f, 7.5f, 11f, 9f), c, style = Fill)
        }
        Glyph.Tune -> {
            ln(c, s, 4f, 6f, 20f, 6f)
            ln(c, s, 4f, 12f, 20f, 12f)
            ln(c, s, 4f, 18f, 20f, 18f)
            dot(c, s, 8f, 6f, 2.6f)
            dot(c, s, 16f, 12f, 2.6f)
            dot(c, s, 10f, 18f, 2.6f)
        }
        Glyph.Library -> {
            dot(c, s, 5f, 7f, 1.4f)
            dot(c, s, 5f, 12f, 1.4f)
            dot(c, s, 5f, 17f, 1.4f)
            ln(c, s, 9f, 7f, 20f, 7f)
            ln(c, s, 9f, 12f, 20f, 12f)
            ln(c, s, 9f, 17f, 16f, 17f)
        }
        Glyph.Trash -> {
            ln(c, s, 5f, 7f, 19f, 7f)
            drawPath(poly(s, 9f, 7f, 9f, 4.5f, 15f, 4.5f, 15f, 7f), c, style = stroke(s))
            drawPath(poly(s, 7f, 7f, 8f, 20f, 16f, 20f, 17f, 7f), c, style = stroke(s))
        }
        Glyph.Share -> {
            drawCircle(c, radius = 2.6f * s, center = Offset(6f * s, 12f * s), style = stroke(s))
            drawCircle(c, radius = 2.6f * s, center = Offset(18f * s, 6f * s), style = stroke(s))
            drawCircle(c, radius = 2.6f * s, center = Offset(18f * s, 18f * s), style = stroke(s))
            ln(c, s, 8.2f, 10.8f, 15.8f, 7.2f)
            ln(c, s, 8.2f, 13.2f, 15.8f, 16.8f)
        }
        Glyph.Edit -> {
            drawPath(poly(s, 4f, 20f, 4f, 16f, 15f, 5f, 19f, 9f, 8f, 20f), c, style = stroke(s))
            ln(c, s, 12.5f, 7.5f, 16.5f, 11.5f)
        }
        Glyph.Sparkle -> drawPath(poly(s, 12f, 3f, 14f, 10f, 21f, 12f, 14f, 14f, 12f, 21f, 10f, 14f, 3f, 12f, 10f, 10f), c, style = Fill)
        Glyph.Next -> {
            drawPath(poly(s, 6f, 5f, 15f, 12f, 6f, 19f), c, style = Fill)
            drawRoundRect(c, Offset(16.5f * s, 5f * s), Size(2.6f * s, 14f * s), CornerRadius(1.2f * s))
        }
        Glyph.Prev -> {
            drawPath(poly(s, 18f, 5f, 9f, 12f, 18f, 19f), c, style = Fill)
            drawRoundRect(c, Offset(4.9f * s, 5f * s), Size(2.6f * s, 14f * s), CornerRadius(1.2f * s))
        }
        Glyph.Headphones -> {
            drawArc(
                color = c, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(4.5f * s, 5f * s), size = Size(15f * s, 15f * s), style = stroke(s),
            )
            drawRoundRect(c, Offset(3.6f * s, 12.5f * s), Size(4f * s, 7f * s), CornerRadius(1.6f * s))
            drawRoundRect(c, Offset(16.4f * s, 12.5f * s), Size(4f * s, 7f * s), CornerRadius(1.6f * s))
        }
        Glyph.Speaker -> {
            drawPath(poly(s, 4f, 9.5f, 8f, 9.5f, 13f, 5.5f, 13f, 18.5f, 8f, 14.5f, 4f, 14.5f), c, style = Fill)
            drawArc(
                color = c, startAngle = -55f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(9f * s, 8f * s), size = Size(8f * s, 8f * s), style = stroke(s),
            )
            drawArc(
                color = c, startAngle = -55f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(6f * s, 5f * s), size = Size(14f * s, 14f * s), style = stroke(s),
            )
        }
        Glyph.Plus -> {
            ln(c, s, 12f, 5f, 12f, 19f)
            ln(c, s, 5f, 12f, 19f, 12f)
        }
        Glyph.Close -> {
            ln(c, s, 6f, 6f, 18f, 18f)
            ln(c, s, 18f, 6f, 6f, 18f)
        }
        Glyph.Check -> {
            val p = Path()
            p.moveTo(5f * s, 12.5f * s)
            p.lineTo(10f * s, 17.5f * s)
            p.lineTo(19f * s, 7f * s)
            drawPath(p, c, style = stroke(s, 2.2f))
        }
        Glyph.Search -> {
            drawCircle(c, radius = 5.5f * s, center = Offset(10.5f * s, 10.5f * s), style = stroke(s))
            ln(c, s, 15f, 15f, 20f, 20f)
        }
    }
}

/** The Sonaric waveform mark. */
@Composable
fun SonaricMark(modifier: Modifier = Modifier, markSize: Dp = 48.dp) {
    Canvas(modifier.size(markSize)) {
        val heights = floatArrayOf(20f, 34f, 50f, 64f, 44f, 28f, 16f)
        val barW = 6f
        val gap = 4.2f
        val total = heights.size * barW + (heights.size - 1) * gap
        val unit = this.size.minDimension / total / 1.12f
        val brush = Brush.verticalGradient(
            listOf(Brand.Cyan, Brand.Violet, Brand.Coral),
            startY = this.size.height * 0.5f - 32f * unit,
            endY = this.size.height * 0.5f + 32f * unit,
        )
        val x0 = (this.size.width - total * unit) / 2f
        for (i in heights.indices) {
            val h = heights[i] * unit
            val x = x0 + i * (barW + gap) * unit
            val y = (this.size.height - h) / 2f
            drawRoundRect(brush, Offset(x, y), Size(barW * unit, h), CornerRadius(barW * unit / 2f))
        }
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brand.Surface)
            .border(1.dp, Brand.Outline, shape)
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun PanelTitle(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = T.heading, color = Brand.Text, modifier = Modifier.weight(1f))
        if (trailing != null) trailing()
    }
}

@Composable
fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: Dp = 16.dp,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .heightIn(min = 44.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(if (selected) Brand.Violet else Brand.SurfaceHigh)
            .border(1.dp, if (selected) Brand.Violet else Brand.OutlineStrong, shape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Brand.Ink else Brand.Text, style = T.label)
    }
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body, color = Brand.Text)
            if (subtitle != null) Text(subtitle, style = T.caption, color = Brand.TextMuted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Brand.Ink,
                checkedTrackColor = Brand.Violet,
                checkedBorderColor = Brand.Violet,
                uncheckedThumbColor = Brand.TextMuted,
                uncheckedTrackColor = Brand.SurfaceHigh,
                uncheckedBorderColor = Brand.OutlineStrong,
                disabledCheckedTrackColor = Brand.Violet,
                disabledUncheckedTrackColor = Brand.SurfaceHigh,
            ),
        )
    }
}

@Composable
fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    onFinished: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = T.body, color = Brand.Text, modifier = Modifier.weight(1f))
            Text(valueText, style = T.mono, color = Brand.TextMuted)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            enabled = enabled,
            onValueChangeFinished = onFinished,
            colors = SliderDefaults.colors(
                thumbColor = Brand.Violet,
                activeTrackColor = Brand.Violet,
                inactiveTrackColor = Color(0xFF4A4F8C),
                disabledThumbColor = Brand.Violet,
                disabledActiveTrackColor = Brand.Violet,
                disabledInactiveTrackColor = Color(0xFF4A4F8C),
            ),
            modifier = Modifier.semantics { contentDescription = "$label, $valueText" },
        )
    }
}

/** Scrolling loudness bars while recording. */
@Composable
fun LiveWave(history: FloatArray, active: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val n = 72
        val gap = 3.dp.toPx()
        val barW = (size.width - gap * (n - 1)) / n
        val minH = 3.dp.toPx()
        val brush = Brush.verticalGradient(listOf(Brand.Cyan, Brand.Violet, Brand.Coral))
        val offset = n - history.size
        for (i in 0 until n) {
            val idx = i - offset
            val v = if (idx >= 0) history[idx] else 0f
            val h = max(minH, v * size.height)
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            if (idx >= 0 && active) {
                drawRoundRect(brush, Offset(x, y), Size(barW, h), CornerRadius(barW / 2f))
            } else {
                drawRoundRect(Brand.Outline, Offset(x, y), Size(barW, h), CornerRadius(barW / 2f))
            }
        }
    }
}

/** Saved waveform with a playhead. [peaks] are 0..100, [progress] 0..1. */
@Composable
fun PeakBars(peaks: IntArray, progress: Float, markers: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val n = if (peaks.isEmpty()) 48 else peaks.size
        val gap = 2.dp.toPx()
        val barW = max(1f, (size.width - gap * (n - 1)) / n)
        val minH = 3.dp.toPx()
        val brush = Brush.verticalGradient(listOf(Brand.Cyan, Brand.Violet, Brand.Coral))
        for (i in 0 until n) {
            val v = if (peaks.isEmpty()) 8f else peaks[i].toFloat()
            val h = max(minH, v / 100f * size.height)
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            val played = (i + 0.5f) / n <= progress
            if (played) {
                drawRoundRect(brush, Offset(x, y), Size(barW, h), CornerRadius(barW / 2f))
            } else {
                drawRoundRect(Brand.OutlineStrong, Offset(x, y), Size(barW, h), CornerRadius(barW / 2f))
            }
        }
        for (m in markers) {
            val x = (m.coerceIn(0f, 1f)) * size.width
            drawLine(Brand.Amber, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

fun formatClock(ms: Long): String {
    val total = max(0L, ms) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1L shl 10 -> String.format(Locale.US, "%d KB", bytes / 1024)
    else -> "$bytes B"
}

fun formatHours(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return when {
        h >= 100 -> "$h h"
        h > 0 -> "${h} h ${m} min"
        else -> "$m min"
    }
}
