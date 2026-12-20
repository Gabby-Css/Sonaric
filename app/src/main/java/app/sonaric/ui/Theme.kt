package app.sonaric.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colour tokens. Contrast (WCAG) measured on the surfaces they are used on: see docs/design.md. */
object Brand {
    val Ink = Color(0xFF0A0B15)
    val Surface = Color(0xFF12142A)
    val SurfaceHigh = Color(0xFF1B1E3D)
    /** Decorative card borders. */
    val Outline = Color(0xFF2E3260)
    /** Borders and tracks of interactive controls (3:1 on Surface). */
    val OutlineStrong = Color(0xFF5B61A8)
    val Text = Color(0xFFF3F5FF)
    val TextMuted = Color(0xFFA3ACD6)
    val Violet = Color(0xFF8B6BFF)
    val Cyan = Color(0xFF3DE0FF)
    val Coral = Color(0xFFFF4D6D)
    /** Coral for text and icons on glass: 5.7:1 on the brightest panel, plain Coral is 4.0:1. */
    val CoralText = Color(0xFFFF8A9E)
    val Mint = Color(0xFF34E5A7)
    val Amber = Color(0xFFFFC857)

    val waveBrush: Brush
        get() = Brush.verticalGradient(listOf(Cyan, Violet, Coral))
    val recordBrush: Brush
        get() = Brush.linearGradient(listOf(Color(0xFFFF6A5E), Coral, Color(0xFFD93A8C)))
}

/** Text styles. Nothing below 12 sp; the timer uses tabular figures so digits do not jitter. */
object T {
    val timer = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light, fontSize = 60.sp,
        letterSpacing = (-1).sp, fontFeatureSettings = "tnum",
    )
    val title = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.3).sp)
    val heading = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
    val body = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp)
    val bodyStrong = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp)
    val label = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp)
    val caption = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val mono = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, fontFeatureSettings = "tnum")
}

@Composable
fun SonaricTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Brand.Violet,
        onPrimary = Brand.Ink,
        primaryContainer = Brand.SurfaceHigh,
        onPrimaryContainer = Brand.Text,
        secondary = Brand.Cyan,
        onSecondary = Brand.Ink,
        background = Brand.Ink,
        onBackground = Brand.Text,
        surface = Brand.Surface,
        onSurface = Brand.Text,
        surfaceVariant = Brand.SurfaceHigh,
        onSurfaceVariant = Brand.TextMuted,
        outline = Brand.OutlineStrong,
        outlineVariant = Brand.Outline,
        error = Brand.Coral,
        onError = Brand.Ink,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
