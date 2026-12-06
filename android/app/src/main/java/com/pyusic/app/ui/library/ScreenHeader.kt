package com.pyusic.app.ui.library

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

private const val CORNER_OPEN = "┌ "
private const val CORNER_CLOSE = " ┐"

/** Screen header `┌ Title ┐` (design 4): accent text, 56 dp, actions on the right. The corners are decorative for TalkBack. */
@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.statusBarsPadding().fillMaxWidth().heightIn(min = Dimens.HeaderHeight).padding(start = Dimens.ScreenMargin, end = Dimens.Space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (com.pyusic.app.ui.theme.isClassicStyle()) title else CORNER_OPEN + title + CORNER_CLOSE,
            style = MaterialTheme.pyusicText.screenTitle,
            color = if (com.pyusic.app.ui.theme.isClassicStyle()) MaterialTheme.colorScheme.onBackground else MaterialTheme.pyusic.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = title; heading() },
        )
        actions()
    }
}
