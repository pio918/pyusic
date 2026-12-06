package com.pyusic.app.ui.tui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/**
 * Character progress bar `━━━●───`. The number of columns follows the available width (monospace advance = 0.6 em).
 * Interactive: tap and drag seek; TalkBack uses `setProgress`. [semanticsText] is the spoken value, e.g. "Position, 1:23 of 3:45".
 */
@Composable
fun TuiProgress(
    fraction: Float,
    semanticsText: String,
    modifier: Modifier = Modifier,
    interactive: Boolean = false,
    onSeek: ((Float) -> Unit)? = null,
    onSeekFinished: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.pyusic
    val style = MaterialTheme.pyusicText.body
    val f = fraction.coerceIn(0f, 1f)
    val seek by rememberUpdatedState(onSeek)
    val finished by rememberUpdatedState(onSeekFinished)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (interactive) Dimens.SeekTouchHeight else 0.dp)
            .semantics {
                contentDescription = semanticsText
                progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f)
                if (interactive) setProgress { v -> seek?.invoke(v.coerceIn(0f, 1f)); finished?.invoke(); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val charPx = with(LocalDensity.current) { style.fontSize.toPx() * 0.6f }
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val cols = (widthPx / charPx).toInt().coerceAtLeast(3)
        val filled = Math.round(f * (cols - 1))
        val classic = com.pyusic.app.ui.theme.isClassicStyle()
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.accent)) { append(Glyphs.BAR_FILL.repeat(filled)) }
            withStyle(SpanStyle(color = colors.accent)) { append(Glyphs.BAR_KNOB) }
            withStyle(SpanStyle(color = colors.outline)) { append(Glyphs.BAR_EMPTY.repeat(cols - 1 - filled)) }
        }
        val gesture = if (interactive) {
            Modifier
                .pointerInput(cols) {
                    detectTapGestures { o -> seek?.invoke((o.x / size.width).coerceIn(0f, 1f)); finished?.invoke() }
                }
                .pointerInput(cols) {
                    detectHorizontalDragGestures(
                        onDragEnd = { finished?.invoke() },
                        onDragCancel = { finished?.invoke() },
                    ) { change, _ -> seek?.invoke((change.position.x / size.width).coerceIn(0f, 1f)) }
                }
        } else Modifier
        if (classic) {
            // classic: thick rounded track with a round knob
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(if (interactive) 28.dp else 6.dp).then(gesture).clearAndSetSemantics { }) {
                val th = if (interactive) 6.dp.toPx() else 4.dp.toPx()
                val knob = if (interactive) 8.dp.toPx() else 0f
                val x0 = knob; val w = size.width - 2 * knob
                val cy = size.height / 2
                drawRoundRect(colors.frame, androidx.compose.ui.geometry.Offset(x0 - knob, cy - th / 2), androidx.compose.ui.geometry.Size(w + 2 * knob, th), androidx.compose.ui.geometry.CornerRadius(th / 2))
                drawRoundRect(colors.accent, androidx.compose.ui.geometry.Offset(x0 - knob, cy - th / 2), androidx.compose.ui.geometry.Size(w * f + knob, th), androidx.compose.ui.geometry.CornerRadius(th / 2))
                if (interactive) drawCircle(colors.accent, knob, androidx.compose.ui.geometry.Offset(x0 + w * f, cy))
            }
        } else Text(text, style = style, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth().then(gesture).clearAndSetSemantics { })
    }
}
