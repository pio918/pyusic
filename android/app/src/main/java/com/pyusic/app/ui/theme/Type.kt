package com.pyusic.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pyusic.app.R

/** JetBrains Mono NL (no ligatures), OFL 1.1. Advance 0.6 em. */
val PyusicMono = FontFamily(
    Font(R.font.jetbrainsmono_regular, FontWeight.Normal),
    Font(R.font.jetbrainsmono_medium, FontWeight.Medium),
    Font(R.font.jetbrainsmono_bold, FontWeight.Bold),
)

@Suppress("DEPRECATION")
private fun mono(weight: FontWeight, size: Int, line: Int) = TextStyle(
    fontFamily = PyusicMono,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = 0.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

/** Role-named styles (docs/DESIGN-ANDROID.md section 3). */
@Immutable
data class PyusicTextStyles(
    val screenTitle: TextStyle,
    val panelTitle: TextStyle,
    val rowTitle: TextStyle,
    val rowSub: TextStyle,
    val body: TextStyle,
    val button: TextStyle,
    val label: TextStyle,
    val time: TextStyle,
    val nowTitle: TextStyle,
    val nowSub: TextStyle,
    val glyphLarge: TextStyle,
    val glyphMid: TextStyle,
    // Names used by the screens not yet rewritten.
    val trackTitle: TextStyle,
    val trackSubtitle: TextStyle,
    val caption: TextStyle,
    val miniTitle: TextStyle,
    val miniSubtitle: TextStyle,
    val nowPlayingTitle: TextStyle,
    val nowPlayingArtist: TextStyle,
)

/** Same roles in the system sans font and slightly larger, for the Classic style. */
internal fun PyusicTextStyles.asSans(): PyusicTextStyles {
    fun TextStyle.sans(scale: Float = 1.06f) = copy(fontFamily = FontFamily.Default, fontSize = fontSize * scale, lineHeight = lineHeight * scale)
    return PyusicTextStyles(
        screenTitle.sans(1.3f), panelTitle.sans(), rowTitle.sans(1.1f), rowSub.sans(), body.sans(), button.sans(), label.sans(), time.sans(),
        nowTitle.sans(1.15f), nowSub.sans(1.1f), glyphLarge, glyphMid,
        trackTitle.sans(1.1f), trackSubtitle.sans(), caption.sans(), miniTitle.sans(1.1f), miniSubtitle.sans(), nowPlayingTitle.sans(1.15f), nowPlayingArtist.sans(1.1f),
    )
}

internal val DefaultPyusicTextStyles = run {
    val rowTitle = mono(FontWeight.Normal, 14, 20)
    val rowSub = mono(FontWeight.Normal, 12, 16)
    val label = mono(FontWeight.Medium, 12, 16)
    val nowTitle = mono(FontWeight.Bold, 20, 26)
    val nowSub = mono(FontWeight.Normal, 14, 20)
    PyusicTextStyles(
        screenTitle = mono(FontWeight.Bold, 18, 24),
        panelTitle = mono(FontWeight.Bold, 12, 16),
        rowTitle = rowTitle,
        rowSub = rowSub,
        body = mono(FontWeight.Normal, 14, 20),
        button = mono(FontWeight.Medium, 14, 20),
        label = label,
        time = mono(FontWeight.Normal, 12, 16),
        nowTitle = nowTitle,
        nowSub = nowSub,
        glyphLarge = mono(FontWeight.Normal, 28, 32),
        glyphMid = mono(FontWeight.Normal, 20, 24),
        trackTitle = rowTitle,
        trackSubtitle = rowSub,
        caption = label,
        miniTitle = rowTitle,
        miniSubtitle = rowSub,
        nowPlayingTitle = nowTitle,
        nowPlayingArtist = nowSub,
    )
}

internal val PyusicTypography = Typography(
    displayLarge = mono(FontWeight.Bold, 18, 24),
    displayMedium = mono(FontWeight.Bold, 18, 24),
    displaySmall = mono(FontWeight.Bold, 18, 24),
    headlineLarge = mono(FontWeight.Bold, 20, 26),
    headlineMedium = mono(FontWeight.Bold, 20, 26),
    headlineSmall = mono(FontWeight.Bold, 18, 24),
    titleLarge = mono(FontWeight.Bold, 18, 24),
    titleMedium = mono(FontWeight.Normal, 14, 20),
    titleSmall = mono(FontWeight.Bold, 12, 16),
    bodyLarge = mono(FontWeight.Normal, 14, 20),
    bodyMedium = mono(FontWeight.Normal, 14, 20),
    bodySmall = mono(FontWeight.Normal, 12, 16),
    labelLarge = mono(FontWeight.Medium, 14, 20),
    labelMedium = mono(FontWeight.Medium, 12, 16),
    labelSmall = mono(FontWeight.Medium, 12, 16),
)
