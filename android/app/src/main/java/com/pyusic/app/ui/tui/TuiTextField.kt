package com.pyusic.app.ui.tui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/**
 * Single-line text field, min 48 dp: 1 dp `outline` border (2 dp `accent` with focus, `error` colour when [error] is set),
 * accent cursor, optional [prefix] glyph (e.g. `/`), [placeholder], clear `×` when [onClear] is given and the text is not empty.
 * The error text appears under the field, prefixed by `!`. [onImeAction] runs for the keyboard action (Done/Search/Go...);
 * pass [focusRequester] to focus the field programmatically (the keyboard follows).
 */
@Composable
fun TuiTextField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    prefix: String? = null,
    placeholder: String? = null,
    error: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.pyusic
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val border = when {
        error != null -> colors.error
        focused -> colors.accent
        else -> colors.outline
    }
    val style = MaterialTheme.pyusicText.body.copy(color = MaterialTheme.colorScheme.onBackground)
    val shape_ = if (com.pyusic.app.ui.theme.isClassicStyle()) androidx.compose.foundation.shape.RoundedCornerShape(28.dp) else pyusicShape(10.dp)
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.FieldHeight)
                .background(colors.panelDark, shape_)
                .border(if (focused) Dimens.FocusBorder else Dimens.Border, border, shape_)
                .padding(start = if (com.pyusic.app.ui.theme.isClassicStyle()) Dimens.Space16 else Dimens.Space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
        ) {
            if (prefix != null) {
                com.pyusic.app.ui.classic.GlyphText(prefix, MaterialTheme.pyusicText.body, colors.dim)
            }
            Box(Modifier.weight(1f).padding(vertical = Dimens.Space12), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty() && placeholder != null) {
                    Text(placeholder, style = MaterialTheme.pyusicText.body, color = colors.dim, maxLines = 1)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(colors.accent),
                    interactionSource = interaction,
                    keyboardOptions = KeyboardOptions(imeAction = imeAction, keyboardType = keyboardType),
                    keyboardActions = KeyboardActions(onAny = { onImeAction?.invoke() }),
                    modifier = Modifier.fillMaxWidth().let { if (focusRequester != null) it.focusRequester(focusRequester) else it },
                )
            }
            if (onClear != null && value.isNotEmpty()) {
                TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.cd_clear), onClick = onClear, style = MaterialTheme.pyusicText.body)
            } else Box(Modifier.padding(end = Dimens.Space8))
        }
        if (error != null) {
            Text(
                Glyphs.ERROR + " " + error,
                style = MaterialTheme.pyusicText.rowSub, color = colors.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
