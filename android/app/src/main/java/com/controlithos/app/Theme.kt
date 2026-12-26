package com.controlithos.app

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class AppTheme(val key: String, val label: String, val description: String) {
    ABYSS("abyss", "Abismo", "El original: petróleo profundo, serif y datos en monoespaciada."),
    GLASS("glass", "Cristal", "Líquido y flotante: cristal esmerilado, azul iOS y esquinas amplias."),
    AERO("aero", "Aero", "Frutiger Aero: cielo brillante, burbujas, brillo y verde aqua.");

    companion object {
        fun fromKey(key: String): AppTheme = entries.firstOrNull { it.key == key } ?: ABYSS
    }
}

data class MythPalette(
    val kind: AppTheme,
    val bg: Color,
    val gradient: List<Color>,
    val panel: Color,
    val panelHi: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val amber: Color,
    val coral: Color,
    val violet: Color,
    val titleFont: FontFamily,
    val bodyFont: FontFamily,
    val dataFont: FontFamily,
    val corner: Dp,
    val borderWidth: Dp,
    val shadow: Dp,
    val bubbles: Boolean,
    val lightBars: Boolean,
)

private val AbyssPalette = MythPalette(
    kind = AppTheme.ABYSS,
    bg = Color(0xFF071A1F),
    gradient = listOf(Color(0xFF071A1F), Color(0xFF082229), Color(0xFF071A1F)),
    panel = Color(0xFF0D2A30),
    panelHi = Color(0xFF123A40),
    line = Color(0xFF1D4A50),
    text = Color(0xFFCFE9E2),
    muted = Color(0xFF83A9A2),
    accent = Color(0xFF58D6C9),
    onAccent = Color(0xFF071A1F),
    amber = Color(0xFFF4B860),
    coral = Color(0xFFF27D72),
    violet = Color(0xFFB7A6E8),
    titleFont = FontFamily.Serif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.Monospace,
    corner = 16.dp,
    borderWidth = 1.dp,
    shadow = 0.dp,
    bubbles = false,
    lightBars = false,
)

private val GlassPalette = MythPalette(
    kind = AppTheme.GLASS,
    bg = Color(0xFFDCE9F8),
    gradient = listOf(Color(0xFFEAF3FD), Color(0xFFD5E7FB), Color(0xFFEDE7FA)),
    panel = Color(0xCCFFFFFF),
    panelHi = Color(0x99E4F0FF),
    line = Color(0xB3FFFFFF),
    text = Color(0xFF102033),
    muted = Color(0xFF53657A),
    accent = Color(0xFF0A84FF),
    onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFFF9F0A),
    coral = Color(0xFFFF453A),
    violet = Color(0xFFAF52DE),
    titleFont = FontFamily.SansSerif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.SansSerif,
    corner = 28.dp,
    borderWidth = 1.2.dp,
    shadow = 10.dp,
    bubbles = false,
    lightBars = true,
)

private val AeroPalette = MythPalette(
    kind = AppTheme.AERO,
    bg = Color(0xFF55C8F2),
    gradient = listOf(Color(0xFF3EB5EE), Color(0xFF7BDDF4), Color(0xFFA2EDCA)),
    panel = Color(0xD9F2FBFF),
    panelHi = Color(0xB8DEF6FF),
    line = Color(0xE6FFFFFF),
    text = Color(0xFF073047),
    muted = Color(0xFF2C6078),
    accent = Color(0xFF0086D1),
    onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFFFAE00),
    coral = Color(0xFFFF655C),
    violet = Color(0xFF7B61FF),
    titleFont = FontFamily.SansSerif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.Monospace,
    corner = 22.dp,
    borderWidth = 1.5.dp,
    shadow = 8.dp,
    bubbles = true,
    lightBars = true,
)

fun themePalette(kind: AppTheme): MythPalette = when (kind) {
    AppTheme.ABYSS -> AbyssPalette
    AppTheme.GLASS -> GlassPalette
    AppTheme.AERO -> AeroPalette
}

val LocalPalette = staticCompositionLocalOf { AbyssPalette }

val MythInk: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
val MythPanel: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.panel
val MythPanelHi: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.panelHi
val MythLine: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.line
val MythSeafoam: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text
val MythMuted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
val MythCyan: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
val MythOnAccent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onAccent
val MythAmber: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.amber
val MythCoral: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.coral
val MythViolet: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.violet

val MythTitle: TextStyle @Composable @ReadOnlyComposable get() = TextStyle(
    fontFamily = LocalPalette.current.titleFont,
    fontWeight = FontWeight.Bold,
    fontSize = 28.sp,
    lineHeight = 32.sp,
    color = LocalPalette.current.text,
)

val MythSection: TextStyle @Composable @ReadOnlyComposable get() = TextStyle(
    fontFamily = LocalPalette.current.titleFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 19.sp,
    color = LocalPalette.current.text,
)

val MythBody: TextStyle @Composable @ReadOnlyComposable get() = TextStyle(
    fontFamily = LocalPalette.current.bodyFont,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    color = LocalPalette.current.text,
)

val MythSmall: TextStyle @Composable @ReadOnlyComposable get() = TextStyle(
    fontFamily = LocalPalette.current.bodyFont,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    color = LocalPalette.current.muted,
)

val MythData: TextStyle @Composable @ReadOnlyComposable get() = TextStyle(
    fontFamily = LocalPalette.current.dataFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 24.sp,
    color = LocalPalette.current.text,
)

val MythDataSmall: TextStyle @Composable @ReadOnlyComposable get() = TextStyle(
    fontFamily = LocalPalette.current.dataFont,
    fontSize = 13.sp,
    color = LocalPalette.current.text,
)

@Composable
fun MythosTheme(themeKey: String, content: @Composable () -> Unit) {
    val palette = themePalette(AppTheme.fromKey(themeKey))
    val scheme = if (palette.lightBars) {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            secondary = palette.amber,
            onSecondary = palette.onAccent,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.bg,
            onSurface = palette.text,
            surfaceVariant = palette.panelHi,
            onSurfaceVariant = palette.text,
            outline = palette.muted,
            error = palette.coral,
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            secondary = palette.amber,
            onSecondary = palette.onAccent,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.panel,
            onSurface = palette.text,
            surfaceVariant = palette.panelHi,
            onSurfaceVariant = palette.text,
            outline = palette.line,
            error = palette.coral,
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun MythBackdrop(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(palette.gradient)),
    ) {
        if (palette.bubbles) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val bubbles = listOf(
                    Triple(0.10f, 0.15f, 0.16f),
                    Triple(0.88f, 0.10f, 0.11f),
                    Triple(0.78f, 0.32f, 0.055f),
                    Triple(0.18f, 0.48f, 0.07f),
                    Triple(0.92f, 0.62f, 0.15f),
                    Triple(0.08f, 0.80f, 0.10f),
                    Triple(0.72f, 0.88f, 0.08f),
                )
                for ((fx, fy, fr) in bubbles) {
                    val c = Offset(size.width * fx, size.height * fy)
                    val r = size.minDimension * fr
                    drawCircle(Color.White.copy(alpha = 0.14f), radius = r, center = c)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.38f),
                        radius = r,
                        center = c,
                        style = Stroke(width = 1.4.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.42f),
                        radius = r * 0.17f,
                        center = Offset(c.x - r * 0.36f, c.y - r * 0.36f),
                    )
                }
            }
        }
        content()
    }
}

@Composable
fun MythSystemBars() {
    val palette = LocalPalette.current
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = palette.gradient.first().toArgb()
            window.navigationBarColor = palette.gradient.last().toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = palette.lightBars
            controller.isAppearanceLightNavigationBars = palette.lightBars
        }
    }
}
