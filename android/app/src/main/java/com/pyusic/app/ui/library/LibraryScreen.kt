package com.pyusic.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.ui.components.PlaylistCoverView
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.Detail
import com.pyusic.app.ui.components.Banner
import com.pyusic.app.ui.components.MenuItem
import com.pyusic.app.ui.components.PyusicMenu
import com.pyusic.app.ui.components.SkeletonList
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.TrackMenuContext
import com.pyusic.app.ui.components.TrackRow
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiPanel
import com.pyusic.app.ui.tui.rememberTuiIndication

/** Library tab: Favorites, Playlists (remote and local), Discover (design 7.1). Sheets are hosted by [LibrarySheets] in the root. */
@Composable
fun LibraryScreen(app: AppViewModel, onOpen: (Detail) -> Unit, modifier: Modifier = Modifier, vm: LibraryViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val discover by vm.discover.collectAsStateWithLifecycle()
    val favs by app.favOverrides.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val favoritesName = stringResource(R.string.lib_panel_favorites)
    val colors = MaterialTheme.pyusic

    LaunchedEffect(favs) { vm.refresh() }   // favorite count follows the diamonds set elsewhere

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Dimens.Space16)) {
        item(key = "header") {
            ScreenHeader(stringResource(R.string.lib_title)) {
                com.pyusic.app.ui.video.ModeSwitch()
                TuiGlyphButton(Glyphs.ADD, stringResource(R.string.lib_add_cd), onClick = { vm.showSheet(LibrarySheet.Add) })
            }
        }
        item(key = "fav") {
            TuiPanel(Modifier.padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.PanelGap), title = favoritesName) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight)
                        .clickable(onClickLabel = stringResource(R.string.lib_open_favorites), role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) {
                            onOpen(Detail(favoritesName, null, kind = "favorites"))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.pyusic.app.ui.classic.GlyphText(Glyphs.FAV_ON, MaterialTheme.pyusicText.rowTitle, colors.favorite)
                    Spacer(Modifier.width(Dimens.Space12))
                    Text(favoritesName, style = MaterialTheme.pyusicText.rowTitle, modifier = Modifier.weight(1f))
                    Text("${ui.favoriteCount}", style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    Text(" " + Glyphs.OPEN, style = MaterialTheme.pyusicText.rowTitle, color = colors.dim, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
        item(key = "stats") {
            TuiPanel(Modifier.padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.PanelGap), title = stringResource(R.string.lib_panel_stats)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight)
                        .clickable(onClickLabel = stringResource(R.string.lib_open_stats), role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) {
                            onOpen(Detail("stats", null, kind = "stats"))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.lib_stats_hint), style = MaterialTheme.pyusicText.rowTitle, modifier = Modifier.weight(1f))
                    Text(" " + Glyphs.OPEN, style = MaterialTheme.pyusicText.rowTitle, color = colors.dim, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
        item(key = "playlists") {
            TuiPanel(
                Modifier.padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.PanelGap),
                title = stringResource(R.string.lib_panel_playlists),
                subtitle = if (ui.playlists.isNotEmpty()) "${ui.playlists.size}" else null,
            ) {
                when {
                    ui.loading -> SkeletonList(3)
                    ui.failed && ui.playlists.isEmpty() ->
                        StatusView(StatusKind.Error, stringResource(R.string.lib_load_error), actionLabel = stringResource(R.string.lib_retry), onAction = vm::refresh)
                    ui.playlists.isEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.lib_empty), style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.padding(vertical = Dimens.Space12))
                        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                            TuiButton(stringResource(R.string.lib_new_playlist), { vm.showSheet(LibrarySheet.NewPlaylist) })
                            TuiButton(stringResource(R.string.lib_add_link), { vm.showSheet(LibrarySheet.AddLink) })
                        }
                    }
                    else -> Column {
                        ui.playlists.forEachIndexed { i, p ->
                            if (i > 0) Divider()
                            PlaylistRow(p, onClick = { onOpen(detailOf(p)) }, vm = vm, app = app)
                        }
                    }
                }
            }
        }
        item(key = "discover") {
            TuiPanel(Modifier.padding(horizontal = Dimens.ScreenMargin), title = stringResource(R.string.lib_panel_discover)) {
                Column(Modifier.fillMaxWidth()) {
                    when (val d = discover) {
                        DiscoverUi.Loading -> StatusView(StatusKind.Loading, stringResource(R.string.lib_discover_loading))
                        DiscoverUi.NoSeeds -> StatusView(StatusKind.Empty, stringResource(R.string.lib_discover_no_seeds))
                        DiscoverUi.AllKnown -> StatusView(StatusKind.Empty, stringResource(R.string.lib_discover_all_known))
                        DiscoverUi.Offline -> StatusView(StatusKind.Offline, stringResource(R.string.lib_discover_offline))
                        DiscoverUi.Failed -> StatusView(StatusKind.Error, stringResource(R.string.lib_discover_error))
                        is DiscoverUi.Ready -> {
                            if (d.cachedOffline) Banner(stringResource(R.string.lib_discover_cached), Modifier.padding(bottom = Dimens.Space8))
                            d.tracks.forEachIndexed { i, t ->
                                TrackRow(
                                    track = t, actions = app, rank = null, context = TrackMenuContext.Discover,
                                    isCurrent = player.current?.id == t.id, isPlaying = player.isPlaying,
                                    onClick = {
                                        if (t.dead) app.notify(ctx.getString(R.string.common_unavailable_named, t.title)) else app.play(d.tracks, i)
                                    },
                                )
                            }
                        }
                    }
                    if (discover != DiscoverUi.Loading) {
                        Spacer(Modifier.height(Dimens.Space8))
                        TuiButton(stringResource(R.string.lib_refresh), { vm.loadDiscover(true) })
                    }
                }
            }
        }
    }
}

private fun detailOf(p: PlaylistRef) =
    if (p.isLocal) Detail(p.name, null, kind = "local", index = p.index) else Detail(p.name, p.url, kind = "remote", index = p.index)

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(Dimens.Border).background(MaterialTheme.pyusic.frame))
}

@Composable
private fun PlaylistRow(ref: PlaylistRef, onClick: () -> Unit, vm: LibraryViewModel, app: AppViewModel) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.pyusic
    var menu by remember { mutableStateOf(false) }
    val kind = stringResource(if (ref.isLocal) R.string.lib_kind_local else R.string.lib_kind_youtube)
    val sub = if (ref.count != null) kind + " " + Glyphs.SEPARATOR + " " + pluralStringResource(R.plurals.lib_track_count, ref.count, ref.count) else kind
    val cdMore = stringResource(R.string.lib_more_actions, ref.name)
    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight), verticalAlignment = Alignment.CenterVertically) {
        PlaylistCoverView(ref.cover, Dimens.MinTouch)
        Spacer(Modifier.width(Dimens.Space12))
        Column(
            Modifier.weight(1f)
                .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
                .heightIn(min = Dimens.PlaylistRowHeight).padding(vertical = Dimens.Space8),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(ref.name, style = MaterialTheme.pyusicText.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            TuiGlyphButton(Glyphs.MENU, cdMore, onClick = { menu = true })
            PyusicMenu(
                menu, { menu = false },
                buildList {
                    add(MenuItem(ctx.getString(R.string.lib_menu_play), {
                        vm.tracksOf(ref) { t -> if (t.isNullOrEmpty()) app.notify(ctx.getString(R.string.lib_playlist_empty)) else app.play(t, 0) }
                    }, glyph = Glyphs.PLAY))
                    add(MenuItem(ctx.getString(R.string.lib_menu_download), {
                        vm.tracksOf(ref) { t -> if (t.isNullOrEmpty()) app.notify(ctx.getString(R.string.lib_playlist_failed)) else app.downloadPlaylist(t) }
                    }, glyph = Glyphs.DOWNLOADING))
                    add(MenuItem(ctx.getString(R.string.lib_menu_cover), { vm.showSheet(LibrarySheet.Cover(ref.index, ref.name, ref.url.takeIf { !ref.isLocal })) }))
                    if (ref.isLocal) add(MenuItem(ctx.getString(R.string.lib_menu_rename), { vm.showSheet(LibrarySheet.Rename(ref.index, ref.name)) }))
                    add(MenuItem(ctx.getString(if (ref.isLocal) R.string.lib_menu_delete else R.string.lib_menu_remove), {
                        vm.remove(ref) { restore ->
                            app.notify(ctx.getString(R.string.lib_playlist_removed, ref.name), ctx.getString(R.string.common_undo), restore)
                        }
                    }, glyph = Glyphs.CLEAR))
                },
            )
        }
    }
}
