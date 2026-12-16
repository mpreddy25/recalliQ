package com.edgemind.recalliq.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Teal = Color(0xFF2DD4BF)
val Amber = Color(0xFFFBBF24)
val Ok = Color(0xFF34D399)
val Danger = Color(0xFFF87171)

private val Dark = darkColorScheme(
    primary = Teal,
    onPrimary = Color(0xFF00201C),
    secondary = Amber,
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF111821),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF1A2330),
    onSurfaceVariant = Color(0xFF9FB0C3),
    error = Danger,
)

/** Dark-first: easier on OLED batteries and the look we pitched. */
@Composable
fun ReCalliQTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Dark, content = content)
