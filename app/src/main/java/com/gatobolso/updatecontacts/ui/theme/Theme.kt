package com.gatobolso.updatecontacts.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val EmeraldPrimary = Color(0xFF00796B)
private val EmeraldContainer = Color(0xFFB2DFDB)
private val EmeraldDarkPrimary = Color(0xFF4DB6AC)
private val EmeraldDarkContainer = Color(0xFF004D40)

private val LightColors = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF2E7D32),
    onSecondary = Color.White
)

private val DarkColors = darkColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = Color(0xFF003731),
    primaryContainer = EmeraldDarkContainer,
    onPrimaryContainer = Color(0xFF80CBC4),
    secondary = Color(0xFF81C784),
    onSecondary = Color(0xFF00390B)
)

@Composable
fun UpdateContactsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
