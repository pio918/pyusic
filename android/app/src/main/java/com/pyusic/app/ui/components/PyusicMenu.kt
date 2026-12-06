package com.pyusic.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.pyusic.app.ui.theme.PyusicRect
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/** One entry of a [PyusicMenu]. [glyph] is a decorative prefix (the label is the accessible name). */
data class MenuItem(val label: String, val onClick: () -> Unit, val enabled: Boolean = true, val glyph: String? = null)

/**
 * Drop-down menu in TUI style: sharp corners, 1 dp `outline` border, `panel` fill, rows of 48 dp. Must be placed inside the
 * Box that contains its anchor. Selecting an item closes the menu first, then runs the item.
 */
@Composable
fun PyusicMenu(expanded: Boolean, onDismiss: () -> Unit, items: List<MenuItem>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.pyusic
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = modifier,
        shape = pyusicShape(12.dp),
        containerColor = colors.panel,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, colors.outline),
    ) {
        items.forEach { item ->
            DropdownMenuItem(
                text = {
                    Row {
                        if (item.glyph != null) {
                            Text(item.glyph + " ", style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.clearAndSetSemantics { })
                        }
                        Text(item.label, style = MaterialTheme.pyusicText.body)
                    }
                },
                enabled = item.enabled,
                onClick = { onDismiss(); item.onClick() },
            )
        }
    }
}
