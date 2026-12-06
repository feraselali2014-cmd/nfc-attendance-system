package com.nfcattendance.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object StatusColors {
    val success = Color(0xFF1B7F3B)
    val checkout = Color(0xFF1F5FAF)
    val warning = Color(0xFFB26A00)
    val error = Color(0xFFB3261E)
    val pending = Color(0xFF6B5BAA)
    val neutral = Color(0xFF5F6368)
}

private val Light = lightColorScheme(
    primary = Color(0xFF1F5FAF),
    secondary = Color(0xFF3C6E71),
    tertiary = Color(0xFF6B5BAA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9CC2FF),
    secondary = Color(0xFF8FC8CB),
    tertiary = Color(0xFFC9BEFF),
)

@Composable
fun AttendanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
