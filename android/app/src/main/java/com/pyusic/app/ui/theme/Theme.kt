package com.pyusic.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.pyusic.app.AppGraph

val LocalPyusicColors = staticCompositionLocalOf { Palettes.Mocha.toColors() }
val LocalPyusicTextStyles = staticCompositionLocalOf { DefaultPyusicTextStyles }

/** Custom tokens: `MaterialTheme.pyusic.accent`, `MaterialTheme.pyusicText.rowTitle`. */
val MaterialTheme.pyusic: PyusicColors
    @Composable @ReadOnlyComposable get() = LocalPyusicColors.current

val MaterialTheme.pyusicText: PyusicTextStyles
    @Composable @ReadOnlyComposable get() = LocalPyusicTextStyles.current

/** Reads the chosen theme from [AppGraph.themeId]; changing it recomposes the whole UI at once. */
@Composable
fun PyusicTheme(content: @Composable () -> Unit) {
    val id by AppGraph.themeId.collectAsState()
    PyusicTheme(Palettes.byId(id), content)
}

@Composable
fun PyusicTheme(palette: PyusicPalette, content: @Composable () -> Unit) {
    val colors = remember(palette) { palette.toColors() }
    val scheme = remember(palette) { palette.toColorScheme() }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !palette.isDark
            controller.isAppearanceLightNavigationBars = !palette.isDark
        }
    }
    val classic by AppGraph.classicStyle.collectAsState()
    val texts = remember(classic) { if (classic) DefaultPyusicTextStyles.asSans() else DefaultPyusicTextStyles }
    CompositionLocalProvider(
        LocalPyusicColors provides colors,
        LocalPyusicTextStyles provides texts,
    ) {
        MaterialTheme(colorScheme = scheme, typography = PyusicTypography, shapes = PyusicShapes, content = content)
    }
}
