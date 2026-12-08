package com.tefaalexandria.arabeyti.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val scheme = lightColorScheme(
    primary = Color(0xFF0B3D91),
    onPrimary = Color.White,
    secondary = Color(0xFF1565C0),
    tertiary = Color(0xFF8A6D00),
    error = Color(0xFFB3261E),
    background = Color(0xFFF7F9FC),
    surface = Color.White
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
