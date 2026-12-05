package com.pyusic.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.rememberTuiIndication

/** Reads favorite and download state of [track] from [actions] (observable, so every list updates at once). */
@Composable
fun rememberRowState(track: Track, actions: TrackActions, isCurrent: Boolean = false, isPlaying: Boolean = false): RowState {
    val favs by actions.favOverrides.collectAsState()
    val dls by actions.downloadStates.collectAsState()
    return RowState(
        isCurrent = isCurrent, isPlaying = isPlaying, isDead = track.dead,
        isFavorite = track.isFav(favs),
        download = if (track.dead) DownloadState.None else downloadStateOf(dls[track.id]),
    )
}

/**
 * Standard track row (design 7.13): state column (rank `12` / `▶` `‖` / `✗` / `[x]`), cover 40 dp, title and
 * `channel · m:ss · state glyph`, favorite `◆`/`◇` and menu `⋮`. Everything is derived from [actions]; the caller only says
 * which track is current. Pressed = `selection` fill; the current row has the `▌` bar.
 *
 * - [onClick]: tap (usually `actions.play(list, index)`; for a dead track show a notice instead).
 * - [selected]: null = not selecting; true/false = the row shows `[x]`/`[ ]` in the state column and swipes are off.
 * - [onLongClick]: null = opens the menu (with haptic); otherwise runs it (e.g. enter selection mode).
 * - [trailing]: extra slot before `⋮` (the queue puts its drag handle `∷` here). [showFavorite]/[showMenu] hide the buttons.
 * - [context]: which menu items appear (see [TrackMenu]); [menuExtras] adds screen-specific items (Remove, Move...).
 * - Swipe right = Play next, swipe left = favorite: shortcuts only; the same actions exist in `⋮` and as TalkBack customActions.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TrackRow(
    track: Track,
    actions: TrackActions,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    context: TrackMenuContext = TrackMenuContext.Playlist,
    menuExtras: List<MenuItem> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
    showFavorite: Boolean = true,
    showMenu: Boolean = true,
) {
    val state = rememberRowState(track, actions, isCurrent, isPlaying)
    LaunchedEffect(track.id) { actions.watchDownloads(listOf(track.id)) }
    var menu by remember { mutableStateOf(false) }
    val swipeOn = selected == null
    val dead = state.isDead
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        when (swipe.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> if (!dead) actions.playNext(track)
            SwipeToDismissBoxValue.EndToStart -> if (!dead || state.isFavorite) actions.toggleFav(track)
            else -> {}
        }
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) swipe.snapTo(SwipeToDismissBoxValue.Settled)
    }
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        enableDismissFromStartToEnd = swipeOn && !dead,
        enableDismissFromEndToStart = swipeOn && (!dead || state.isFavorite),
        backgroundContent = {
            val toNext = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Row(
                Modifier.fillMaxSize().background(MaterialTheme.pyusic.panel).padding(horizontal = Dimens.Space24),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (toNext) Arrangement.Start else Arrangement.End,
            ) {
                Text(
                    if (toNext) Glyphs.SWIPE_NEXT else if (state.isFavorite) Glyphs.FAV_OFF else Glyphs.FAV_ON,
                    style = MaterialTheme.pyusicText.glyphMid,
                    color = if (toNext) MaterialTheme.pyusic.accent else MaterialTheme.pyusic.favorite,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        },
    ) {
        val haptic = LocalHapticFeedback.current
        TrackRowContent(
            track = track, state = state, onClick = onClick, rank = rank, selected = selected,
            onLongClick = onLongClick ?: if (showMenu && (!dead || state.isFavorite)) {
                { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }
            } else null,
            onToggleFav = { actions.toggleFav(track) },
            onMenu = { menu = true },
            actions = actions,
            trailing = trailing, showFavorite = showFavorite, showMenu = showMenu,
            menuContent = { TrackMenu(track, menu, { menu = false }, actions, onClick, context = context, extras = menuExtras) },
        )
    }
}

/**
 * Stateless version of [TrackRow] (no swipe, no actions lookup): the caller supplies [state] and the callbacks.
 * Used by [TrackRow] and by the debug gallery. [actions] only feeds the TalkBack custom actions (null = none).
 * [menuContent] is composed inside the Box that holds the `⋮` button, so a DropdownMenu anchors to it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRowContent(
    track: Track,
    state: RowState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    onToggleFav: () -> Unit = {},
    onMenu: () -> Unit = {},
    actions: TrackActions? = null,
    trailing: (@Composable () -> Unit)? = null,
    showFavorite: Boolean = true,
    showMenu: Boolean = true,
    menuContent: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.pyusic
    val dead = state.isDead
    val current = state.isCurrent
    val isSelected = selected == true
    val highlighted = current || isSelected
    val titleColor = when { dead -> colors.dead; current -> colors.accent; else -> MaterialTheme.colorScheme.onBackground }
    val hasMenu = showMenu && (!dead || state.isFavorite)

    // strings used in non-composable lambdas (semantics) are resolved here
    val unavailable = stringResource(R.string.common_unavailable)
    val sNowPlaying = stringResource(R.string.cd_now_playing)
    val sNowPaused = stringResource(R.string.cd_now_paused)
    val sDownloaded = stringResource(R.string.cd_downloaded)
    val sQueued = stringResource(R.string.cd_queued)
    val sDownloading = stringResource(R.string.track_state_downloading)
    val sError = stringResource(R.string.cd_error)
    val sSelected = stringResource(R.string.track_state_selected)
    val sNotSelected = stringResource(R.string.track_state_not_selected)
    val lPlayNext = stringResource(R.string.track_play_next)
    val lQueue = stringResource(R.string.track_add_to_queue)
    val lPlaylist = stringResource(R.string.track_add_to_playlist)
    val lDownload = stringResource(R.string.track_download)
    val lRemoveDl = stringResource(R.string.track_remove_download)
    val lRadio = stringResource(R.string.track_start_radio)
    val lFav = stringResource(if (state.isFavorite) R.string.track_remove_favorite else R.string.track_add_favorite)
    val stateText = buildList {
        if (dead) add(unavailable)
        if (current) add(if (state.isPlaying) sNowPlaying else sNowPaused)
        when (state.download) {
            DownloadState.Done -> add(sDownloaded)
            DownloadState.Downloading -> add(sDownloading)
            DownloadState.Queued -> add(sQueued)
            DownloadState.Error -> add(sError)
            DownloadState.None -> {}
        }
        if (selected != null) add(if (isSelected) sSelected else sNotSelected)
    }.joinToString(", ")

    val sub = buildAnnotatedString {
        val parts = mutableListOf<String>()
        if (dead) parts += unavailable else if (track.channel.isNotBlank()) parts += track.channel
        if (track.durationSec > 0) parts += formatTime(track.durationSec.toLong())
        append(parts.joinToString(" ${Glyphs.SEPARATOR} "))
        val (glyph, color) = when (state.download) {
            DownloadState.Done -> Glyphs.DOWNLOADED to colors.downloaded
            DownloadState.Downloading -> Glyphs.DOWNLOADING to colors.downloading
            DownloadState.Queued -> Glyphs.QUEUED to colors.queued
            DownloadState.Error -> Glyphs.ERROR to colors.error
            DownloadState.None -> null to colors.dim
        }
        if (glyph != null) {
            if (parts.isNotEmpty()) append(" ${Glyphs.SEPARATOR} ")
            withStyle(SpanStyle(color = color)) { append(glyph) }
        }
    }

    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.TrackRowHeight)
            .background(if (highlighted) colors.selection else MaterialTheme.colorScheme.background)
            .drawBehind { if (highlighted) drawRect(colors.accent, size = Size(3.dp.toPx(), size.height)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = Dimens.TrackRowHeight)
                .combinedClickable(
                    indication = rememberTuiIndication(), interactionSource = null,
                    onClick = onClick, onLongClick = onLongClick,
                )
                .semantics(mergeDescendants = true) {
                    if (stateText.isNotEmpty()) stateDescription = stateText
                    if (actions != null) {
                        val acts = mutableListOf<CustomAccessibilityAction>()
                        if (!dead) {
                            acts += CustomAccessibilityAction(lPlayNext) { actions.playNext(track); true }
                            acts += CustomAccessibilityAction(lQueue) { actions.enqueue(track); true }
                            acts += CustomAccessibilityAction(lPlaylist) { actions.addToPlaylist(track); true }
                            acts += when (state.download) {
                                DownloadState.Done, DownloadState.Error -> CustomAccessibilityAction(lRemoveDl) { actions.removeDownload(track); true }
                                DownloadState.None -> CustomAccessibilityAction(lDownload) { actions.download(track); true }
                                else -> null
                            }.let { listOfNotNull(it) }
                            acts += CustomAccessibilityAction(lRadio) { actions.radio(track); true }
                        }
                        if (!dead || state.isFavorite) acts += CustomAccessibilityAction(lFav) { actions.toggleFav(track); true }
                        customActions = acts
                    }
                }
                .padding(start = Dimens.ScreenMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // state column
            val (colGlyph, colColor) = when {
                selected != null -> (if (isSelected) Glyphs.CHECKBOX_ON else Glyphs.CHECKBOX_OFF) to (if (isSelected) colors.accent else colors.dim)
                dead -> Glyphs.DEAD to colors.dead
                current -> (if (state.isPlaying) Glyphs.PLAY else Glyphs.PAUSE) to colors.accent
                rank != null -> rank.toString() to colors.dim
                else -> "" to colors.dim
            }
            Text(
                colGlyph, style = MaterialTheme.pyusicText.rowSub, color = colColor, maxLines = 1, softWrap = false,
                modifier = Modifier.width(28.dp).clearAndSetSemantics { },
            )
            CoverImage(track, Dimens.TrackCover, dimmed = dead)
            Spacer(Modifier.width(Dimens.Space12))
            Column(Modifier.weight(1f).padding(vertical = Dimens.Space8)) {
                Text(
                    track.title,
                    style = MaterialTheme.pyusicText.rowTitle.copy(
                        fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
                        textDecoration = if (dead) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.pyusicText.rowSub, color = if (dead) colors.dead else colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showFavorite && (!dead || state.isFavorite)) {
            TuiGlyphButton(
                if (state.isFavorite) Glyphs.FAV_ON else Glyphs.FAV_OFF,
                stringResource(if (state.isFavorite) R.string.cd_fav_on else R.string.cd_fav_off),
                onClick = onToggleFav, active = state.isFavorite, style = MaterialTheme.pyusicText.glyphMid,
            )
        }
        trailing?.invoke()
        if (hasMenu) {
            Box {
                TuiGlyphButton(Glyphs.MENU, stringResource(R.string.cd_menu), onClick = onMenu)
                menuContent()
            }
        } else Spacer(Modifier.width(Dimens.Space12))
    }
}
