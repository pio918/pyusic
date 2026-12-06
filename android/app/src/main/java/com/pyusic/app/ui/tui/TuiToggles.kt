package com.pyusic.app.ui.tui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

@Composable
private fun ToggleRow(
    glyph: String,
    on: Boolean,
    label: String,
    description: String?,
    enabled: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.pyusic
    val fg = if (enabled) MaterialTheme.colorScheme.onBackground else colors.frame
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch).padding(horizontal = Dimens.Space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
    ) {
        val tint = if (!enabled) colors.frame else if (on) colors.accent else colors.dim
        if (com.pyusic.app.ui.theme.isClassicStyle()) {
            val radio = glyph == Glyphs.RADIO_ON || glyph == Glyphs.RADIO_OFF
            androidx.compose.foundation.Canvas(Modifier.width(32.dp).height(24.dp).clearAndSetSemantics { }) {
                val d = 20.dp.toPx(); val x = (size.width - d) / 2; val y = (size.height - d) / 2
                val st = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
                if (radio) {
                    drawCircle(tint, d / 2 - 1.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2), style = st)
                    if (on) drawCircle(tint, d / 4, androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                } else {
                    val r = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
                    if (on) drawRoundRect(tint, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(d, d), r)
                    else drawRoundRect(tint, androidx.compose.ui.geometry.Offset(x + 1.dp.toPx(), y + 1.dp.toPx()), androidx.compose.ui.geometry.Size(d - 2.dp.toPx(), d - 2.dp.toPx()), r, style = st)
                    if (on) {
                        val p = androidx.compose.ui.graphics.Path().apply {
                            moveTo(x + d * 0.25f, y + d * 0.52f); lineTo(x + d * 0.43f, y + d * 0.70f); lineTo(x + d * 0.76f, y + d * 0.32f)
                        }
                        drawPath(p, colors.onAccent, style = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                }
            }
        } else Text(
            glyph,
            style = MaterialTheme.pyusicText.body,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(32.dp).clearAndSetSemantics { },
        )
        Column(Modifier.padding(vertical = Dimens.Space8)) {
            Text(label, style = MaterialTheme.pyusicText.body, color = fg)
            if (description != null) Text(description, style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
        }
    }
}

/**
 * Checkbox row `(•) Label` / `( ) Label`, min 48 dp, whole row toggles. TalkBack reads the checked state (role Checkbox).
 */
@Composable
fun TuiCheckbox(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) = ToggleRow(
    if (checked) Glyphs.CHECKBOX_ON else Glyphs.CHECKBOX_OFF, checked, label, description, enabled,
    modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
)

/** Radio row `(•) Label` / `( ) Label`; [selected] is the chosen option. Use one per option. */
@Composable
fun TuiRadioRow(
    selected: Boolean,
    onSelect: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) = ToggleRow(
    if (selected) Glyphs.RADIO_ON else Glyphs.RADIO_OFF, selected, label, description, enabled,
    modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
)
