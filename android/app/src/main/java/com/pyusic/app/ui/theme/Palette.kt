package com.pyusic.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** The 14 palette keys of the TUI (`DEFAULT_PALETTE`) plus the light/dark mode. Values: docs/DESIGN-ANDROID.md section 5.1. */
@Immutable
data class PyusicPalette(
    val id: String,
    val isDark: Boolean,
    val background: Color,
    val darkBackground: Color,
    val lighterBackground: Color,
    val foreground: Color,
    val darkForeground: Color,
    val accent: Color,
    val muted: Color,
    val selection: Color,
    val red: Color,
    val yellow: Color,
    val green: Color,
    val magenta: Color,
    val cyan: Color,
    val blue: Color,
) {
    /** Text on a filled accent/semantic colour. */
    val onAccent: Color get() = if (isDark) darkBackground else background
}

private fun c(hex: Long) = Color(0xFF000000 or hex)

object Palettes {
    const val DEFAULT_ID = "mocha"

    val Mocha = PyusicPalette(
        "mocha", true, c(0x1e1e2e), c(0x181825), c(0x313244), c(0xcdd6f4), c(0x979cac), c(0x89b4fa), c(0x585b70),
        c(0x414354), c(0xf38ba8), c(0xf9e2af), c(0xa6e3a1), c(0xf5c2e7), c(0x94e2d5), c(0x89b4fa),
    )
    val TokyoNight = PyusicPalette(
        "tokyo-night", true, c(0x1a1b26), c(0x16161e), c(0x292e42), c(0xc0caf5), c(0x8c95b7), c(0x7aa2f7), c(0x414868),
        c(0x283860), c(0xf7768e), c(0xe0af68), c(0x9ece6a), c(0xbb9af7), c(0x7dcfff), c(0x7aa2f7),
    )
    val Gruvbox = PyusicPalette(
        "gruvbox", true, c(0x282828), c(0x1d2021), c(0x3c3836), c(0xebdbb2), c(0xb0a290), c(0xfabd2f), c(0x665c54),
        c(0x504945), c(0xfb7d70), c(0xfabd2f), c(0xb8bb26), c(0xd58ea1), c(0x8ec07c), c(0x89a99c),
    )
    val Nord = PyusicPalette(
        "nord", true, c(0x2e3440), c(0x272c36), c(0x3b4252), c(0xd8dee9), c(0xa5b2bd), c(0x88c0d0), c(0x4c566a),
        c(0x3f4858), c(0xd8a1a3), c(0xebcb8b), c(0xa3be8c), c(0xc4a6bd), c(0x8fbcbb), c(0x93b2cd),
    )
    val RosePine = PyusicPalette(
        "rose-pine", true, c(0x191724), c(0x14121f), c(0x26233a), c(0xe0def4), c(0x908caa), c(0xc4a7e7), c(0x6e6a86),
        c(0x403d52), c(0xeb6f92), c(0xf6c177), c(0x8dbf9d), c(0xebbcba), c(0x9ccfd8), c(0x5b9bb5),
    )
    val Latte = PyusicPalette(
        "latte", false, c(0xeff1f5), c(0xe6e9ef), c(0xccd0da), c(0x4c4f69), c(0x565964), c(0x0a4cd2), c(0x9ca0b0),
        c(0xcbcfd6), c(0xaf0f32), c(0x764f0d), c(0x26641c), c(0xa01b7b), c(0x0b6263), c(0x0a4cd2),
    )

    /** Theme ids in the order shown in Settings. */
    val all: List<PyusicPalette> = listOf(Mocha, TokyoNight, Gruvbox, Nord, RosePine, Latte)

    fun byId(id: String?): PyusicPalette = all.firstOrNull { it.id == id } ?: Mocha
}
