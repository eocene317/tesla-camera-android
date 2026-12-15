package com.teslacamera.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val TeslaRed = Color(0xFFE82127)
val TeslaDarkBackground = Color(0xFF0F1115)
val TeslaDarkSurface = Color(0xFF171A21)
val TeslaDarkSurfaceVariant = Color(0xFF222733)
val TeslaBorder = Color(0xFF2D3342)
val TeslaTextPrimary = Color(0xFFF3F5F8)
val TeslaTextSecondary = Color(0xFF9BA4B5)
val TeslaSuccess = Color(0xFF22C55E)
val TeslaWarning = Color(0xFFF59E0B)

private val TeslaDarkColorScheme = darkColorScheme(
    primary = TeslaRed,
    onPrimary = Color.White,
    secondary = Color(0xFF3B82F6),
    onSecondary = Color.White,
    background = TeslaDarkBackground,
    onBackground = TeslaTextPrimary,
    surface = TeslaDarkSurface,
    onSurface = TeslaTextPrimary,
    surfaceVariant = TeslaDarkSurfaceVariant,
    onSurfaceVariant = TeslaTextSecondary,
    outline = TeslaBorder,
    error = Color(0xFFEF4444),
    onError = Color.White,
)

@Composable
fun TeslaCameraTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = TeslaDarkColorScheme,
        content = content,
    )
}
