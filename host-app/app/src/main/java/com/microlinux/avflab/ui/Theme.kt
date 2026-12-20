package com.microlinux.avflab.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Technical dark palette for Microdroid Linux Lab. */
object LabColors {
    val Background = Color(0xFF070B10)
    val Surface = Color(0xFF0E141C)
    val SurfaceAlt = Color(0xFF131C27)
    val Outline = Color(0xFF1F2C3A)
    val Text = Color(0xFFE6EDF3)
    val Muted = Color(0xFF93A4B8)
    val Cyan = Color(0xFF35D0E0)
    val Green = Color(0xFF5BE49B)
    val Amber = Color(0xFFFFB454)
    val Red = Color(0xFFFF6B6B)
}

private val LabColorScheme = darkColorScheme(
    primary = LabColors.Cyan,
    onPrimary = Color(0xFF00272C),
    secondary = LabColors.Green,
    onSecondary = Color(0xFF00210F),
    tertiary = LabColors.Amber,
    onTertiary = Color(0xFF2A1800),
    background = LabColors.Background,
    onBackground = LabColors.Text,
    surface = LabColors.Surface,
    onSurface = LabColors.Text,
    surfaceVariant = LabColors.SurfaceAlt,
    onSurfaceVariant = LabColors.Muted,
    outline = LabColors.Outline,
    error = LabColors.Red,
    onError = Color(0xFF2A0000),
)

@Composable
fun LabTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LabColorScheme, content = content)
}
