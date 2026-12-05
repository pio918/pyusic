package com.pyusic.app.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiTextField

private const val MAX_TIMER_MIN = 600
private val TIMER_PRESETS = listOf(15, 30, 45, 60)

/** Stream mode sheet: `(•) Auto  ( ) Opus  ( ) HLS`, each with a one-line description. Place it last in the root Box. */
@Composable
fun StreamModeSheet(visible: Boolean, streamMode: String, onStreamMode: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.pyusic
    PyusicSheet(visible, onDismiss, stringResource(R.string.sb_stream_title)) {
        listOf(
            Triple("auto", R.string.player_stream_auto, R.string.player_stream_auto_desc),
            Triple("opus", R.string.player_stream_opus, R.string.player_stream_opus_desc),
            Triple("hls", R.string.player_stream_hls, R.string.player_stream_hls_desc),
        ).forEach { (mode, label, desc) ->
            val on = streamMode == mode
            Row(
                Modifier.fillMaxWidth().heightIn(min = Dimens.TrackRowHeight)
                    .semantics(mergeDescendants = true) { selected = on }
                    .clickable(role = Role.RadioButton) { onStreamMode(mode); onDismiss() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (on) Glyphs.RADIO_ON else Glyphs.RADIO_OFF, style = MaterialTheme.pyusicText.body,
                    color = if (on) colors.accent else colors.dim, modifier = Modifier.clearAndSetSemantics { },
                )
                Spacer(Modifier.width(Dimens.Space12))
                Column(Modifier.padding(vertical = Dimens.Space8)) {
                    Text(stringResource(label), style = MaterialTheme.pyusicText.rowTitle)
                    Text(stringResource(desc), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                }
            }
        }
    }
}

/**
 * Sleep timer sheet: presets, a custom number of minutes and "Cancel timer". "End of track" is out of scope for now.
 * Place it last in the root Box.
 */
@Composable
fun TimerSheet(visible: Boolean, sleepLeftMin: Int, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.pyusic
    var custom by remember(visible) { mutableStateOf("") }
    var invalid by remember(visible) { mutableStateOf(false) }
    val apply = {
        val m = custom.trim().toIntOrNull()
        if (m == null || m !in 1..MAX_TIMER_MIN) invalid = true else { onSet(m); onDismiss() }
    }
    PyusicSheet(visible, onDismiss, stringResource(R.string.player_sleep_timer)) {
        if (sleepLeftMin > 0) {
            Text(
                stringResource(R.string.player_sleep_active_left, sleepLeftMin), style = MaterialTheme.pyusicText.body,
                color = colors.accent, modifier = Modifier.padding(vertical = Dimens.Space8),
            )
        }
        TIMER_PRESETS.forEach { m -> TimerRow(stringResource(R.string.player_minutes, m), true) { onSet(m); onDismiss() } }
        Text(
            stringResource(R.string.sb_timer_custom), style = MaterialTheme.pyusicText.label, color = colors.dim,
            modifier = Modifier.padding(top = Dimens.Space8, bottom = Dimens.Space4),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space8), verticalAlignment = Alignment.Top) {
            TuiTextField(
                custom, { custom = it.filter(Char::isDigit).take(3); invalid = false }, Modifier.weight(1f),
                error = if (invalid) stringResource(R.string.sb_timer_invalid) else null,
                imeAction = ImeAction.Done, onImeAction = apply, keyboardType = KeyboardType.Number,
            )
            TuiButton(stringResource(R.string.sb_timer_set), apply, primary = true, enabled = custom.isNotEmpty())
        }
        Spacer(Modifier.height(Dimens.Space4))
        TimerRow(stringResource(R.string.player_cancel_timer), sleepLeftMin > 0) { onSet(0); onDismiss() }
    }
}

@Composable
private fun TimerRow(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.pyusic
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(Glyphs.OPEN, style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.clearAndSetSemantics { })
        Spacer(Modifier.width(Dimens.Space12))
        Text(label, style = MaterialTheme.pyusicText.body, color = if (enabled) MaterialTheme.colorScheme.onBackground else colors.frame)
    }
}

/**
 * Old entry points (still used by the Library screen until it is rewritten). They draw their own sheet over the area of
 * the caller, so they are only correct when the caller fills the window; prefer [StreamModeSheet] / [TimerSheet].
 */
@Composable
fun PlaybackSettingsSheet(
    streamMode: String,
    onStreamMode: (String) -> Unit,
    sleepLeftMin: Int,
    onOpenTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) { StreamModeSheet(true, streamMode, onStreamMode, onDismiss) }
}

@Composable
fun SleepTimerSheet(sleepLeftMin: Int, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize()) { TimerSheet(true, sleepLeftMin, onSet, onDismiss) }
}
