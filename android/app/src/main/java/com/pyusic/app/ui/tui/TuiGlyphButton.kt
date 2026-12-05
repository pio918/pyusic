package com.pyusic.app.ui.tui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/** Toolbar button made of a text glyph: touch target >= 48 dp, no border, the description is mandatory. */
@Composable
fun TuiGlyphButton(
    glyph: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    badge: String? = null,
    size: Dp = Dimens.MinTouch,
    style: TextStyle = MaterialTheme.pyusicText.glyphMid,
) {
    val colors = MaterialTheme.pyusic
    val tint = when {
        !enabled -> colors.frame
        active -> colors.accent
        else -> MaterialTheme.colorScheme.onBackground
    }
    Box(
        modifier
            .size(maxOf(size, Dimens.MinTouch))
            .clickable(enabled = enabled, role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
            .semantics { this.contentDescription = contentDescription; selected = active },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph + (badge ?: ""),
            style = style,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}
