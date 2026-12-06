package com.pyusic.app.ui.tui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.isSoftStyle
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/**
 * Bordered panel with the title cut into the top line (`┌ Title ┐`). The frame is drawn, not typed, so it does not depend
 * on the character width. Focused: 2 dp accent border. Clickable: pressed state is filled with `selection`.
 */
@Composable
fun TuiPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    focused: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.pyusic
    val borderColor = if (focused) colors.accent else colors.frame
    val borderWidth = if (focused) Dimens.FocusBorder else Dimens.Border
    val cut = MaterialTheme.colorScheme.background
    val titleStyle = MaterialTheme.pyusicText.panelTitle
    val hasHeader = title != null || subtitle != null
    if (com.pyusic.app.ui.theme.isClassicStyle()) {
        // classic: tonal card with a soft shadow, bold title inside, no border
        val shape = pyusicShape(16.dp)
        var card = Modifier.shadow(2.dp, shape).background(colors.panel, shape)
        if (focused) card = card.border(Dimens.FocusBorder, colors.accent, shape)
        if (onClick != null) card = card.clip(shape).clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
        Box(modifier.then(card)) {
            androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (hasHeader) Row(Modifier.padding(bottom = 8.dp)) {
                    if (title != null) Text(title, style = titleStyle, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = if (focused) colors.accent else MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (subtitle != null) Text(subtitle, style = titleStyle, color = colors.dim, maxLines = 1)
                }
                content()
            }
        }
        return
    }
    if (isSoftStyle()) {
        // soft: filled rounded card, thin tonal border, title inside (no cut line)
        val shape = pyusicShape(14.dp)
        var card = Modifier.background(colors.panel, shape).border(if (focused) Dimens.FocusBorder else Dimens.Border, if (focused) colors.accent else colors.frame.copy(alpha = 0.5f), shape)
        if (onClick != null) card = card.clip(shape).clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
        Box(modifier.then(card)) {
            androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (hasHeader) Row(Modifier.padding(bottom = 6.dp)) {
                    if (title != null) Text(title, style = titleStyle, color = if (focused) colors.accent else colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (subtitle != null) Text(subtitle, style = titleStyle, color = colors.dim, maxLines = 1)
                }
                content()
            }
        }
        return
    }
    val rect = pyusicShape()
    Box(modifier) {
        var body = Modifier
            .padding(top = if (hasHeader) 8.dp else 0.dp)
            .border(borderWidth, borderColor, rect)
        if (onClick != null) {
            body = body.clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
        }
        Box(body.padding(top = if (hasHeader) 8.dp else 0.dp).padding(Dimens.PanelPadding)) { content() }
        if (title != null) {
            Text(
                " $title ",
                style = titleStyle,
                color = if (focused) colors.accent else colors.dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp).background(cut),
            )
        }
        if (subtitle != null) {
            Row(Modifier.align(Alignment.TopEnd).padding(end = 12.dp)) {
                Text(" $subtitle ", style = titleStyle, color = colors.dim, maxLines = 1, modifier = Modifier.background(cut))
            }
        }
    }
}
