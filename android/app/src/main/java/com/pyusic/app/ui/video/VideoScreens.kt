package com.pyusic.app.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.ui.components.SkeletonList
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.library.ScreenHeader
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.isClassicStyle
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiTextField
import com.pyusic.app.ui.tui.rememberTuiIndication
import com.pyusic.app.video.VideoData
import com.pyusic.app.video.VideoEngine
import com.pyusic.app.video.VideoItem
import com.pyusic.app.video.VideoShelf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 16:9 thumbnail with the duration in a corner and, for a video left halfway, how far it got. */
@Composable
fun VideoThumbnail(v: VideoItem, modifier: Modifier = Modifier, showDuration: Boolean = true) {
    val colors = MaterialTheme.pyusic
    val classic = isClassicStyle()
    val shape = pyusicShape(if (classic) 10.dp else 8.dp)
    Box(modifier.clip(shape).background(colors.panelDark).let { if (classic) it else it.border(1.dp, colors.frame, shape) }) {
        AsyncImage(model = v.thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (showDuration && v.durationSec > 0) Text(
            formatTime(v.durationSec.toLong()), style = MaterialTheme.pyusicText.label, color = Color.White, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.75f), pyusicShape(4.dp)).padding(horizontal = 4.dp),
        )
        val done = if (v.finished) 1f else if (v.durationSec > 0) v.positionSec.toFloat() / v.durationSec else 0f
        if (done > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.6f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(done.coerceIn(0f, 1f)).background(colors.accent))
        }
    }
}

@Composable
private fun VideoRow(v: VideoItem, onRemove: (() -> Unit)? = null) {
    val colors = MaterialTheme.pyusic
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoEngine.play(v) }
                .padding(start = Dimens.ScreenMargin, end = Dimens.Space4, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
        ) {
            VideoThumbnail(v, Modifier.size(width = 128.dp, height = 72.dp))
            Column(Modifier.weight(1f)) {
                Text(v.title, style = MaterialTheme.pyusicText.rowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val views = if (v.views > 0) stringResource(R.string.vd_views, compact(v.views)) else null
                Text(
                    listOfNotNull(v.channel.takeIf { it.isNotBlank() }, views).joinToString(" ${Glyphs.SEPARATOR} "),
                    style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onRemove != null) TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.vd_remove_cd, v.title), onClick = onRemove)
    }
}

private fun compact(n: Long): String = android.icu.text.CompactDecimalFormat
    .getInstance(java.util.Locale.getDefault(), android.icu.text.CompactDecimalFormat.CompactStyle.SHORT).format(n)

@Composable
private fun SectionTitle(text: String) {
    val classic = isClassicStyle()
    Text(
        text, style = MaterialTheme.pyusicText.rowTitle, fontWeight = if (classic) FontWeight.Bold else null,
        color = if (classic) MaterialTheme.colorScheme.onBackground else MaterialTheme.pyusic.accent,
        modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8).semantics { heading() },
    )
}

/** Video home: what was left halfway, then everything watched, newest first. */
@Composable
fun VideoHomeScreen(modifier: Modifier = Modifier) {
    var shelf by remember { mutableStateOf<VideoShelf?>(null) }
    var reloads by remember { mutableStateOf(0) }
    val changes by VideoEngine.shelfChanges.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(changes, reloads) { shelf = runCatching { VideoData.shelf() }.getOrNull() ?: VideoShelf() }
    val recent = shelf?.recent.orEmpty()
    val halfway = recent.filter { it.positionSec > 0 }
    val others = recent.filter { it.positionSec == 0 }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Dimens.Space16)) {
        item(key = "header") { ScreenHeader(stringResource(R.string.home_title)) { ModeSwitch() } }
        if (shelf != null && recent.isEmpty()) item(key = "empty") {
            StatusView(StatusKind.Empty, stringResource(R.string.vd_home_empty))
        }
        if (halfway.isNotEmpty()) item(key = "h-title") { SectionTitle(stringResource(R.string.vd_continue)) }
        items(halfway, key = { "h-${it.id}" }) { v -> VideoRow(v) { scope.launch { VideoData.remove(v.id); reloads++ } } }
        if (others.isNotEmpty()) item(key = "r-title") { SectionTitle(stringResource(R.string.vd_recent)) }
        items(others, key = { "r-${it.id}" }) { v -> VideoRow(v) { scope.launch { VideoData.remove(v.id); reloads++ } } }
    }
}

sealed interface VideoSearchState {
    data object Idle : VideoSearchState
    data object Loading : VideoSearchState
    data class Results(val query: String, val videos: List<VideoItem>) : VideoSearchState
    data class Failed(val query: String, val message: String) : VideoSearchState
}

class VideoSearchViewModel : ViewModel() {
    val state = MutableStateFlow<VideoSearchState>(VideoSearchState.Idle)
    val searches = MutableStateFlow<List<String>>(emptyList())
    private var job: Job? = null

    init { refresh() }

    private fun refresh() { viewModelScope.launch { searches.value = runCatching { VideoData.shelf().searches }.getOrDefault(emptyList()) } }

    fun search(query: String) {
        if (query.isBlank()) return
        job?.cancel()
        state.value = VideoSearchState.Loading
        job = viewModelScope.launch {
            state.value = try {
                VideoSearchState.Results(query, VideoData.search(query.trim()))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                VideoSearchState.Failed(query, e.message.orEmpty())
            }
            refresh()
        }
    }

    fun clear() { job?.cancel(); state.value = VideoSearchState.Idle }

    fun forget(query: String) { viewModelScope.launch { VideoData.removeSearch(query); refresh() } }
}

@Composable
fun VideoSearchScreen(modifier: Modifier = Modifier, vm: VideoSearchViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val searches by vm.searches.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.pyusic
    fun submit(q: String = query) { query = q; focus.clearFocus(); keyboard?.hide(); vm.search(q) }
    val request by AppGraph.videoSearchRequest.collectAsStateWithLifecycle()
    LaunchedEffect(request) { request?.let { AppGraph.videoSearchRequest.value = null; submit(it) } }

    Column(modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.sc_title)) { ModeSwitch() }
        TuiTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin),
            prefix = Glyphs.SEARCH, placeholder = stringResource(R.string.vd_search_hint),
            imeAction = ImeAction.Search, onImeAction = { submit() },
            onClear = { query = ""; vm.clear() },
        )
        Box(Modifier.padding(top = Dimens.Space8))
        when (val s = state) {
            VideoSearchState.Idle -> if (searches.isEmpty()) StatusView(StatusKind.Empty, stringResource(R.string.vd_search_idle))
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
            VideoSearchState.Loading -> SkeletonList(5)
            is VideoSearchState.Failed -> StatusView(
                StatusKind.Error, stringResource(R.string.sc_error),
                actionLabel = stringResource(R.string.sc_retry), onAction = { vm.search(s.query) },
            )
            is VideoSearchState.Results ->
                if (s.videos.isEmpty()) StatusView(StatusKind.Empty, stringResource(R.string.sc_no_results, s.query))
                else LazyColumn(contentPadding = PaddingValues(bottom = Dimens.Space16)) { items(s.videos, key = { it.id }) { VideoRow(it) } }
        }
    }
}
