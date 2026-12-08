package com.pyusic.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.ui.TrackActions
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
import com.pyusic.app.ui.tui.TuiTextField
import com.pyusic.app.ui.tui.rememberTuiIndication

/** Search (design 7.3): `/` field, persistent recent searches (tap = search, `×` = remove, Clear with Undo), ranked results. */
@Composable
fun SearchScreen(actions: TrackActions, onOpenPlaylist: (String, String) -> Unit, modifier: Modifier = Modifier, vm: SearchViewModel = viewModel()) {
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val colors = MaterialTheme.pyusic
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) { focus.clearFocus(); keyboard?.hide() } }

    fun submit(q: String = query) { query = q; focus.clearFocus(); keyboard?.hide(); vm.search(q) }
    val request by AppGraph.searchRequest.collectAsStateWithLifecycle()
    LaunchedEffect(request) { request?.let { AppGraph.searchRequest.value = null; submit(it) } }

    Column(modifier.fillMaxSize()) {
        com.pyusic.app.ui.library.ScreenHeader(stringResource(R.string.sc_title)) { com.pyusic.app.ui.video.ModeSwitch() }
        TuiTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin),
            prefix = Glyphs.SEARCH, placeholder = stringResource(R.string.sc_placeholder),
            imeAction = ImeAction.Search, onImeAction = { submit() },
            onClear = { query = ""; vm.clear() },
        )
        if (state is SearchState.Loading) {
            Text(stringResource(R.string.sc_searching), style = MaterialTheme.pyusicText.rowSub, color = colors.dim,
                modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
        } else androidx.compose.foundation.layout.Spacer(Modifier.padding(top = Dimens.Space8))

        when (val s = state) {
            SearchState.Idle -> if (history.isEmpty()) {
                StatusView(StatusKind.Empty, stringResource(R.string.sc_idle_hint))
            } else {
                val cleared = stringResource(R.string.sc_history_cleared)
                val undo = stringResource(R.string.common_undo)
                TuiPanel(
                    Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin),
                    title = stringResource(R.string.sc_recent_panel),
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TuiButton(stringResource(R.string.sc_history_clear), onClick = {
                                vm.clearHistory(); actions.notify(cleared, undo) { vm.undoClear() }
                            })
                        }
                        LazyColumn(Modifier.fillMaxWidth()) {
                            itemsIndexed(history, key = { i, h -> "$h#$i" }) { _, h ->
                                val removeCd = stringResource(R.string.sc_history_remove_cd, h)
                                Row(Modifier.fillMaxWidth().heightIn(min = Dimens.HistoryRowHeight), verticalAlignment = Alignment.CenterVertically) {
                                    Row(
                                        Modifier.weight(1f).heightIn(min = Dimens.HistoryRowHeight)
                                            .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { submit(h) },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
                                    ) {
                                        com.pyusic.app.ui.classic.GlyphText(Glyphs.SEARCH, MaterialTheme.pyusicText.body, colors.dim)
                                        Text(h, style = MaterialTheme.pyusicText.body, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    TuiGlyphButton(Glyphs.CLEAR, removeCd, onClick = { vm.removeFromHistory(h) })
                                }
                            }
                        }
                    }
                }
            }
            SearchState.Loading -> SkeletonList(5)
            is SearchState.Error -> StatusView(
                if (s.offline) StatusKind.Offline else StatusKind.Error,
                if (s.offline) stringResource(R.string.sc_offline) else stringResource(R.string.sc_error),
                actionLabel = stringResource(R.string.sc_retry), onAction = { vm.search(s.query) },
            )
            is SearchState.Results ->
                if (s.tracks.isEmpty()) StatusView(StatusKind.Empty, stringResource(R.string.sc_no_results, s.query))
                else TuiPanel(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dimens.ScreenMargin),
                    title = stringResource(R.string.sc_results_panel), subtitle = s.tracks.size.toString(),
                ) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                        if (s.albums.isNotEmpty()) {
                            item(key = "albums-head") {
                                Text(stringResource(R.string.sc_albums), style = MaterialTheme.pyusicText.rowSub, color = colors.dim,
                                    modifier = Modifier.padding(horizontal = Dimens.Space8, vertical = Dimens.Space4).semantics { heading() })
                            }
                            items(s.albums, key = { "album-${it.url}" }) { a ->
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = Dimens.HistoryRowHeight)
                                        .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { onOpenPlaylist(a.title, a.url) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
                                ) {
                                    com.pyusic.app.ui.classic.GlyphText(if (a.official) Glyphs.FAV_ON else Glyphs.QUEUE, MaterialTheme.pyusicText.body, colors.accent,
                                        modifier = Modifier.padding(start = Dimens.Space8))
                                    Column(Modifier.weight(1f)) {
                                        Text(a.title, style = MaterialTheme.pyusicText.rowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (a.official) stringResource(R.string.sc_album_official, a.channel) else a.channel,
                                            style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(Glyphs.OPEN, style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.padding(end = Dimens.Space8))
                                }
                            }
                            item(key = "albums-songs") {
                                Text(stringResource(R.string.sc_songs), style = MaterialTheme.pyusicText.rowSub, color = colors.dim,
                                    modifier = Modifier.padding(horizontal = Dimens.Space8, vertical = Dimens.Space4).semantics { heading() })
                            }
                        }
                        itemsIndexed(s.tracks, key = { i, t -> "${t.id}#$i" }) { i, t ->
                            TrackRow(
                                track = t, isCurrent = player.current?.id == t.id, isPlaying = player.isPlaying,
                                actions = actions, rank = i + 1, context = TrackMenuContext.Search,
                                onClick = { if (t.dead) actions.notify(ctx.getString(R.string.common_unavailable_named, t.title)) else actions.play(s.tracks, i) },
                            )
                        }
                        if (s.more) item(key = "more") { com.pyusic.app.ui.video.LoadMore(s.loadingMore) { vm.loadMore() } }
                    }
                }
        }
    }
}
