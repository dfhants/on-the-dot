package com.tubetimes.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val TubeBlue = Color(0xFF1C3F94)
val Amber = Color(0xFFB45309)
val StaleRed = Color(0xFFB91C1C)
val GoodGreen = Color(0xFF15803D)

@Composable
fun TubeTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF9DB4F0))
    } else {
        lightColorScheme(primary = TubeBlue)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
