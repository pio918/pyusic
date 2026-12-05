package com.pyusic.app.ui.tui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
        Text(
            glyph,
            style = MaterialTheme.pyusicText.body,
            color = if (!enabled) colors.frame else if (on) colors.accent else colors.dim,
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
 * Checkbox row `[x] Label` / `[ ] Label`, min 48 dp, whole row toggles. TalkBack reads the checked state (role Checkbox).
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
