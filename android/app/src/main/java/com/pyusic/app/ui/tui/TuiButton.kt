package com.pyusic.app.ui.tui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/**
 * Text button, 48 dp high (min width 64). Secondary: 1 dp `outline` border. [primary]: filled with `accent`.
 * [glyph] is a decorative prefix (`▶ Play`); the accessible name is [text]. [loading] replaces the text with `░░░`,
 * announces "Loading" and ignores taps. (Design 11 shows `[ ▶ Play ]`: the brackets are the drawn border here.)
 */
@Composable
fun TuiButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: String? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val colors = MaterialTheme.pyusic
    val active = enabled && !loading
    val classic = com.pyusic.app.ui.theme.isClassicStyle()
    val shape_ = if (classic) androidx.compose.foundation.shape.RoundedCornerShape(24.dp) else pyusicShape(10.dp)
    val fg = when {
        !enabled -> colors.frame
        primary -> colors.onAccent
        else -> MaterialTheme.colorScheme.onBackground
    }
    var m = modifier.heightIn(min = Dimens.ButtonHeight).defaultMinSize(minWidth = Dimens.ButtonMinWidth)
    m = if (primary && enabled) m.background(colors.accent, shape_)
    else m.border(Dimens.Border, if (enabled) colors.outline else colors.frame, shape_)
    val loadingText = stringResource(R.string.cd_loading)
    Row(
        m.clickable(enabled = active, role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
            .semantics { if (loading) stateDescription = loadingText }
            .padding(horizontal = if (classic) 10.dp else 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        if (loading) {
            Text(Glyphs.LOADING_BLOCKS, style = MaterialTheme.pyusicText.button, color = fg, maxLines = 1, modifier = Modifier.clearAndSetSemantics { })
        } else {
            val icon = if (classic && glyph != null) com.pyusic.app.ui.classic.classicIconFor(glyph) else null
            if (icon != null) {
                com.pyusic.app.ui.classic.ClassicIconView(icon, fg, Modifier.clearAndSetSemantics { }, 20.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            } else if (glyph != null && !classic) {
                Text(glyph + " ", style = MaterialTheme.pyusicText.button, color = fg, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
            }
            Text(text, style = MaterialTheme.pyusicText.button, color = fg, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
