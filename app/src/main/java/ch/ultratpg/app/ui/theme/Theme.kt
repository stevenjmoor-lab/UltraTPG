package ch.ultratpg.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Orange = Color(0xFFFF5A1F)
val OrangeDark = Color(0xFFC43E0B)
val OnTime = Color(0xFF1E9E52)
val Late = Color(0xFFE0461B)
val Cancelled = Color(0xFFB3261E)

private val Light = lightColorScheme(
    primary = Orange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Color(0xFF3C4A5C),
    secondaryContainer = Color(0xFFDCE4F0),
    surface = Color(0xFFFFFBFF),
    surfaceVariant = Color(0xFFF2ECE9),
    background = Color(0xFFFAF7F5),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF8A5C),
    onPrimary = Color(0xFF3A0B00),
    primaryContainer = OrangeDark,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFB8C7DA),
    secondaryContainer = Color(0xFF2E3A48),
    surface = Color(0xFF151312),
    surfaceVariant = Color(0xFF2A2522),
    background = Color(0xFF100E0D),
)

@Composable
fun UltraTpgTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        content = content,
    )
}
