package com.pyusic.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.*
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicText

@Composable
fun SearchScreen(actions: TrackActions, modifier: Modifier = Modifier, vm: SearchViewModel = viewModel()) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    val favs by actions.favOverrides.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) { focus.clearFocus(); keyboard?.hide() } }

    fun submit(q: String = query) { query = q; focus.clearFocus(); keyboard?.hide(); vm.search(q) }

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        TextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = ""; vm.clear() }) { Icon(Icons.Filled.Close, stringResource(R.string.search_clear)) }
            },
            shape = MaterialTheme.shapes.extraLarge,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            modifier = Modifier.fillMaxWidth().padding(Dimens.ScreenMargin).heightIn(min = 56.dp),
        )
        if (state is SearchState.Loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))

        when (val s = state) {
            SearchState.Idle -> if (history.isEmpty()) {
                StatusView(Icons.Filled.Search, stringResource(R.string.search_idle_hint))
            } else LazyColumn {
                item { Text(stringResource(R.string.search_recent), style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8)) }
                itemsIndexed(history, key = { i, h -> "$h#$i" }) { _, h ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch).clickable { submit(h) }.padding(horizontal = Dimens.ScreenMargin),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.Space16),
                    ) {
                        Icon(Icons.Filled.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(h, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            SearchState.Loading -> SkeletonList()
            is SearchState.Error -> StatusView(Icons.Filled.CloudOff, stringResource(R.string.search_error), actionLabel = stringResource(R.string.search_retry), onAction = { vm.search(s.query) })
            is SearchState.Results ->
                if (s.tracks.isEmpty()) StatusView(Icons.Filled.SearchOff, stringResource(R.string.search_no_results, s.query))
                else LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(s.tracks, key = { i, t -> "${t.id}#$i" }) { i, t ->
                        TrackRow(
                            track = t, isFav = t.isFav(favs), isCurrent = player.current?.id == t.id, isPlaying = player.isPlaying,
                            actions = actions, rank = i + 1,
                            onClick = { if (t.dead) actions.notify(ctx.getString(R.string.common_unavailable_named, t.title)) else actions.play(s.tracks, i) },
                        )
                    }
                }
        }
    }
}
