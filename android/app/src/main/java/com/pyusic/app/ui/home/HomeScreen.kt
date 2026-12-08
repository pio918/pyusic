package com.pyusic.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.data.Track
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.Detail
import com.pyusic.app.ui.components.CoverImage
import com.pyusic.app.ui.components.PlaylistCoverView
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.TrackMenu
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.TrackMenuContext
import com.pyusic.app.ui.components.TrackRow
import com.pyusic.app.ui.library.ScreenHeader
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.rememberTuiIndication

private val TILE = 128.dp

/**
 * Home: carousels of what you play most, what to try next, songs by your favorite artist you have not heard, and your
 * playlists. Every carousel can be switched to plain rows with the `≡` / `▤` button (remembered). Empty carousels are hidden.
 */
@Composable
fun HomeScreen(app: AppViewModel, onOpen: (Detail) -> Unit, modifier: Modifier = Modifier, vm: HomeViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.load() }     // fresh numbers every time the tab is opened
    val empty = ui.loaded && ui.top.isEmpty() && ui.recommended.isEmpty() && ui.playlists.isEmpty()

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Dimens.Space16)) {
        item(key = "header") { ScreenHeader(stringResource(R.string.home_title)) { com.pyusic.app.ui.video.ModeSwitch() } }
        if (empty) item(key = "empty") { StatusView(StatusKind.Empty, stringResource(R.string.home_empty)) }
        if (ui.top.isNotEmpty()) item(key = "top") {
            SongSection("top", stringResource(R.string.home_top), ui.top, rows, vm, app, player.current?.id, player.isPlaying)
        }
        if (ui.recommended.isNotEmpty()) item(key = "rec") {
            SongSection("recommended", stringResource(R.string.home_recommended), ui.recommended, rows, vm, app, player.current?.id, player.isPlaying, TrackMenuContext.Discover)
        }
        if (ui.fromArtist.isNotEmpty() && ui.artist != null) item(key = "artist") {
            SongSection("artist", stringResource(R.string.home_artist, ui.artist!!), ui.fromArtist, rows, vm, app, player.current?.id, player.isPlaying, TrackMenuContext.Discover)
        }
        if (ui.playlists.isNotEmpty()) item(key = "playlists") {
            Section("playlists", stringResource(R.string.home_playlists), "playlists" in rows, vm) {
                if ("playlists" in rows) Column { ui.playlists.forEach { PlaylistLine(it, onOpen) } }
                else LazyRow(contentPadding = PaddingValues(horizontal = Dimens.ScreenMargin), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                    itemsIndexed(ui.playlists, key = { _, p -> p.index }) { _, p -> PlaylistTile(p, onOpen) }
                }
            }
        }
    }
}

@Composable
private fun Section(id: String, title: String, asRows: Boolean, vm: HomeViewModel, content: @Composable () -> Unit) {
    val colors = MaterialTheme.pyusic
    Column(Modifier.padding(bottom = Dimens.Space16)) {
        Row(Modifier.fillMaxWidth().padding(start = Dimens.ScreenMargin, end = Dimens.Space4), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.pyusicText.rowTitle, fontWeight = if (com.pyusic.app.ui.theme.isClassicStyle()) androidx.compose.ui.text.font.FontWeight.Bold else null, color = if (com.pyusic.app.ui.theme.isClassicStyle()) MaterialTheme.colorScheme.onBackground else colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TuiGlyphButton(
                if (asRows) Glyphs.SHUFFLE else Glyphs.QUEUE,
                stringResource(if (asRows) R.string.home_show_carousel else R.string.home_show_rows),
                onClick = { vm.toggleRows(id) },
            )
        }
        content()
    }
}

@Composable
private fun SongSection(
    id: String, title: String, tracks: List<Track>, rows: Set<String>, vm: HomeViewModel, app: AppViewModel,
    currentId: String?, playing: Boolean, context: TrackMenuContext = TrackMenuContext.Playlist,
) {
    val asRows = id in rows
    Section(id, title, asRows, vm) {
        if (asRows) Column(Modifier.padding(horizontal = Dimens.ScreenMargin)) {
            tracks.take(8).forEachIndexed { i, t ->
                TrackRow(t, app, onClick = { app.play(tracks, i) }, isCurrent = currentId == t.id, isPlaying = playing, context = context)
            }
        } else LazyRow(contentPadding = PaddingValues(horizontal = Dimens.ScreenMargin), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t -> SongTile(t, app, context) { app.play(tracks, i) } }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun SongTile(track: Track, app: AppViewModel, context: TrackMenuContext, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val more = stringResource(R.string.home_track_menu, track.title)
    Column(
        Modifier.width(TILE)
            .combinedClickable(
                role = Role.Button, indication = rememberTuiIndication(), interactionSource = null,
                onClickLabel = null, onLongClickLabel = more, onLongClick = { menu = true }, onClick = onClick,
            ),
    ) {
        Box {
            CoverImage(track, TILE)
            // the same menu as the `⋮` of a row, opened by a long press
            TrackMenu(track, menu, { menu = false }, app, onClick, context = context)
        }
        Spacer(Modifier.height(Dimens.Space4))
        Text(track.title, style = MaterialTheme.pyusicText.rowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(track.channel, style = MaterialTheme.pyusicText.rowSub, color = MaterialTheme.pyusic.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun detailOf(p: PlaylistRef) =
    if (p.isLocal) Detail(p.name, null, kind = "local", index = p.index) else Detail(p.name, p.url, kind = "remote", index = p.index)

@Composable
private fun PlaylistTile(p: PlaylistRef, onOpen: (Detail) -> Unit) {
    Column(Modifier.width(TILE).clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { onOpen(detailOf(p)) }) {
        PlaylistCoverView(p.cover, TILE)
        Spacer(Modifier.height(Dimens.Space4))
        Text(p.name, style = MaterialTheme.pyusicText.rowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (p.count != null) Text(pluralStringResource(R.plurals.lib_track_count, p.count, p.count), style = MaterialTheme.pyusicText.rowSub, color = MaterialTheme.pyusic.dim, maxLines = 1)
    }
}

@Composable
private fun PlaylistLine(p: PlaylistRef, onOpen: (Detail) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight).clickable(role = Role.Button) { onOpen(detailOf(p)) }
            .padding(horizontal = Dimens.ScreenMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCoverView(p.cover, Dimens.MinTouch)
        Spacer(Modifier.width(Dimens.Space12))
        Text(p.name, style = MaterialTheme.pyusicText.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
