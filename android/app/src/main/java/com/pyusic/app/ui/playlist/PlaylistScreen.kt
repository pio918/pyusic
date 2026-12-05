package com.pyusic.app.ui.playlist

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.ui.Detail
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.*
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(detail: Detail, actions: TrackActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val key = detail.url ?: "favorites"
    val vm: PlaylistViewModel = viewModel(key = key, factory = viewModelFactory { initializer { PlaylistViewModel(detail.url, detail.name) } })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    val favs by actions.favOverrides.collectAsStateWithLifecycle()
    val isFavorites = detail.url == null

    var filterOpen by rememberSaveable(key) { mutableStateOf(false) }
    var filter by rememberSaveable(key) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    // favorites screen: a track un-starred here disappears from the list
    val all = remember(ui.tracks, favs, isFavorites) { if (isFavorites) ui.tracks.filter { it.isFav(favs) } else ui.tracks }
    val shown = remember(all, filter) {
        val q = filter.trim()
        if (q.isEmpty()) all else all.filter { it.title.contains(q, true) || it.channel.contains(q, true) }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) focusManager.clearFocus() }
    LaunchedEffect(filterOpen) { if (filterOpen) focus.requestFocus() }

    fun closeFilter() { filterOpen = false; filter = "" }
    androidx.activity.compose.BackHandler(filterOpen) { closeFilter() }

    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                if (filterOpen) {
                    TextField(
                        value = filter, onValueChange = { filter = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.playlist_filter_placeholder)) },
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        colors = TextFieldDefaults.colors(focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent, focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    )
                } else Text(ui.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            },
            navigationIcon = {
                IconButton(onClick = { if (filterOpen) closeFilter() else onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, if (filterOpen) stringResource(R.string.playlist_close_filter) else stringResource(R.string.playlist_back))
                }
            },
            actions = {
                if (filterOpen) {
                    if (filter.isNotEmpty()) IconButton(onClick = { filter = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.playlist_clear_filter)) }
                } else if (all.isNotEmpty()) IconButton(onClick = { filterOpen = true }) { Icon(Icons.Filled.Search, stringResource(R.string.playlist_filter_list)) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        if (ui.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
        if (ui.stale && !isFavorites) OfflineBanner(stringResource(R.string.playlist_saved_copy_offline))

        when {
            ui.loading -> SkeletonList()
            ui.error != null -> StatusView(Icons.Filled.CloudOff, stringResource(R.string.playlist_load_error), actionLabel = stringResource(R.string.playlist_retry), onAction = vm::load)
            all.isEmpty() -> StatusView(
                if (isFavorites) Icons.Filled.StarBorder else Icons.Filled.LibraryMusic,
                if (isFavorites) stringResource(R.string.playlist_no_favorites) else stringResource(R.string.playlist_empty),
            )
            else -> {
                if (!filterOpen || filter.isEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin), horizontalArrangement = Arrangement.spacedBy(Dimens.Space8), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { actions.play(all, all.indexOfFirst { !it.dead }.coerceAtLeast(0)) }, Modifier.heightIn(min = Dimens.MinTouch)) {
                            Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(Dimens.Space8)); Text(stringResource(R.string.playlist_play))
                        }
                        FilledTonalButton(onClick = { actions.play(all.shuffled(), 0) }, Modifier.heightIn(min = Dimens.MinTouch)) {
                            Icon(Icons.Filled.Shuffle, null); Spacer(Modifier.width(Dimens.Space8)); Text(stringResource(R.string.playlist_shuffle))
                        }
                        Spacer(Modifier.weight(1f))
                        Text(pluralStringResource(R.plurals.playlist_track_count, all.size, all.size), style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(Dimens.Space8))
                }
                if (shown.isEmpty()) StatusView(Icons.Filled.SearchOff, stringResource(R.string.playlist_no_matching_tracks))
                else LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(shown, key = { i, t -> "${t.id}#$i" }) { i, t ->
                        TrackRow(
                            track = t, isFav = t.isFav(favs), isCurrent = player.current?.id == t.id, isPlaying = player.isPlaying,
                            actions = actions, showStar = true,
                            onClick = {
                                if (t.dead) actions.notify(ctx.getString(R.string.common_unavailable_named, t.title)) else actions.play(shown, i)
                            },
                        )
                    }
                }
            }
        }
    }
}
