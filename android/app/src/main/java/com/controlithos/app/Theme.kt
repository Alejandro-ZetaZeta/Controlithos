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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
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
    GLASS("glass", "Cristal", "Aurora oscura, cristal translúcido flotante y azul iOS."),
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
    bg = Color(0xFF0A1238),
    gradient = listOf(Color(0xFF0A1238), Color(0xFF2A1B6B), Color(0xFF0A3A6C), Color(0xFF0A5966)),
    panel = Color(0x780E193A),
    panelHi = Color(0x2EFFFFFF),
    line = Color(0x40FFFFFF),
    text = Color(0xFFF5F8FF),
    muted = Color(0xFFB9C8E8),
    accent = Color(0xFF64D2FF),
    onAccent = Color(0xFFFFFFFF),
    amber = Color(0xFFFFD166),
    coral = Color(0xFFFF6B7A),
    violet = Color(0xFFC4A1FF),
    titleFont = FontFamily.SansSerif,
    bodyFont = FontFamily.SansSerif,
    dataFont = FontFamily.SansSerif,
    corner = 30.dp,
    borderWidth = 1.dp,
    shadow = 18.dp,
    panelGradient = listOf(Color(0x73141F45), Color(0x470B1530)),
    panelBorder = Color(0x66FFFFFF),
    shadowColor = Color(0x80020A20),
    buttonGradient = listOf(Color(0xFF4CB8FF), Color(0xFF0A6CF0)),
    buttonCorner = 26.dp,
    decor = 1,
    lightBars = false,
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

private fun Modifier.glassSurface(palette: MythPalette, accent: Color?): Modifier {
    val shape = RoundedCornerShape(palette.corner)
    val shadowLayers = 10
    val shadowed = this.drawBehind {
        if (palette.shadow <= 0.dp) return@drawBehind
        val cr = palette.corner.toPx()
        val maxGrow = palette.shadow.toPx() * 0.42f
        val baseShift = palette.shadow.toPx() * 0.22f
        for (i in shadowLayers downTo 1) {
            val f = i / shadowLayers.toFloat()
            val grow = maxGrow * f
            val dy = baseShift * (0.35f + 0.65f * f)
            drawRoundRect(
                color = Color(0xFF020817).copy(alpha = 0.038f),
                topLeft = Offset(-grow, -grow + dy),
                size = Size(size.width + grow * 2f, size.height + grow * 2f),
                cornerRadius = CornerRadius(cr + grow, cr + grow),
            )
        }
    }
    return shadowed
        .clip(shape)
        .drawBehind {
            val radius = CornerRadius(palette.corner.toPx(), palette.corner.toPx())
            val stroke = palette.borderWidth.toPx()
            // Vidrio base: tinte oscuro translúcido que deja ver el aurora de fondo.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = palette.panelGradient,
                    startY = 0f,
                    endY = size.height,
                ),
                cornerRadius = radius,
            )
            // Luz difusa superior izquierda, como un reflejo sobre el vidrio.
            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.18f, 0f),
                    radius = size.width * 0.95f,
                ),
                cornerRadius = radius,
            )
            // Reflejo vertical suave en la mitad superior.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.55f,
                ),
                cornerRadius = radius,
            )
            // Borde con gradiente especular: más luz arriba-izquierda, más tenue abajo.
            val borderColors = if (accent != null) {
                listOf(accent.copy(alpha = 0.80f), accent.copy(alpha = 0.35f))
            } else {
                listOf(
                    Color.White.copy(alpha = 0.60f),
                    Color.White.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.30f),
                )
            }
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = borderColors,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height),
                ),
                cornerRadius = radius,
                style = Stroke(width = stroke),
            )
            // Filo interior muy sutil para dar grosor al cristal.
            val inset = 1.6.dp.toPx()
            drawRoundRect(
                color = Color.White.copy(alpha = 0.08f),
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2f, size.height - inset * 2f),
                cornerRadius = CornerRadius(
                    (palette.corner - 1.6.dp).toPx().coerceAtLeast(0f),
                    (palette.corner - 1.6.dp).toPx().coerceAtLeast(0f),
                ),
                style = Stroke(width = 0.8.dp.toPx()),
            )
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
    if (palette.kind == AppTheme.GLASS) {
        var m = modifier.glassSurface(palette, accent)
        if (onClick != null) m = m.clickable { onClick() }
        Box(modifier = m) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
        return
    }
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
            else -> Unit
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
                fun orb(fx: Float, fy: Float, radiusFactor: Float, color: Color, alpha: Float) {
                    val center = Offset(size.width * fx, size.height * fy)
                    val radius = size.width * radiusFactor
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                color.copy(alpha = alpha),
                                color.copy(alpha = alpha * 0.55f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                }
                orb(0.05f, 0.12f, 0.78f, Color(0xFF2F6BFF), 0.95f)
                orb(0.98f, 0.05f, 0.66f, Color(0xFF8B5CF6), 0.90f)
                orb(1.00f, 0.64f, 0.64f, Color(0xFF19D3E6), 0.72f)
                orb(0.10f, 0.90f, 0.72f, Color(0xFF3B82F6), 0.72f)
                orb(0.80f, 0.92f, 0.55f, Color(0xFFEC4899), 0.56f)
                orb(0.52f, 0.44f, 0.38f, Color(0xFFFF9F6B), 0.30f)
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
