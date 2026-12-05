package com.pyusic.app.ui.player

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.playback.PlayerController
import com.pyusic.app.playback.PlayerState
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.*
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.PyusicRect
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiGlyphButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ARROW_UP = "↑"
private const val ARROW_DOWN = "↓"

/** A queue entry with a key that stays the same while it is moved (id + n-th occurrence of that id). */
private data class QItem(val key: String, val track: Track)

private fun keyed(queue: List<Track>): List<QItem> {
    val seen = HashMap<String, Int>()
    return queue.map { t -> QItem("${t.id}#${seen.merge(t.id, 1, Int::plus)}", t) }
}

/** Drag in progress: the item with [key] is carried from index [from]; [to] is where it would land. */
private class DragState {
    var key by mutableStateOf<String?>(null)
    var from by mutableIntStateOf(0)
    var to by mutableIntStateOf(0)
    var startOffset by mutableIntStateOf(0)     // viewport offset of the item when the drag began
    var accum by mutableFloatStateOf(0f)        // finger movement since then
}

/**
 * Queue as an in-window sheet (the Undo snackbar stays visible and tappable). The current track is highlighted; the others are
 * reordered by dragging the `∷` handle (own implementation on LazyColumn) or with "Move up/Move down" in the row menu (also
 * TalkBack custom actions); swipe or the menu removes with Undo; tap jumps to the track.
 */
@Composable
fun QueueSheet(visible: Boolean, state: PlayerState, player: PlayerController, actions: TrackActions, onDismiss: () -> Unit) {
    PyusicSheet(
        visible, onDismiss,
        pluralStringResource(R.plurals.player_queue_count, state.queue.size, state.queue.size),
        scrollable = false,
    ) {
        if (state.queue.isEmpty()) StatusView(StatusKind.Empty, stringResource(R.string.player_queue_empty))
        else Column(Modifier.fillMaxWidth()) {
            QueueTools(state, player, actions)
            Box(Modifier.weight(1f, fill = false)) { QueueList(state, player, actions) }
        }
    }
}

/** "Clear queue" (keeps the playing track) and "Save as playlist" (asks for a name, then makes a local playlist of the queue). */
@Composable
private fun QueueTools(state: PlayerState, player: PlayerController, actions: TrackActions) {
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val defaultName = stringResource(R.string.queue_default_name, android.text.format.DateFormat.getMediumDateFormat(androidx.compose.ui.platform.LocalContext.current).format(java.util.Date()))
    val cleared = stringResource(R.string.queue_cleared)
    fun save() {
        val n = name.trim().ifEmpty { defaultName }
        scope.launch {
            val repo = com.pyusic.app.AppGraph.repository
            val idx = repo.createPlaylist(n).getOrNull()
            if (idx == null) { error = true; return@launch }
            repo.addToPlaylist(idx, state.queue)
            naming = false; error = false
            actions.notify(com.pyusic.app.AppGraph.string(R.string.queue_saved, n))
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.Space16, vertical = Dimens.Space8), verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
        if (naming) {
            com.pyusic.app.ui.tui.TuiTextField(
                name, { name = it; error = false }, Modifier.fillMaxWidth(), placeholder = defaultName,
                error = if (error) stringResource(R.string.lib_name_error) else null, onImeAction = ::save,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                com.pyusic.app.ui.tui.TuiButton(stringResource(R.string.queue_save), ::save, primary = true)
                com.pyusic.app.ui.tui.TuiButton(stringResource(R.string.set_cancel), { naming = false; error = false })
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
            com.pyusic.app.ui.tui.TuiButton(stringResource(R.string.queue_save_as), { name = ""; naming = true })
            if (state.queue.size > 1) com.pyusic.app.ui.tui.TuiButton(stringResource(R.string.queue_clear), { player.clearUpcoming(); actions.notify(cleared) })
        }
    }
}

@Composable
private fun QueueList(state: PlayerState, player: PlayerController, actions: TrackActions) {
    val reduce = rememberReduceMotion()
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
    val items = remember(state.queue) { keyed(state.queue) }
    val drag = remember { DragState() }
    // After a drop the list keeps the new order until the controller reports it (no flash of the old order)
    var settled by remember { mutableStateOf<List<QItem>?>(null) }
    LaunchedEffect(state.queue) { settled = null }
    LaunchedEffect(settled) { if (settled != null) { delay(1500); settled = null } }
    val dragKey = drag.key
    val display = when {
        dragKey != null && drag.from in items.indices -> items.toMutableList().apply { add(drag.to.coerceIn(0, lastIndex), removeAt(drag.from)) }
        settled != null -> settled!!
        else -> items
    }
    val currentKey = items.getOrNull(state.index)?.key

    fun retarget() {
        val k = drag.key ?: return
        val infos = listState.layoutInfo.visibleItemsInfo
        val me = infos.firstOrNull { it.key == k } ?: return
        val center = drag.startOffset + drag.accum + me.size / 2f
        val hit = infos.firstOrNull { it.key != k && center >= it.offset && center < it.offset + it.size } ?: return
        if (hit.index != drag.to) drag.to = hit.index
    }

    fun finish() {
        if (drag.key == null) return
        if (drag.from != drag.to) {
            settled = display
            player.moveInQueue(drag.from, drag.to)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        drag.key = null
        drag.accum = 0f
    }

    // auto-scroll near the top/bottom edge while dragging
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(dragKey) {
        if (dragKey == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val me = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == dragKey } ?: continue
            val center = drag.startOffset + drag.accum + me.size / 2f
            val viewport = (listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset).toFloat()
            when {
                center < edge -> listState.scrollBy(-14f)
                center > viewport - edge -> listState.scrollBy(14f)
            }
            retarget()
        }
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
        itemsIndexed(display, key = { _, it -> it.key }) { i, item ->
            val isDragged = item.key == dragKey
            QueueRow(
                item = item, index = i, lastIndex = display.lastIndex, isCurrent = item.key == currentKey,
                isPlaying = state.isPlaying, dragged = isDragged, player = player, actions = actions,
                modifier = Modifier
                    .then(if (!reduce && !isDragged) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(100)) else Modifier)
                    .graphicsLayer {
                        if (isDragged) {
                            val natural = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == item.key }?.offset
                            translationY = if (natural != null) drag.startOffset + drag.accum - natural else 0f
                        }
                    },
                handleModifier = Modifier.pointerInput(item.key) {
                    detectDragGestures(
                        onDragStart = {
                            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == item.key } ?: return@detectDragGestures
                            drag.from = info.index; drag.to = info.index; drag.startOffset = info.offset; drag.accum = 0f
                            drag.key = item.key
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragEnd = { finish() },
                        onDragCancel = { finish() },
                    ) { change, amount ->
                        change.consume()
                        drag.accum += amount.y
                        retarget()
                    }
                },
                onMove = { from, to -> player.moveInQueue(from, to) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueRow(
    item: QItem,
    index: Int,
    lastIndex: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    dragged: Boolean,
    player: PlayerController,
    actions: TrackActions,
    modifier: Modifier,
    handleModifier: Modifier,
    onMove: (Int, Int) -> Unit,
) {
    val t = item.track
    val colors = MaterialTheme.pyusic
    var menu by remember { mutableStateOf(false) }
    val removedMsg = stringResource(R.string.sb_removed, t.title)
    val undoLabel = stringResource(R.string.player_undo)
    var removed by remember(item.key) { mutableStateOf(false) }
    val remove = {
        if (!removed && !isCurrent) {
            removed = true
            val size = lastIndex + 1
            player.removeFromQueue(index)
            actions.notify(removedMsg, undoLabel) {
                player.enqueue(t, false)
                if (index < size - 1) player.moveInQueue(size - 1, index)
            }
        }
    }
    val moveUp = stringResource(R.string.player_move_up)
    val moveDown = stringResource(R.string.player_move_down)
    val removeLabel = stringResource(R.string.player_remove)
    val a11yMoves = buildList {
        if (index > 0) add(CustomAccessibilityAction(moveUp) { onMove(index, index - 1); true })
        if (index < lastIndex) add(CustomAccessibilityAction(moveDown) { onMove(index, index + 1); true })
    }
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { v -> if (v != SwipeToDismissBoxValue.Settled) remove(); false })
    val stateText = when {
        isCurrent && isPlaying -> stringResource(R.string.cd_now_playing)
        isCurrent -> stringResource(R.string.cd_now_paused)
        t.dead -> stringResource(R.string.cd_dead)
        else -> ""
    }
    val bg = if (isCurrent || dragged) colors.selection else MaterialTheme.colorScheme.background
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        enableDismissFromStartToEnd = !isCurrent && !dragged, enableDismissFromEndToStart = !isCurrent && !dragged,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(colors.panel).padding(horizontal = Dimens.Space24), contentAlignment = Alignment.CenterEnd) {
                Text(Glyphs.CLEAR, style = MaterialTheme.pyusicText.glyphMid, color = colors.error, modifier = Modifier.clearAndSetSemantics { })
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.QueueRowHeight).background(bg, PyusicRect)
                .let { if (dragged) it.border(Dimens.Border, colors.accent, PyusicRect) else it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isCurrent) {
                Box(Modifier.width(Dimens.DragHandleWidth).heightIn(min = Dimens.QueueRowHeight).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                    Text(Glyphs.CURRENT_BAR + if (isPlaying) Glyphs.PLAY else Glyphs.PAUSE, style = MaterialTheme.pyusicText.body, color = colors.accent, maxLines = 1, softWrap = false)
                }
            } else {
                val dragDesc = stringResource(R.string.cd_drag)
                Box(
                    Modifier.width(Dimens.DragHandleWidth).heightIn(min = Dimens.QueueRowHeight).then(handleModifier)
                        .semantics { contentDescription = dragDesc; customActions = a11yMoves },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(Glyphs.DRAG, style = MaterialTheme.pyusicText.glyphMid, color = colors.dim, modifier = Modifier.clearAndSetSemantics { })
                }
            }
            val rowDesc = stringResource(R.string.sb_queue_row_cd, t.title, t.subtitle())
            Column(
                Modifier.weight(1f).heightIn(min = Dimens.QueueRowHeight)
                    .clickable(onClickLabel = stringResource(R.string.player_play_from_here)) { if (!isCurrent) player.skipTo(index) }
                    .semantics { contentDescription = rowDesc; stateDescription = stateText; customActions = a11yMoves + CustomAccessibilityAction(removeLabel) { remove(); true } }
                    .padding(vertical = Dimens.Space8),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    (if (t.dead) Glyphs.DEAD + " " else "") + t.title,
                    style = MaterialTheme.pyusicText.rowTitle.let { if (isCurrent) it.copy(fontWeight = FontWeight.Bold) else it },
                    color = when { t.dead -> colors.dead; isCurrent -> colors.accent; else -> MaterialTheme.colorScheme.onBackground },
                    textDecoration = if (t.dead) TextDecoration.LineThrough else null,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics { },
                )
                Text(t.subtitle(), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { })
            }
            Box {
                TuiGlyphButton(Glyphs.MENU, stringResource(R.string.player_track_actions, t.title), onClick = { menu = true })
                PyusicMenu(
                    menu, { menu = false },
                    buildList {
                        add(
                            if (isCurrent) MenuItem(stringResource(R.string.player_skip), { player.next() }, glyph = Glyphs.NEXT)
                            else MenuItem(stringResource(R.string.player_play), { player.skipTo(index) }, glyph = Glyphs.PLAY),
                        )
                        if (index > 0) add(MenuItem(stringResource(R.string.sb_move_top), { onMove(index, 0) }, glyph = ARROW_UP))
                        if (index > 0) add(MenuItem(moveUp, { onMove(index, index - 1) }, glyph = ARROW_UP))
                        if (index < lastIndex) add(MenuItem(moveDown, { onMove(index, index + 1) }, glyph = ARROW_DOWN))
                        if (!isCurrent) add(MenuItem(removeLabel, { remove() }, glyph = Glyphs.CLEAR))
                    },
                )
            }
        }
    }
}
