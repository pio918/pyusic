package com.pyusic.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Semantic tokens (docs/DESIGN-ANDROID.md 5.3). Read them with `MaterialTheme.pyusic`. */
@Immutable
data class PyusicColors(
    val palette: PyusicPalette,
    val isDark: Boolean,
    val accent: Color,
    val onAccent: Color,
    val favorite: Color,
    val downloaded: Color,
    val downloading: Color,
    val queued: Color,
    /** Text/glyph of dead tracks (always paired with a cross glyph and strikethrough). */
    val dead: Color,
    val error: Color,
    val warning: Color,
    val success: Color,
    val info: Color,
    val highlight: Color,
    val dim: Color,
    /** Decorative frames and dividers (never text). */
    val frame: Color,
    /** Border of interactive controls (>= 3:1). */
    val outline: Color,
    val panel: Color,
    val panelDark: Color,
    val selection: Color,
    val scrim: Color,
    // Kept for the existing screens until they are rewritten.
    val playing: Color,
    val playingContainer: Color,
    val coverPlaceholder: Color,
)

internal fun PyusicPalette.toColors() = PyusicColors(
    palette = this,
    isDark = isDark,
    accent = accent,
    onAccent = onAccent,
    favorite = yellow,
    downloaded = green,
    downloading = cyan,
    queued = darkForeground,
    dead = darkForeground,
    error = red,
    warning = yellow,
    success = green,
    info = blue,
    highlight = magenta,
    dim = darkForeground,
    frame = muted,
    outline = darkForeground,
    panel = lighterBackground,
    panelDark = darkBackground,
    selection = selection,
    scrim = Color.Black.copy(alpha = 0.6f),
    playing = accent,
    playingContainer = selection,
    coverPlaceholder = lighterBackground,
)

/** Palette -> Material3 ColorScheme (docs/DESIGN-ANDROID.md section 6). */
internal fun PyusicPalette.toColorScheme(): ColorScheme {
    val on = onAccent
    return if (isDark) {
        darkColorScheme(
            primary = accent, onPrimary = on,
            primaryContainer = selection, onPrimaryContainer = foreground,
            secondary = magenta, onSecondary = on,
            secondaryContainer = lighterBackground, onSecondaryContainer = foreground,
            tertiary = cyan, onTertiary = on,
            tertiaryContainer = lighterBackground, onTertiaryContainer = foreground,
            error = red, onError = on,
            errorContainer = lighterBackground, onErrorContainer = red,
            background = background, onBackground = foreground,
            surface = background, onSurface = foreground,
            surfaceVariant = lighterBackground, onSurfaceVariant = darkForeground,
            surfaceTint = accent,
            outline = darkForeground, outlineVariant = muted,
            scrim = Color.Black,
            inverseSurface = foreground, inverseOnSurface = background, inversePrimary = blue,
            surfaceBright = lighterBackground, surfaceDim = darkBackground,
            surfaceContainerLowest = darkBackground, surfaceContainerLow = background,
            surfaceContainer = lighterBackground, surfaceContainerHigh = lighterBackground,
            surfaceContainerHighest = selection,
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = on,
            primaryContainer = selection, onPrimaryContainer = foreground,
            secondary = magenta, onSecondary = on,
            secondaryContainer = lighterBackground, onSecondaryContainer = foreground,
            tertiary = cyan, onTertiary = on,
            tertiaryContainer = lighterBackground, onTertiaryContainer = foreground,
            error = red, onError = on,
            errorContainer = lighterBackground, onErrorContainer = red,
            background = background, onBackground = foreground,
            surface = background, onSurface = foreground,
            surfaceVariant = lighterBackground, onSurfaceVariant = darkForeground,
            surfaceTint = accent,
            outline = darkForeground, outlineVariant = muted,
            scrim = Color.Black,
            inverseSurface = foreground, inverseOnSurface = background, inversePrimary = blue,
            surfaceBright = lighterBackground, surfaceDim = darkBackground,
            surfaceContainerLowest = darkBackground, surfaceContainerLow = background,
            surfaceContainer = lighterBackground, surfaceContainerHigh = lighterBackground,
            surfaceContainerHighest = selection,
        )
    }
}
