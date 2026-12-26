package com.controlithos.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val MythInk = Color(0xFF071A1F)
val MythPanel = Color(0xFF0D2A30)
val MythPanelHi = Color(0xFF123A40)
val MythLine = Color(0xFF1D4A50)
val MythSeafoam = Color(0xFFCFE9E2)
val MythMuted = Color(0xFF83A9A2)
val MythCyan = Color(0xFF58D6C9)
val MythAmber = Color(0xFFF4B860)
val MythCoral = Color(0xFFF27D72)
val MythViolet = Color(0xFFB7A6E8)

val MythTitle = TextStyle(
    fontFamily = FontFamily.Serif,
    fontWeight = FontWeight.Bold,
    fontSize = 28.sp,
    lineHeight = 32.sp,
    color = MythSeafoam,
)

val MythSection = TextStyle(
    fontFamily = FontFamily.Serif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 19.sp,
    color = MythSeafoam,
)

val MythBody = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    color = MythSeafoam,
)

val MythSmall = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    color = MythMuted,
)

val MythData = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 24.sp,
    color = MythSeafoam,
)

val MythDataSmall = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 13.sp,
    color = MythSeafoam,
)

@Composable
fun MythosTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = MythCyan,
            onPrimary = MythInk,
            secondary = MythAmber,
            onSecondary = MythInk,
            background = MythInk,
            onBackground = MythSeafoam,
            surface = MythPanel,
            onSurface = MythSeafoam,
            outline = MythLine,
            error = MythCoral,
        ),
        content = content,
    )
}
