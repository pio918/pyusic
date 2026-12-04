package com.pyusic.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalPyusicColors = staticCompositionLocalOf { DarkPyusicColors }
val LocalPyusicTextStyles = staticCompositionLocalOf { DefaultPyusicTextStyles }

/** Custom tokens: `MaterialTheme.pyusic.dead`, `MaterialTheme.pyusicText.trackTitle`. */
val MaterialTheme.pyusic: PyusicColors
    @Composable @ReadOnlyComposable get() = LocalPyusicColors.current

val MaterialTheme.pyusicText: PyusicTextStyles
    @Composable @ReadOnlyComposable get() = LocalPyusicTextStyles.current

@Composable
fun PyusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalPyusicColors provides if (darkTheme) DarkPyusicColors else LightPyusicColors,
        LocalPyusicTextStyles provides DefaultPyusicTextStyles,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = PyusicTypography,
            shapes = PyusicShapes,
            content = content,
        )
    }
}
