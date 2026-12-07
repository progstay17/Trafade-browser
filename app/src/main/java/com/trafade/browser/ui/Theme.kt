package com.trafade.browser.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Ink = Color(0xFF0B1220)
private val Mint = Color(0xFF0F766E)
private val MintLight = Color(0xFFDBEFEC)
private val Violet = Color(0xFF5B21B6)
private val Paper = Color(0xFFFBFCFD)

private val TrafadeColors = lightColorScheme(
    primary = Mint,
    onPrimary = Color.White,
    primaryContainer = MintLight,
    onPrimaryContainer = Ink,
    secondary = Violet,
    onSecondary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEDF1F4),
    onSurfaceVariant = Color(0xFF47525C),
    outline = Color(0xFFB6C0C8)
)

@Composable
fun TrafadeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TrafadeColors, content = content)
}
