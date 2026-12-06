package com.pyusic.app.ui.playlist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.data.Track
import com.pyusic.app.ui.Detail
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.MenuItem
import com.pyusic.app.ui.components.PyusicMenu
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.components.SkeletonList
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.Banner
import com.pyusic.app.ui.components.TrackMenuContext
import com.pyusic.app.ui.components.TrackRow
import com.pyusic.app.ui.components.TuiDialog
import com.pyusic.app.ui.components.downloadStateOf
import com.pyusic.app.ui.components.RowState
import com.pyusic.app.ui.components.DownloadState
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiPanel
import com.pyusic.app.ui.tui.TuiTextField
import com.pyusic.app.ui.tui.rememberTuiIndication
import kotlinx.coroutines.launch

/**
 * Playlist detail (design 7.2): TUI header, stats, Play / Shuffle / Download, filter `/`, track list in a `Tracks` panel,
 * long-press selection with an action bar. Works for a saved YouTube playlist ([Detail.url]), the favorites
 * (`url == null` and no [localIndex]) and a local playlist ([localIndex] = its index in the library: remove, move up/down,
 * rename, delete).
 */
@Composable
fun PlaylistScreen(
    detail: Detail,
    actions: TrackActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    localIndex: Int? = null,
) {
    val ctx = LocalContext.current
    // The name is part of the key: the index alone is reused by another playlist after a delete, and the cached screen
    // state of the old one (title, songs) would show up in its place.
    val key = localIndex?.let { "local$it:${detail.name}" } ?: detail.url ?: "favorites"
    val vm: PlaylistViewModel = viewModel(key = key, factory = viewModelFactory { initializer { PlaylistViewModel(detail.url, detail.name, localIndex) } })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    val favs by actions.favOverrides.collectAsStateWithLifecycle()
    val dls by actions.downloadStates.collectAsStateWithLifecycle()
    val isLocal = localIndex != null
    var review by remember(key) { mutableStateOf<List<com.pyusic.app.data.ReviewItem>>(emptyList()) }
    var reviewOpen by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) { if (localIndex != null) review = runCatching { AppGraph.repository.playlistReview(localIndex) }.getOrDefault(emptyList()) }
    LaunchedEffect(key) { if (isLocal) vm.load(silent = true) }       // a cached screen may be older than the playlist (import, edits elsewhere)
    val isFavorites = !isLocal && detail.url == null
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.pyusic

    var filterOpen by rememberSaveable(key) { mutableStateOf(false) }
    var filter by rememberSaveable(key) { mutableStateOf("") }
    var selection by remember(key) { mutableStateOf<Set<Int>?>(null) }   // positions in ui.tracks
    var screenMenu by remember { mutableStateOf(false) }
    var selMenu by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<List<Track>?>(null) }
    var locals by remember { mutableStateOf<List<PlaylistRef>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) focusManager.clearFocus() }
    LaunchedEffect(filterOpen) { if (filterOpen) focus.requestFocus() }

    // favorites screen: a track un-starred here disappears from the list
    val all: List<IndexedValue<Track>> = remember(ui.tracks, favs, isFavorites) {
        ui.tracks.withIndex().filter { !isFavorites || it.value.isFav(favs) }
    }
    val shown = remember(all, filter) {
        val q = filter.trim()
        if (q.isEmpty()) all else all.filter { it.value.title.contains(q, true) || it.value.channel.contains(q, true) }
    }
    val allTracks = remember(all) { all.map { it.value } }
    LaunchedEffect(allTracks) { actions.watchDownloads(allTracks.map { it.id }) }
    val downloadable = remember(allTracks) { allTracks.filter { !it.dead } }
    val doneCount = downloadable.count { downloadStateOf(dls[it.id]) == DownloadState.Done }
    val allDone = downloadable.isNotEmpty() && doneCount == downloadable.size

    fun closeFilter() { filterOpen = false; filter = "" }
    fun toggle(pos: Int) { selection = selection?.let { if (pos in it) it - pos else it + pos } }
    fun selectedTracks(): List<Track> = selection.orEmpty().sorted().mapNotNull { ui.tracks.getOrNull(it) }
    fun fail() = actions.notify(ctx.getString(R.string.plc_op_failed))
    fun removePositions(pos: Collection<Int>) {
        scope.launch {
            vm.remove(pos).onSuccess { n ->
                actions.notify(ctx.resources.getQuantityString(R.plurals.plc_removed, n, n))
                selection = null
            }.onFailure { fail() }
        }
    }
    fun openPicker(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        scope.launch { locals = vm.localPlaylists(); pickFor = tracks }
    }

    BackHandler(selection != null) { selection = null }
    BackHandler(filterOpen && selection == null) { closeFilter() }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ---- header
            val sel = selection
            Row(
                Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = Dimens.HeaderHeight).padding(horizontal = Dimens.Space4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sel != null) {
                    TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.plc_select_exit), onClick = { selection = null })
                    Text(
                        pluralStringResource(R.plurals.plc_selected, sel.size, sel.size),
                        style = MaterialTheme.pyusicText.screenTitle, color = colors.accent,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    TuiButton(stringResource(R.string.plc_select_all), onClick = { selection = shown.map { it.index }.toSet() })
                    Spacer(Modifier.padding(end = Dimens.Space8))
                } else if (filterOpen) {
                    TuiGlyphButton(Glyphs.BACK, stringResource(R.string.cd_back), onClick = ::closeFilter)
                    TuiTextField(
                        filter, { filter = it }, Modifier.weight(1f).padding(end = Dimens.Space8),
                        prefix = Glyphs.SEARCH, placeholder = stringResource(R.string.plc_filter_placeholder),
                        imeAction = ImeAction.Search, onImeAction = { focusManager.clearFocus() },
                        onClear = { filter = "" }, focusRequester = focus,
                    )
                } else {
                    TuiGlyphButton(Glyphs.BACK, stringResource(R.string.cd_back), onClick = onBack)
                    val titleCd = stringResource(R.string.plc_title_cd, ui.title)
                    Text(
                        ui.title, style = MaterialTheme.pyusicText.screenTitle, color = colors.accent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).semantics { heading(); contentDescription = titleCd },
                    )
                    if (allTracks.isNotEmpty()) TuiGlyphButton(Glyphs.SEARCH, stringResource(R.string.plc_filter_cd), onClick = { filterOpen = true })
                    Box {
                        TuiGlyphButton(Glyphs.MENU, stringResource(R.string.cd_menu), onClick = { screenMenu = true })
                        val items = buildList {
                            if (isLocal) add(MenuItem(stringResource(R.string.plc_menu_rename), { renameOpen = true }))
                            if (!isLocal && !isFavorites) add(MenuItem(stringResource(R.string.plc_menu_refresh), { vm.load() }))
                            if (allTracks.isNotEmpty()) add(MenuItem(stringResource(R.string.plc_select), { selection = emptySet() }))
                            if (isLocal) add(MenuItem(stringResource(R.string.plc_menu_delete), { deleteOpen = true }))
                        }
                        PyusicMenu(screenMenu, { screenMenu = false }, items)
                    }
                }
            }

            // ---- banners
            Column(Modifier.padding(horizontal = Dimens.ScreenMargin), verticalArrangement = Arrangement.spacedBy(Dimens.Space4)) {
                if (ui.refreshing) Text(stringResource(R.string.plc_refreshing), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                if (ui.refreshFailed) Banner(stringResource(R.string.plc_refresh_failed), onClick = { vm.load() })
                else if (ui.stale && !isFavorites && !isLocal) Banner(stringResource(R.string.plc_offline_saved), onClick = { vm.load() })
                if (review.isNotEmpty()) Banner(
                    androidx.compose.ui.res.pluralStringResource(R.plurals.rv_banner, review.size, review.size),
                    kind = com.pyusic.app.ui.components.BannerKind.Info, onClick = { reviewOpen = true },
                )
            }

            when {
                ui.loading -> SkeletonList()
                ui.error != null -> StatusView(StatusKind.Error, stringResource(R.string.plc_load_error), actionLabel = stringResource(R.string.plc_retry), onAction = { vm.load() })
                allTracks.isEmpty() -> StatusView(
                    StatusKind.Empty,
                    stringResource(if (isFavorites) R.string.plc_empty_favorites else if (isLocal) R.string.plc_empty_local else R.string.plc_empty_remote),
                )
                else -> {
                    if (!filterOpen && sel == null) {
                        val stats = buildList {
                            add(pluralStringResource(R.plurals.plc_track_count, allTracks.size, allTracks.size))
                            val total = allTracks.sumOf { it.durationSec.toLong() }
                            if (total > 0) add(formatTime(total))
                            if (doneCount > 0) add(Glyphs.DOWNLOADED + " " + stringResource(R.string.plc_downloaded_count, doneCount, downloadable.size))
                        }.joinToString(" ${Glyphs.SEPARATOR} ")
                        Text(stats, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1,
                            modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space4))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space4),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
                        ) {
                            TuiButton(
                                stringResource(R.string.plc_play), modifier = Modifier.weight(1f), glyph = Glyphs.PLAY, primary = true,
                                onClick = { actions.play(allTracks, allTracks.indexOfFirst { !it.dead }.coerceAtLeast(0)) },
                            )
                            TuiButton(
                                stringResource(R.string.plc_shuffle), modifier = Modifier.weight(1f), glyph = Glyphs.SHUFFLE,
                                onClick = { actions.play(allTracks.filter { !it.dead }.shuffled(), 0) },
                            )
                            TuiButton(
                                stringResource(if (allDone) R.string.plc_downloaded else R.string.plc_download), modifier = Modifier.weight(1f),
                                glyph = if (allDone) Glyphs.DOWNLOADED else Glyphs.DOWNLOADING,
                                enabled = downloadable.isNotEmpty() && !allDone,
                                onClick = { actions.downloadPlaylist(allTracks) },
                            )
                        }
                        Spacer(Modifier.height(Dimens.Space8))
                    }
                    if (shown.isEmpty()) {
                        StatusView(StatusKind.Empty, stringResource(R.string.plc_no_match, filter.trim()))
                    } else {
                        TuiPanel(
                            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dimens.ScreenMargin),
                            title = stringResource(R.string.plc_tracks_panel), subtitle = shown.size.toString(),
                        ) {
                            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(shown, key = { _, e -> "${e.value.id}#${e.index}" }) { i, e ->
                                    val t = e.value
                                    val pos = e.index
                                    val extras = buildList {
                                        if (isLocal) {
                                            add(MenuItem(stringResource(R.string.plc_remove), { removePositions(listOf(pos)) }, glyph = Glyphs.CLEAR))
                                            add(MenuItem(stringResource(R.string.plc_move_up), {
                                                scope.launch { vm.move(pos, pos - 1).onFailure { fail() } }
                                            }, enabled = pos > 0))
                                            add(MenuItem(stringResource(R.string.plc_move_down), {
                                                scope.launch { vm.move(pos, pos + 1).onFailure { fail() } }
                                            }, enabled = pos < ui.tracks.size - 1))
                                        }
                                        add(MenuItem(stringResource(R.string.plc_select), { selection = setOf(pos) }, glyph = Glyphs.CHECKBOX_OFF))
                                    }
                                    TrackRow(
                                        track = t, actions = actions,
                                        isCurrent = player.current?.id == t.id, isPlaying = player.isPlaying,
                                        rank = pos + 1, context = TrackMenuContext.Playlist,
                                        selected = sel?.let { pos in it },
                                        onLongClick = if (sel == null) ({ selection = setOf(pos) }) else null,
                                        menuExtras = extras,
                                        onClick = {
                                            when {
                                                sel != null -> toggle(pos)
                                                t.dead -> actions.notify(ctx.getString(R.string.common_unavailable_named, t.title))
                                                else -> actions.play(shown.map { it.value }, i)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    // ---- selection action bar
                    if (sel != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.Space8), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val on = sel.isNotEmpty()
                            TuiButton(stringResource(R.string.plc_sel_playlist), modifier = Modifier.weight(1f), glyph = Glyphs.ADD, enabled = on, onClick = { openPicker(selectedTracks()) })
                            TuiButton(stringResource(R.string.plc_sel_queue), modifier = Modifier.weight(1f), glyph = Glyphs.QUEUE, enabled = on, onClick = {
                                selectedTracks().filter { !it.dead }.forEach(actions::enqueue); selection = null
                            })
                            TuiGlyphButton(Glyphs.DOWNLOADING, stringResource(R.string.plc_sel_download), enabled = on, onClick = {
                                actions.downloadPlaylist(selectedTracks()); selection = null
                            })
                            Box {
                                TuiGlyphButton(Glyphs.MENU, stringResource(R.string.plc_sel_more), enabled = on, onClick = { selMenu = true })
                                val items = buildList {
                                    add(MenuItem(stringResource(R.string.plc_sel_play_next), {
                                        selectedTracks().filter { !it.dead }.reversed().forEach(actions::playNext); selection = null
                                    }, glyph = Glyphs.SWIPE_NEXT))
                                    add(MenuItem(stringResource(R.string.plc_sel_favorite), {
                                        selectedTracks().filter { !it.dead && !it.isFav(favs) }.forEach(actions::toggleFav); selection = null
                                    }, glyph = Glyphs.FAV_OFF))
                                    if (isLocal) add(MenuItem(stringResource(R.string.plc_remove), { removePositions(sel) }, glyph = Glyphs.CLEAR))
                                }
                                PyusicMenu(selMenu, { selMenu = false }, items)
                            }
                        }
                    }
                }
            }
        }

        // ---- add selection to a local playlist
        PyusicSheet(visible = reviewOpen, onDismiss = { reviewOpen = false }, title = stringResource(R.string.rv_title)) {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(Dimens.Space16), verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                Text(stringResource(R.string.rv_hint), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                review.forEach { item ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.Space4)) {
                        Text(stringResource(R.string.rv_item, item.artists.substringBefore(","), item.title), style = MaterialTheme.pyusicText.rowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (item.state == "missing") stringResource(R.string.rv_missing) else stringResource(R.string.rv_unsure, item.video),
                            style = MaterialTheme.pyusicText.rowSub, color = if (item.state == "missing") colors.error else colors.dim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                            TuiButton(stringResource(R.string.rv_search), modifier = Modifier.weight(1f), primary = true, onClick = {
                                reviewOpen = false
                                AppGraph.searchRequest.value = item.query
                                (actions as? com.pyusic.app.ui.AppViewModel)?.tab?.value = com.pyusic.app.ui.Tab.Search
                            })
                            TuiButton(stringResource(R.string.rv_done), modifier = Modifier.weight(1f), onClick = {
                                review = review.filterNot { it.query == item.query }
                                if (review.isEmpty()) reviewOpen = false
                                scope.launch { runCatching { AppGraph.repository.playlistReviewDone(localIndex ?: return@launch, item.query) } }
                            })
                        }
                    }
                }
            }
        }
        PyusicSheet(visible = pickFor != null, onDismiss = { pickFor = null }, title = stringResource(R.string.addpl_title)) {
            if (locals.isEmpty()) {
                Text(stringResource(R.string.plc_pick_empty), style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.padding(vertical = Dimens.Space12))
            }
            locals.forEach { p ->
                val desc = stringResource(R.string.addpl_row_cd, p.name, p.count ?: 0)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight)
                        .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) {
                            val tracks = pickFor.orEmpty()
                            pickFor = null
                            scope.launch {
                                vm.addTo(p.index, tracks)
                                    .onSuccess { n -> actions.notify(ctx.getString(if (n > 0) R.string.addpl_added else R.string.addpl_already, p.name)); selection = null }
                                    .onFailure { actions.notify(it.message?.takeIf { m -> m.isNotBlank() } ?: ctx.getString(R.string.addpl_failed)) }
                            }
                        }
                        .semantics(mergeDescendants = true) { contentDescription = desc },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
                ) {
                    Text(p.name, style = MaterialTheme.pyusicText.body, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text((p.count ?: 0).toString(), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                }
            }
        }

        // ---- rename (local)
        var newName by remember(renameOpen) { mutableStateOf(ui.title) }
        var nameError by remember(renameOpen) { mutableStateOf<String?>(null) }
        val renameFocus = remember { FocusRequester() }
        fun doRename() {
            val clean = newName.trim()
            if (clean.isEmpty()) return
            scope.launch {
                vm.rename(clean)
                    .onSuccess { renameOpen = false }
                    .onFailure { nameError = it.message?.takeIf { m -> m.isNotBlank() } ?: ctx.getString(R.string.plc_op_failed) }
            }
        }
        PyusicSheet(visible = renameOpen, onDismiss = { renameOpen = false }, title = stringResource(R.string.plc_rename_title)) {
            if (renameOpen) LaunchedEffect(Unit) { renameFocus.requestFocus() }
            Text(stringResource(R.string.plc_name), style = MaterialTheme.pyusicText.label, color = colors.dim)
            TuiTextField(
                newName, { newName = it; nameError = null }, Modifier.padding(top = Dimens.Space4),
                error = nameError, imeAction = ImeAction.Done, onImeAction = ::doRename, focusRequester = renameFocus,
            )
            Row(Modifier.fillMaxWidth().padding(top = Dimens.Space12), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12, Alignment.End)) {
                TuiButton(stringResource(R.string.plc_rename_cancel), onClick = { renameOpen = false })
                TuiButton(stringResource(R.string.plc_rename_save), onClick = ::doRename, primary = true, enabled = newName.isNotBlank())
            }
        }

        // ---- delete (local)
        TuiDialog(
            visible = deleteOpen, title = stringResource(R.string.plc_delete_title),
            message = stringResource(R.string.plc_delete_message, ui.title),
            confirmLabel = stringResource(R.string.plc_delete_confirm), cancelLabel = stringResource(R.string.plc_rename_cancel),
            onConfirm = {
                deleteOpen = false
                val name = ui.title
                scope.launch {
                    if (vm.delete()) { actions.notify(ctx.getString(R.string.plc_deleted, name)); onBack() } else fail()
                }
            },
            onDismiss = { deleteOpen = false },
        )
    }
}
