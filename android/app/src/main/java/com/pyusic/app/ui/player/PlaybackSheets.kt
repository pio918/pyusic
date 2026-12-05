package com.pyusic.app.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicText

/** "Riproduzione" sheet: stream quality and entry to the sleep timer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSettingsSheet(
    streamMode: String,
    onStreamMode: (String) -> Unit,
    sleepLeftMin: Int,
    onOpenTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(bottom = Dimens.Space24).navigationBarsPadding()) {
            Text(stringResource(R.string.player_playback), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
            Text(stringResource(R.string.player_stream_quality), style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
            listOf(
                Triple("auto", stringResource(R.string.player_stream_auto), stringResource(R.string.player_stream_auto_desc)),
                Triple("opus", stringResource(R.string.player_stream_opus), stringResource(R.string.player_stream_opus_desc)),
                Triple("hls", stringResource(R.string.player_stream_hls), stringResource(R.string.player_stream_hls_desc)),
            ).forEach { (mode, label, desc) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .semantics(mergeDescendants = true) {}
                        .clickable(role = Role.RadioButton) { onStreamMode(mode) }
                        .padding(horizontal = Dimens.ScreenMargin),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = streamMode == mode, onClick = null)
                    Spacer(Modifier.width(Dimens.Space16))
                    Column { Text(label, style = MaterialTheme.typography.bodyLarge); Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = Dimens.Space8), color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onOpenTimer).padding(horizontal = Dimens.ScreenMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Bedtime, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(Dimens.Space16))
                Column {
                    Text(stringResource(R.string.player_sleep_timer), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (sleepLeftMin > 0) stringResource(R.string.player_sleep_active, sleepLeftMin) else stringResource(R.string.player_off),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(sleepLeftMin: Int, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(bottom = Dimens.Space24).navigationBarsPadding()) {
            Text(stringResource(R.string.player_sleep_timer), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
            if (sleepLeftMin > 0) Text(stringResource(R.string.player_sleep_active_left, sleepLeftMin), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = Dimens.ScreenMargin))
            listOf(15, 30, 45, 60).forEach { m ->
                Text(
                    stringResource(R.string.player_minutes, m), style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onSet(m); onDismiss() }.padding(horizontal = Dimens.ScreenMargin).wrapContentHeight(Alignment.CenterVertically),
                )
            }
            Text(
                stringResource(R.string.player_cancel_timer), style = MaterialTheme.typography.bodyLarge,
                color = if (sleepLeftMin > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = sleepLeftMin > 0) { onSet(0); onDismiss() }.padding(horizontal = Dimens.ScreenMargin).wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}
