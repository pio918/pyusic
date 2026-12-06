package com.pyusic.app.ui.adaptive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Adaptive layout rules. Phones differ in width (dp), text scale and orientation, not in aspect ratio, so the UI reacts to:
 *  - width class: Compact < 600 dp (phones), Medium 600-839 (small tablets, big landscape phones), Expanded >= 840 (tablets, unfolded foldables);
 *  - a "short" window (height < 480 dp: landscape phones), where bars and headers must not eat the screen;
 *  - the system font scale, capped at [MAX_FONT_SCALE] so fixed chrome (bars, buttons) keeps working while text still grows.
 */
enum class WidthClass { Compact, Medium, Expanded }

/** Readable column width on wide screens: content is centred at most this wide. */
val ContentMaxWidth: Dp = 720.dp

const val MAX_FONT_SCALE = 1.6f

data class WindowInfo(val widthClass: WidthClass, val short: Boolean, val widthDp: Int, val heightDp: Int) {
    /** Navigation goes to a side rail when the window is wide or short (landscape phones). */
    val useRail: Boolean get() = widthClass != WidthClass.Compact || (short && widthDp >= 560)
    /** Now Playing puts the cover beside the controls. */
    val sideBySidePlayer: Boolean get() = widthDp > heightDp && widthDp >= 560
}

val LocalWindowInfo = compositionLocalOf { WindowInfo(WidthClass.Compact, false, 411, 891) }

@Composable
@ReadOnlyComposable
private fun classify(): WindowInfo {
    val c = LocalConfiguration.current
    val w = c.screenWidthDp
    val h = c.screenHeightDp
    return WindowInfo(
        widthClass = when { w >= 840 -> WidthClass.Expanded; w >= 600 -> WidthClass.Medium; else -> WidthClass.Compact },
        short = h < 480, widthDp = w, heightDp = h,
    )
}

/** Provides [LocalWindowInfo] and caps the font scale. Wrap the whole UI once. */
@Composable
fun AdaptiveProvider(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val capped = Density(d.density, fontScale = minOf(d.fontScale, MAX_FONT_SCALE))
    CompositionLocalProvider(LocalDensity provides capped, LocalWindowInfo provides classify(), content = content)
}
