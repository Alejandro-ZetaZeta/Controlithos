package com.controlithos.app

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
    val panelGradient: List<Color>,
    val panelBorder: Color,
    val shadowColor: Color,
    val buttonGradient: List<Color>,
    val buttonCorner: Dp,
    val decor: Int,
    val lightBars: Boolean,
)

private val AbyssPalette = MythPalette(
    kind = AppTheme.ABYSS,
    bg = Color(0xFF071A1F),
    gradient = listOf(Color(0xFF071A1F), Color(0xFF0B2930), Color(0xFF071A1F)),
    panel = Color(0xFF0D2A30),
    panelHi = Color(0xFF123A40),
    line = Color(0xFF1D4A50),
    text = Color(0xFFCFE9E2),
    muted = Color(0xFF83A9A2),
    accent = Color(0xFF58D6C9),
    onAccent = Color(0xFF041418),
    amber = Color(0xFFF4B860),
    coral = Color(0xFFF27D72),
    violet = Color(0xFFB7A6E8),
    titleFont = FontFamily.Serif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.Monospace,
    corner = 16.dp,
    borderWidth = 1.dp,
    shadow = 0.dp,
    panelGradient = listOf(Color(0xFF103138), Color(0xFF0B252B)),
    panelBorder = Color(0xFF1D4A50),
    shadowColor = Color(0x00000000),
    buttonGradient = listOf(Color(0xFF6EE0D3), Color(0xFF49C4B8)),
    buttonCorner = 12.dp,
    decor = 0,
    lightBars = false,
)

private val GlassPalette = MythPalette(
    kind = AppTheme.GLASS,
    bg = Color(0xFFBBD7FF),
    gradient = listOf(Color(0xFFB6D3FF), Color(0xFFE3CCFF), Color(0xFFB9EFE8)),
    panel = Color(0xCCFFFFFF),
    panelHi = Color(0x99FFFFFF),
    line = Color(0x99FFFFFF),
    text = Color(0xFF0B1F33),
    muted = Color(0xFF445A70),
    accent = Color(0xFF007AFF),
    onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFFF9500),
    coral = Color(0xFFFF3B30),
    violet = Color(0xFFAF52DE),
    titleFont = FontFamily.SansSerif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.SansSerif,
    corner = 30.dp,
    borderWidth = 1.1.dp,
    shadow = 14.dp,
    panelGradient = listOf(Color(0xC9FFFFFF), Color(0x8FFFFFFF)),
    panelBorder = Color(0xE6FFFFFF),
    shadowColor = Color(0x33122B4A),
    buttonGradient = listOf(Color(0xFF3FA6FF), Color(0xFF007AFF)),
    buttonCorner = 26.dp,
    decor = 1,
    lightBars = true,
)

private val AeroPalette = MythPalette(
    kind = AppTheme.AERO,
    bg = Color(0xFF2DA7EA),
    gradient = listOf(Color(0xFF1B96E4), Color(0xFF63CFF5), Color(0xFFA4E9D0)),
    panel = Color(0xD9F4FBFF),
    panelHi = Color(0xB8DDF5FF),
    line = Color(0xCCFFFFFF),
    text = Color(0xFF052F4D),
    muted = Color(0xFF1C5B79),
    accent = Color(0xFF0077CC),
    onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFFF9900),
    coral = Color(0xFFFF5A4F),
    violet = Color(0xFF6E5DF5),
    titleFont = FontFamily.SansSerif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.Monospace,
    corner = 20.dp,
    borderWidth = 1.6.dp,
    shadow = 10.dp,
    panelGradient = listOf(
        Color(0xF2FFFFFF),
        Color(0xD7E5F7FF),
        Color(0xC2C2EAFF),
    ),
    panelBorder = Color(0xF2FFFFFF),
    shadowColor = Color(0x55054A78),
    buttonGradient = listOf(Color(0xFF9FE0FF), Color(0xFF36A9F5), Color(0xFF0077CC)),
    buttonCorner = 14.dp,
    decor = 2,
    lightBars = true,
)

fun themePalette(kind: AppTheme): MythPalette = when (kind) {
    AppTheme.ABYSS -> AbyssPalette
    AppTheme.GLASS -> GlassPalette
    AppTheme.AERO -> AeroPalette
}

val LocalPalette = staticCompositionLocalOf { AbyssPalette }

val MythInk: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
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
    lineHeight = 33.sp,
    letterSpacing = if (LocalPalette.current.kind == AppTheme.GLASS) (-0.4).sp else 0.sp,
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
fun MythPanel(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(palette.corner)
    var boxModifier = modifier
    if (palette.shadow > 0.dp) {
        boxModifier = boxModifier.shadow(
            elevation = palette.shadow,
            shape = shape,
            ambientColor = palette.shadowColor,
            spotColor = palette.shadowColor,
        )
    }
    boxModifier = boxModifier
        .clip(shape)
        .background(Brush.verticalGradient(palette.panelGradient))
        .border(palette.borderWidth, accent ?: palette.panelBorder, shape)
    if (onClick != null) {
        boxModifier = boxModifier.clickable { onClick() }
    }
    Box(modifier = boxModifier) {
        when (palette.kind) {
            AppTheme.GLASS -> Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.24f), Color.Transparent),
                            startY = 0f,
                            endY = 260f,
                        )
                    ),
            )
            AppTheme.AERO -> Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.50f), Color.Transparent),
                            startY = 0f,
                            endY = 220f,
                        )
                    ),
            )
            AppTheme.ABYSS -> Unit
        }
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun MythPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(palette.buttonCorner)
    var m = modifier
    if (palette.kind != AppTheme.ABYSS) {
        m = m.shadow(
            elevation = if (palette.kind == AppTheme.GLASS) 8.dp else 5.dp,
            shape = shape,
            ambientColor = palette.shadowColor,
            spotColor = palette.shadowColor,
        )
    }
    m = m
        .clip(shape)
        .background(
            Brush.verticalGradient(
                if (enabled) palette.buttonGradient else listOf(palette.muted, palette.muted)
            )
        )
        .then(
            if (palette.kind == AppTheme.AERO) {
                Modifier.border(1.dp, Color.White.copy(alpha = 0.80f), shape)
            } else {
                Modifier
            }
        )
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 12.dp)
    Row(
        modifier = m,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun MythBackdrop(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(palette.gradient)),
    ) {
        when (palette.decor) {
            1 -> Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF6AAEFF).copy(alpha = 0.82f), Color.Transparent),
                        center = Offset(size.width * 0.08f, size.height * 0.14f),
                        radius = size.width * 0.72f,
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.08f, size.height * 0.14f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFD09BFF).copy(alpha = 0.80f), Color.Transparent),
                        center = Offset(size.width * 0.95f, size.height * 0.10f),
                        radius = size.width * 0.62f,
                    ),
                    radius = size.width * 0.62f,
                    center = Offset(size.width * 0.95f, size.height * 0.10f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF7DE8DD).copy(alpha = 0.78f), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.72f),
                        radius = size.width * 0.74f,
                    ),
                    radius = size.width * 0.74f,
                    center = Offset(size.width * 0.92f, size.height * 0.72f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFFB5D2).copy(alpha = 0.72f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.92f),
                        radius = size.width * 0.65f,
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.12f, size.height * 0.92f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.55f, size.height * 0.42f),
                        radius = size.width * 0.45f,
                    ),
                    radius = size.width * 0.45f,
                    center = Offset(size.width * 0.55f, size.height * 0.42f),
                )
            }
            2 -> Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFFF4B8).copy(alpha = 0.85f), Color.Transparent),
                        center = Offset(size.width * 0.10f, size.height * 0.10f),
                        radius = size.width * 0.55f,
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.10f, size.height * 0.10f),
                )
                fun cloud(cx: Float, cy: Float, scale: Float, alpha: Float) {
                    val base = size.width * 0.10f * scale
                    val c = Color.White.copy(alpha = alpha)
                    drawOval(c, topLeft = Offset(cx - base * 1.7f, cy - base * 0.25f), size = Size(base * 3.4f, base * 0.9f))
                    drawCircle(c, base * 0.62f, Offset(cx - base * 0.75f, cy - base * 0.15f))
                    drawCircle(c, base * 0.88f, Offset(cx, cy - base * 0.45f))
                    drawCircle(c, base * 0.58f, Offset(cx + base * 0.95f, cy - base * 0.12f))
                }
                cloud(size.width * 0.18f, size.height * 0.09f, 1.0f, 0.38f)
                cloud(size.width * 0.86f, size.height * 0.17f, 0.85f, 0.32f)
                cloud(size.width * 0.62f, size.height * 0.40f, 0.65f, 0.16f)
                // colina aqua al pie de la pantalla
                val hill = Path().apply {
                    moveTo(0f, size.height * 0.90f)
                    cubicTo(
                        size.width * 0.28f, size.height * 0.82f,
                        size.width * 0.62f, size.height * 0.96f,
                        size.width, size.height * 0.86f,
                    )
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(
                    path = hill,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color(0xFF4FD39B).copy(alpha = 0.55f),
                            Color(0xFF1BAE88).copy(alpha = 0.72f),
                        ),
                        startY = size.height * 0.82f,
                        endY = size.height,
                    ),
                )
                val bubbles = listOf(
                    Triple(0.09f, 0.30f, 0.075f),
                    Triple(0.90f, 0.42f, 0.055f),
                    Triple(0.16f, 0.68f, 0.045f),
                    Triple(0.80f, 0.70f, 0.095f),
                    Triple(0.93f, 0.90f, 0.042f),
                    Triple(0.42f, 0.22f, 0.032f),
                )
                for ((fx, fy, fr) in bubbles) {
                    val center = Offset(size.width * fx, size.height * fy)
                    val radius = size.minDimension * fr
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.34f),
                                Color(0xFFBDEBFF).copy(alpha = 0.12f),
                                Color.Transparent,
                            ),
                            center = Offset(center.x - radius * 0.25f, center.y - radius * 0.25f),
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.72f),
                        radius = radius,
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.72f),
                        radius = radius * 0.16f,
                        center = Offset(center.x - radius * 0.38f, center.y - radius * 0.38f),
                    )
                }
            }
            else -> Unit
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

@Composable
fun mythPanelBorderStroke(color: Color? = null): BorderStroke {
    val set = color ?: MythCyan
    return BorderStroke(1.dp, set)
}
