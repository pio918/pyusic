package com.pyusic.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.tui.Glyphs

/** Where a track row lives: decides which items [TrackMenu] shows. */
enum class TrackMenuContext { Search, Playlist, Queue, Discover, Downloads }

/**
 * Items of the track `⋮` menu: Play, Play next, Add to queue (not in Queue), Add to playlist…, Download / Remove download
 *, Start radio, Add/Remove favorite. A dead track only offers removing it from favorites.
 * [onPlay] is what "Play" does (the row's tap action). [extras] go at the top (e.g. Remove from queue, Move up).
 * Read-only on [actions]: it reads favorite and download state itself.
 */
@Composable
fun TrackMenu(
    track: Track,
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: TrackActions,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    context: TrackMenuContext = TrackMenuContext.Playlist,
    extras: List<MenuItem> = emptyList(),
) {
    val favs by actions.favOverrides.collectAsState()
    val dls by actions.downloadStates.collectAsState()
    val isFav = track.isFav(favs)
    val dl = downloadStateOf(dls[track.id])
    val items = buildList {
        addAll(extras)
        if (!track.dead) {
            add(MenuItem(stringResource(R.string.track_play), onPlay, glyph = Glyphs.PLAY))
            add(MenuItem(stringResource(R.string.track_play_next), { actions.playNext(track) }, glyph = Glyphs.SWIPE_NEXT))
            if (context != TrackMenuContext.Queue) add(MenuItem(stringResource(R.string.track_add_to_queue), { actions.enqueue(track) }, glyph = Glyphs.QUEUE))
            add(MenuItem(stringResource(R.string.track_add_to_playlist), { actions.addToPlaylist(track) }, glyph = Glyphs.ADD))
            val remove = MenuItem(stringResource(R.string.track_remove_download), { actions.removeDownload(track) }, glyph = Glyphs.DOWNLOADED)
            val download = MenuItem(stringResource(R.string.track_download), { actions.download(track) }, glyph = Glyphs.DOWNLOADING)
            when (dl) {
                DownloadState.Done, DownloadState.Error -> add(remove)
                DownloadState.None -> add(download)
                else -> {}
            }
            add(MenuItem(stringResource(R.string.track_start_radio), { actions.radio(track) }, glyph = Glyphs.SEARCH))
        }
        if (track.channel.isNotBlank() && context != TrackMenuContext.Downloads && context != TrackMenuContext.Queue) add(
            MenuItem(stringResource(R.string.track_hide_channel), { actions.blockChannel(track) }, glyph = Glyphs.CLEAR),
        )
        if (!track.dead || isFav) add(
            MenuItem(
                stringResource(if (isFav) R.string.track_remove_favorite else R.string.track_add_favorite),
                { actions.toggleFav(track) }, glyph = if (isFav) Glyphs.FAV_ON else Glyphs.FAV_OFF,
            ),
        )
    }
    PyusicMenu(expanded, onDismiss, items, modifier)
}
