package com.pyusic.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Palette: see docs/DESIGN-ANDROID.md (contrast ratios computed there).

internal val DarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF7FD1B9),
    onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF1F5143),
    onPrimaryContainer = Color(0xFFB8F0DE),
    secondary = Color(0xFFB0BCCB),
    onSecondary = Color(0xFF1B2330),
    secondaryContainer = Color(0xFF2C3544),
    onSecondaryContainer = Color(0xFFDCE4F0),
    tertiary = Color(0xFFF2C14E),
    onTertiary = Color(0xFF3A2A00),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4A0A06),
    errorContainer = Color(0xFF5C1D18),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101114),
    onBackground = Color(0xFFE6E8EC),
    surface = Color(0xFF16181C),
    onSurface = Color(0xFFE6E8EC),
    surfaceVariant = Color(0xFF262A31),
    onSurfaceVariant = Color(0xFFA9AFBA),
    surfaceTint = Color(0xFF7FD1B9),
    outline = Color(0xFF7C8491),
    outlineVariant = Color(0xFF363B44),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE6E8EC),
    inverseOnSurface = Color(0xFF16181C),
    inversePrimary = Color(0xFF00695A),
    surfaceBright = Color(0xFF2B2F36),
    surfaceDim = Color(0xFF101114),
    surfaceContainerLowest = Color(0xFF0B0C0E),
    surfaceContainerLow = Color(0xFF13151A),
    surfaceContainer = Color(0xFF1D2025),
    surfaceContainerHigh = Color(0xFF23272D),
    surfaceContainerHighest = Color(0xFF2B2F36),
)

internal val LightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF00695A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFBDEBDD),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF475569),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDE5F0),
    onSecondaryContainer = Color(0xFF111A28),
    tertiary = Color(0xFF8A6100),
    onTertiary = Color(0xFFFFFFFF),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF14161A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14161A),
    surfaceVariant = Color(0xFFE1E4E9),
    onSurfaceVariant = Color(0xFF4B5260),
    surfaceTint = Color(0xFF00695A),
    outline = Color(0xFF6F7683),
    outlineVariant = Color(0xFFC9CDD4),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF22252B),
    inverseOnSurface = Color(0xFFF1F2F4),
    inversePrimary = Color(0xFF7FD1B9),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFDADDE2),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F4F7),
    surfaceContainer = Color(0xFFEEF0F3),
    surfaceContainerHigh = Color(0xFFE8EAEE),
    surfaceContainerHighest = Color(0xFFE1E4E9),
)

/** Tokens that Material 3 has no slot for. Read them with `MaterialTheme.pyusic`. */
@Immutable
data class PyusicColors(
    /** Text/icons of dead tracks (always paired with a cross icon, never colour alone). */
    val dead: Color,
    /** Current track accent (title, equalizer glyph, left bar). */
    val playing: Color,
    /** Filled favorite star. */
    val favorite: Color,
    /** Row background of the current track. */
    val playingContainer: Color,
    /** Placeholder behind covers while loading / on error. */
    val coverPlaceholder: Color,
)

internal val DarkPyusicColors = PyusicColors(
    dead = Color(0xFF8A8F98),
    playing = Color(0xFF7FD1B9),
    favorite = Color(0xFFF2C14E),
    playingContainer = Color(0xFF1B2A27),
    coverPlaceholder = Color(0xFF262A31),
)

internal val LightPyusicColors = PyusicColors(
    dead = Color(0xFF6B717C),
    playing = Color(0xFF00695A),
    favorite = Color(0xFF8A6100),
    playingContainer = Color(0xFFE3F3EE),
    coverPlaceholder = Color(0xFFE1E4E9),
)
