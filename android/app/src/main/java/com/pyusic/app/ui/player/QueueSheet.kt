package com.pyusic.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.playback.PlayerController
import com.pyusic.app.playback.PlayerState
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.*
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize

/**
 * Queue: previous tracks, the current one and "up next". Swipe or ⋮ to remove / move; tap to jump.
 * Deviation from the spec: a panel drawn in the player's own window instead of a ModalBottomSheet (a separate
 * dialog window hides the Undo snackbar and swallows its taps).
 */
@Composable
fun QueuePanel(visible: Boolean, state: PlayerState, player: PlayerController, actions: TrackActions, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val reduce = rememberReduceMotion()
    androidx.activity.compose.BackHandler(visible, onDismiss)
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)).clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                onClickLabel = stringResource(R.string.player_close_queue), onClick = onDismiss,
            ))
        }
        AnimatedVisibility(
            visible, Modifier.align(Alignment.BottomCenter),
            enter = if (reduce) fadeIn(tween(200)) else slideInVertically(tween(300)) { it },
            exit = if (reduce) fadeOut(tween(200)) else slideOutVertically(tween(250)) { it },
        ) {
            Surface(
                Modifier.fillMaxWidth().fillMaxHeight(0.75f),
                shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = Dimens.Space12).size(32.dp, 4.dp)
                        .background(MaterialTheme.colorScheme.outline, CircleShape))
                    Row(Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            pluralStringResource(R.plurals.player_queue_count, state.queue.size, state.queue.size),
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.player_close_queue)) }
                    }
                    if (state.queue.isEmpty()) {
                        StatusView(StatusKind.Empty, stringResource(R.string.player_queue_empty))
                    } else {
                        // swipe state is saved per key: bump the generation after a removal so an Undo re-insert starts clean
                        var generation by remember { mutableIntStateOf(0) }
                        val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.index.coerceAtLeast(0))
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Dimens.Space32)) {
                            itemsIndexed(state.queue, key = { i, t -> "${t.id}#$i#$generation" }) { i, t ->
                                val label = when {
                                    i == 0 && i < state.index -> stringResource(R.string.player_label_played)
                                    i == state.index -> stringResource(R.string.player_label_now)
                                    i == state.index + 1 -> stringResource(R.string.player_label_next)
                                    else -> null
                                }
                                if (label != null) Text(label, style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
                                QueueRow(t, i, state, player, actions) { generation++ }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueRow(t: Track, i: Int, state: PlayerState, player: PlayerController, actions: TrackActions, onRemoved: () -> Unit) {
    val isCurrent = i == state.index
    var menu by remember { mutableStateOf(false) }
    val playingColor = MaterialTheme.pyusic.playing
    val removedMsg = stringResource(R.string.player_removed_from_queue)
    val undoLabel = stringResource(R.string.player_undo)
    val swipe = rememberSwipeToDismissBoxState()
    var removed by remember { mutableStateOf(false) }    // the swipe must remove exactly once
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled && !removed) {
            removed = true
            player.removeFromQueue(i)
            onRemoved()
            val size = state.queue.size
            actions.notify(removedMsg, undoLabel) {
                player.enqueue(t, false)
                if (i < size - 1) player.moveInQueue(size - 1, i)
            }
        }
    }
    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = !isCurrent, enableDismissFromEndToStart = !isCurrent,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = Dimens.Space24)) {
                Icon(Icons.Filled.Delete, null, Modifier.align(if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd), tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.QueueRowHeight)
                .background(if (isCurrent) MaterialTheme.pyusic.playingContainer else MaterialTheme.colorScheme.surface)
                .drawBehind { if (isCurrent) drawRect(playingColor, size = Size(3.dp.toPx(), size.height)) }
                .clickable(onClickLabel = stringResource(R.string.player_play_from_here)) { player.skipTo(i) }
                .padding(start = Dimens.ScreenMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(t, Dimens.QueueCover, MaterialTheme.shapes.extraSmall, dimmed = t.dead)
            Spacer(Modifier.width(Dimens.Space12))
            Column(Modifier.weight(1f).padding(vertical = Dimens.Space8)) {
                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when { t.dead -> MaterialTheme.pyusic.dead; isCurrent -> playingColor; else -> MaterialTheme.colorScheme.onSurface })
                Text(t.subtitle(), style = MaterialTheme.pyusicText.trackSubtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (isCurrent) Text(if (state.isPlaying) com.pyusic.app.ui.tui.Glyphs.PLAY else com.pyusic.app.ui.tui.Glyphs.PAUSE, color = playingColor)
            if (t.dead) Icon(Icons.Filled.Cancel, stringResource(R.string.player_unavailable), Modifier.size(24.dp), tint = MaterialTheme.pyusic.dead)
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(Dimens.MinTouch)) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.player_track_actions, t.title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isCurrent) stringResource(R.string.player_skip) else stringResource(R.string.player_play)) },
                        leadingIcon = { Icon(if (isCurrent) Icons.Filled.SkipNext else Icons.Filled.PlayArrow, null) },
                        onClick = { menu = false; if (isCurrent) player.next() else player.skipTo(i) })
                    if (i > 0) DropdownMenuItem(text = { Text(stringResource(R.string.player_move_up)) }, leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, null) }, onClick = { menu = false; player.moveInQueue(i, i - 1) })
                    if (i < state.queue.lastIndex) DropdownMenuItem(text = { Text(stringResource(R.string.player_move_down)) }, leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, null) }, onClick = { menu = false; player.moveInQueue(i, i + 1) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.player_remove)) }, leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; player.removeFromQueue(i) })
                }
            }
        }
    }
}
