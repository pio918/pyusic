package com.pyusic.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.playback.PlayerController
import com.pyusic.app.playback.PlayerState
import com.pyusic.app.ui.components.CoverImage
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicText
import kotlin.math.abs

/** Persistent mini player (64dp). Swipe up opens the player, swipe left/right = next/previous. */
@Composable
fun MiniPlayer(state: PlayerState, player: PlayerController, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val track = state.current ?: return
    val duration = state.durationMs.takeIf { it > 0 } ?: (track.durationSec * 1000L)
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val swipeThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    val openPlayer = stringResource(R.string.player_open_player)
    val nextTrack = stringResource(R.string.player_next_track)
    val previousTrack = stringResource(R.string.player_previous_track)
    Surface(
        modifier.padding(horizontal = Dimens.Space8, vertical = Dimens.Space4).fillMaxWidth().height(Dimens.MiniPlayerHeight),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box {
            Row(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        var dx = 0f; var dy = 0f
                        detectDragGestures(
                            onDragStart = { dx = 0f; dy = 0f },
                            onDrag = { c, d -> c.consume(); dx += d.x; dy += d.y },
                            onDragEnd = {
                                when {
                                    dy < -swipeThreshold && abs(dy) > abs(dx) -> onOpen()
                                    dx > swipeThreshold && abs(dx) > abs(dy) -> player.previous()
                                    dx < -swipeThreshold && abs(dx) > abs(dy) -> player.next()
                                }
                            },
                        )
                    }
                    .clickable(onClickLabel = openPlayer, onClick = onOpen)
                    .semantics { customActions = listOf(
                        CustomAccessibilityAction(nextTrack) { player.next(); true },
                        CustomAccessibilityAction(previousTrack) { player.previous(); true },
                    ) }
                    .padding(start = Dimens.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(track, Dimens.MiniCover, MaterialTheme.shapes.extraSmall)
                Spacer(Modifier.width(Dimens.Space12))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.pyusicText.miniTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.channel, style = MaterialTheme.pyusicText.miniSubtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = player::previous, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.SkipPrevious, previousTrack) }
                PlayPauseButton(state, player::toggle, Modifier.size(Dimens.MinTouch))
                IconButton(onClick = player::next, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.SkipNext, nextTrack) }
            }
            Box(Modifier.align(Alignment.TopStart).fillMaxWidth().height(Dimens.MiniProgressHeight).background(MaterialTheme.colorScheme.surfaceVariant)) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

/** Play/pause icon button, replaced by a 24dp spinner while loading (same 48dp box). */
@Composable
fun PlayPauseButton(state: PlayerState, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.player_loading)
    IconButton(onClick = onToggle, modifier) {
        if (state.loading) CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = loading }, strokeWidth = 2.dp)
        else Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.isPlaying) stringResource(R.string.player_pause) else stringResource(R.string.player_play))
    }
}
