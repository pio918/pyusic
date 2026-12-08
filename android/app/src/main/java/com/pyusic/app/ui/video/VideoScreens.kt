package com.pyusic.app.ui.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.ui.components.SkeletonList
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.library.ScreenHeader
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiTextField
import com.pyusic.app.ui.tui.rememberTuiIndication
import com.pyusic.app.video.ChannelItem
import com.pyusic.app.video.VideoData
import com.pyusic.app.video.VideoEngine
import com.pyusic.app.video.VideoItem
import com.pyusic.app.video.VideoNav
import com.pyusic.app.video.VideoShelf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val HALFWAY_SHOWN = 5

data class VideoHomeState(
    val shelf: VideoShelf? = null, val refreshing: Boolean = false, val failed: Boolean = false, val shown: Int = 0,
)

class VideoHomeViewModel : ViewModel() {
    val state = MutableStateFlow(VideoHomeState())
    val list = LazyListState()
    private var feedJob: Job? = null
    private var lastTry = 0L

    /** Reads what is stored; asks YouTube for the favorites only when that list is old, and not again within a minute. */
    fun load() {
        viewModelScope.launch {
            val shelf = runCatching { VideoData.shelf() }.getOrDefault(VideoShelf())
            state.update { it.copy(shelf = shelf, shown = if (it.shown == 0 || it.shelf?.pageSize != shelf.pageSize) shelf.pageSize else it.shown) }
            if (shelf.feedStale && System.currentTimeMillis() - lastTry > 60_000) refresh(force = false)
        }
    }

    fun refresh(force: Boolean = true) {
        if (feedJob?.isActive == true) return
        lastTry = System.currentTimeMillis()
        state.update { it.copy(refreshing = true, failed = false) }
        feedJob = viewModelScope.launch {
            val ok = runCatching { VideoData.feed(force) }.isSuccess
            val shelf = runCatching { VideoData.shelf() }.getOrNull()
            state.update { it.copy(shelf = shelf ?: it.shelf, refreshing = false, failed = !ok) }
        }
    }

    fun remove(id: String) { viewModelScope.launch { VideoData.remove(id); load() } }

    fun more() = state.update { it.copy(shown = it.shown + (it.shelf?.pageSize ?: 20)) }
}

/** Video home: favorite channels, what was left halfway, what the favorites published, then the rest of the history. */
@Composable
fun VideoHomeScreen(modifier: Modifier = Modifier, vm: VideoHomeViewModel = viewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val changes by VideoEngine.shelfChanges.collectAsStateWithLifecycle()
    LaunchedEffect(changes) { vm.load() }
    val shelf = ui.shelf
    val recent = shelf?.recent.orEmpty()
    val halfway = recent.filter { it.positionSec > 0 }.take(HALFWAY_SHOWN)
    val others = recent.filterNot { r -> halfway.any { it.id == r.id } }
    val channels = shelf?.channels.orEmpty()
    val feed = shelf?.feed.orEmpty()
    val colors = MaterialTheme.pyusic
    LazyColumn(modifier.fillMaxSize(), state = vm.list, contentPadding = PaddingValues(bottom = Dimens.Space16)) {
        item(key = "header") { ScreenHeader(stringResource(R.string.home_title)) { ModeSwitch() } }
        if (shelf != null && recent.isEmpty() && channels.isEmpty()) item(key = "empty") {
            StatusView(StatusKind.Empty, stringResource(R.string.vd_home_empty))
        }
        if (channels.isNotEmpty()) item(key = "channels") {
            Column {
                SectionTitle(stringResource(R.string.vd_favorite_channels))
                LazyRow(contentPadding = PaddingValues(horizontal = Dimens.ScreenMargin), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                    items(channels, key = { it.id }) { c ->
                        Column(
                            Modifier.width(80.dp).clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoNav.open(c) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ChannelAvatar(c, 56.dp)
                            Text(c.name, style = MaterialTheme.pyusicText.label, color = MaterialTheme.colorScheme.onBackground, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        if (halfway.isNotEmpty()) item(key = "h-title") { SectionTitle(stringResource(R.string.vd_continue)) }
        items(halfway, key = { "h-${it.id}" }) { v -> VideoRow(v) { vm.remove(v.id) } }
        if (channels.isNotEmpty()) {
            item(key = "f-title") {
                Row(Modifier.fillMaxWidth().padding(end = Dimens.ScreenMargin), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(stringResource(R.string.vd_new_from_channels), Modifier.weight(1f))
                    TuiButton(stringResource(R.string.vd_refresh), onClick = { vm.refresh() }, loading = ui.refreshing)
                }
            }
            if (ui.failed) item(key = "f-failed") {
                Text(stringResource(R.string.vd_feed_failed), style = MaterialTheme.pyusicText.rowSub, color = colors.warning,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space4))
            }
            if (feed.isEmpty() && ui.refreshing) item(key = "f-loading") { SkeletonList(3) }
            items(feed.take(ui.shown), key = { "f-${it.id}" }) { VideoCard(it) }
            if (feed.size > ui.shown) item(key = "f-more") { LoadMore(false) { vm.more() } }
        }
        if (others.isNotEmpty()) item(key = "r-title") { SectionTitle(stringResource(R.string.vd_recent)) }
        items(others, key = { "r-${it.id}" }) { v -> VideoRow(v) { vm.remove(v.id) } }
    }
}

data class VideoSearchState(
    val query: String = "", val loading: Boolean = false, val failed: Boolean = false,
    val videos: List<VideoItem> = emptyList(), val channels: List<ChannelItem> = emptyList(),
    val more: Boolean = false, val next: Int = 0, val loadingMore: Boolean = false, val moreFailed: Boolean = false,
)

class VideoSearchViewModel : ViewModel() {
    /** Idle while [VideoSearchState.query] is empty. */
    val state = MutableStateFlow(VideoSearchState())
    val searches = MutableStateFlow<List<String>>(emptyList())
    val list = LazyListState()
    private var job: Job? = null

    init { refresh() }

    private fun refresh() { viewModelScope.launch { searches.value = runCatching { VideoData.shelf().searches }.getOrDefault(emptyList()) } }

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        state.value = VideoSearchState(q, loading = true)
        list.requestScrollToItem(0)      // never wait for it: the list is not on screen while loading
        job = viewModelScope.launch {
            try {
                val p = VideoData.search(q)
                state.value = VideoSearchState(q, videos = p.videos, channels = p.channels, more = p.more, next = p.next)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state.value = VideoSearchState(q, failed = true)
            }
            refresh()
        }
    }

    fun loadMore() {
        val s = state.value
        if (s.loadingMore || !s.more) return
        state.value = s.copy(loadingMore = true, moreFailed = false)
        job = viewModelScope.launch {
            try {
                val p = VideoData.search(s.query, s.next)
                val seen = s.videos.mapTo(HashSet()) { it.id }      // YouTube's pages overlap a little
                state.update { it.copy(videos = it.videos + p.videos.filterNot { v -> v.id in seen }, more = p.more, next = p.next, loadingMore = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(loadingMore = false, moreFailed = true) }
            }
        }
    }

    fun setFavorite(c: ChannelItem, on: Boolean) {
        state.update { s -> s.copy(channels = s.channels.map { if (it.id == c.id) it.copy(favorite = on) else it }) }
        viewModelScope.launch { VideoData.setFavorite(c, on); VideoEngine.shelfChanges.value++ }
    }

    /** After a channel page: its favorite mark may have changed there. */
    fun syncFavorites() {
        viewModelScope.launch {
            val fav = runCatching { VideoData.shelf().channels }.getOrNull()?.mapTo(HashSet()) { it.id } ?: return@launch
            state.update { s -> s.copy(channels = s.channels.map { it.copy(favorite = it.id in fav) }) }
        }
    }

    fun clear() { job?.cancel(); state.value = VideoSearchState() }

    fun forget(query: String) { viewModelScope.launch { VideoData.removeSearch(query); refresh() } }
}

@Composable
private fun ChannelCard(c: ChannelItem, onFavorite: () -> Unit) {
    val colors = MaterialTheme.pyusic
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.Space12)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoNav.open(c) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
        ) {
            ChannelAvatar(c, 64.dp)
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.pyusicText.rowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.followers > 0) Text(stringResource(R.string.vd_followers, compact(c.followers)), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
            }
            Text(Glyphs.OPEN, style = MaterialTheme.pyusicText.body, color = colors.dim)
        }
        FavoriteButton(c.favorite, onFavorite)
    }
}

@Composable
fun VideoSearchScreen(modifier: Modifier = Modifier, vm: VideoSearchViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val searches by vm.searches.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.pyusic
    fun submit(q: String = query) { query = q; focus.clearFocus(); keyboard?.hide(); vm.search(q) }
    val request by AppGraph.videoSearchRequest.collectAsStateWithLifecycle()
    LaunchedEffect(request) { request?.let { AppGraph.videoSearchRequest.value = null; submit(it) } }
    LaunchedEffect(Unit) { vm.syncFavorites() }
    LaunchedEffect(vm.list.isScrollInProgress) { if (vm.list.isScrollInProgress) { focus.clearFocus(); keyboard?.hide() } }

    Column(modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.sc_title)) { ModeSwitch() }
        TuiTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin),
            prefix = Glyphs.SEARCH, placeholder = stringResource(R.string.vd_search_hint),
            imeAction = ImeAction.Search, onImeAction = { submit() },
            onClear = { query = ""; vm.clear() },
        )
        Box(Modifier.padding(top = Dimens.Space8))
        when {
            s.query.isEmpty() -> if (searches.isEmpty()) StatusView(StatusKind.Empty, stringResource(R.string.vd_search_idle))
            else LazyColumn {
                item(key = "title") { SectionTitle(stringResource(R.string.sc_recent_panel)) }
                items(searches, key = { it }) { q ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).heightIn(min = Dimens.HistoryRowHeight)
                                .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { submit(q) }
                                .padding(horizontal = Dimens.ScreenMargin),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
                        ) {
                            com.pyusic.app.ui.classic.GlyphText(Glyphs.SEARCH, MaterialTheme.pyusicText.body, colors.dim)
                            Text(q, style = MaterialTheme.pyusicText.body, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.sc_history_remove_cd, q), onClick = { vm.forget(q) })
                    }
                }
                item(key = "clear") {
                    TuiButton(stringResource(R.string.sc_history_clear), onClick = { vm.forget("") }, modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
                }
            }
            s.loading -> SkeletonList(5)
            s.failed -> StatusView(
                StatusKind.Error, stringResource(R.string.sc_error),
                actionLabel = stringResource(R.string.sc_retry), onAction = { vm.search(s.query) },
            )
            s.videos.isEmpty() && s.channels.isEmpty() -> StatusView(StatusKind.Empty, stringResource(R.string.sc_no_results, s.query))
            else -> LazyColumn(state = vm.list, contentPadding = PaddingValues(bottom = Dimens.Space16)) {
                items(s.channels, key = { "c-${it.id}" }) { c -> ChannelCard(c) { vm.setFavorite(c, !c.favorite) } }
                items(s.videos, key = { it.id }) { VideoCard(it) }
                if (s.moreFailed) item(key = "more-failed") {
                    Text(stringResource(R.string.sc_error), style = MaterialTheme.pyusicText.rowSub, color = colors.warning,
                        modifier = Modifier.padding(horizontal = Dimens.ScreenMargin))
                }
                if (s.more) item(key = "more") { LoadMore(s.loadingMore) { vm.loadMore() } }
            }
        }
    }
}
