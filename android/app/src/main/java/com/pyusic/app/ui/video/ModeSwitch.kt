package com.pyusic.app.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.isClassicStyle
import com.pyusic.app.ui.theme.isSoftStyle
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.rememberTuiIndication

/**
 * Music / Video, at the top right of the main screens. Pure: `[Music] Video`; soft and classic: a rounded segmented
 * control, the chosen half filled (solid in classic).
 */
@Composable
fun ModeSwitch(modifier: Modifier = Modifier) {
    val video by AppGraph.videoMode.collectAsState()
    val colors = MaterialTheme.pyusic
    val classic = isClassicStyle()
    val rounded = classic || isSoftStyle()
    val shape = RoundedCornerShape(if (classic) 20.dp else 12.dp)
    Row(
        modifier.padding(end = 4.dp).let { if (rounded) it.border(Dimens.Border, colors.frame, shape) else it }.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to R.string.mode_music, true to R.string.mode_video).forEach { (value, label) ->
            val on = video == value
            val text = stringResource(label)
            Box(
                Modifier.defaultMinSize(minWidth = 56.dp, minHeight = Dimens.MinTouch)
                    .selectable(on, role = Role.Tab, indication = rememberTuiIndication(), interactionSource = null) { AppGraph.setVideoMode(value) }
                    .semantics { contentDescription = text },
                contentAlignment = Alignment.Center,
            ) {
                if (rounded && on) Box(
                    Modifier.matchParentSize().padding(4.dp)
                        .background(if (classic) colors.accent else colors.accent.copy(alpha = 0.30f), shape),
                )
                Text(
                    if (rounded) text else if (on) "[$text]" else " $text ",
                    style = MaterialTheme.pyusicText.label,
                    color = if (!on) colors.dim else if (classic) colors.onAccent else colors.accent,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(horizontal = if (rounded) 10.dp else 2.dp),
                )
            }
        }
    }
}
