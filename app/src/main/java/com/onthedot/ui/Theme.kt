package com.onthedot.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The Underground roundel's blue and red (PMS 072 and 485), from the TfL Colour Standard, issue 11.
val TubeBlue = Color(0xFF0019A8)
val TubeRed = Color(0xFFDC241F)
val Amber: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFFFBBF24) else Color(0xFFB45309)
val StaleRed: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFFF87171) else Color(0xFFB91C1C)

private val Light = lightColorScheme(
    primary = TubeBlue,
    background = Color(0xFFE5E9FA),
    onBackground = Color(0xFF131B2E),
    surface = Color(0xFFE5E9FA),
    onSurface = Color(0xFF131B2E),
    surfaceVariant = Color(0xFFD5DBF5),
    onSurfaceVariant = Color(0xFF49546B),
    surfaceContainerLowest = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    secondaryContainer = Color(0xFFC7CFF8),
    onSecondaryContainer = Color(0xFF000F66),
    outline = Color(0xFF7683A0),
    outlineVariant = Color(0xFFB9C5DD),
    inverseSurface = Color(0xFF131B2E),
    inverseOnSurface = Color(0xFFE5E9FA),
    inversePrimary = Color(0xFFA9B6FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9B6FF),
    background = Color(0xFF0B1226),
    onBackground = Color(0xFFE4E9F6),
    surface = Color(0xFF0B1226),
    onSurface = Color(0xFFE4E9F6),
    surfaceVariant = Color(0xFF26314F),
    onSurfaceVariant = Color(0xFFAAB6D3),
    surfaceContainerLowest = Color(0xFF182340),
    surfaceContainer = Color(0xFF1D294A),
    surfaceContainerHigh = Color(0xFF1D294A),
    secondaryContainer = Color(0xFF2F4580),
    onSecondaryContainer = Color(0xFFDCE5FF),
    outline = Color(0xFF7886A8),
    outlineVariant = Color(0xFF3A476A),
    inverseSurface = Color(0xFFE4E9F6),
    inverseOnSurface = Color(0xFF131B2E),
    inversePrimary = TubeBlue,
)

@Composable
fun TubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
