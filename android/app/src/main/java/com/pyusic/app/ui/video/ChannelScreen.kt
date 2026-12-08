package com.pyusic.app.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.R
import com.pyusic.app.ui.components.SkeletonList
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.video.ChannelItem
import com.pyusic.app.video.VideoData
import com.pyusic.app.video.VideoEngine
import com.pyusic.app.video.VideoItem
import com.pyusic.app.video.VideoNav
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChannelState(
    val channel: ChannelItem, val videos: List<VideoItem> = emptyList(), val loading: Boolean = false,
    val failed: Boolean = false, val more: Boolean = false, val next: Int = 0,
)

class ChannelViewModel : ViewModel() {
    val state = MutableStateFlow<ChannelState?>(null)
    var list = LazyListState()
        private set

    fun open(c: ChannelItem) {
        if (state.value?.channel?.id == c.id && state.value?.failed == false) { syncFavorite(); return }
        list = LazyListState()
        state.value = ChannelState(c)
        loadMore()
    }

    fun loadMore() {
        val s = state.value ?: return
        if (s.loading) return
        state.value = s.copy(loading = true, failed = false)
        viewModelScope.launch {
            val page = runCatching { VideoData.channel(s.channel.id, s.next) }.getOrNull()
            state.update { now ->
                if (now == null || now.channel.id != s.channel.id) now          // another channel was opened meanwhile
                else if (page == null) now.copy(loading = false, failed = true)
                else {
                    val seen = now.videos.mapTo(HashSet()) { it.id }
                    val found = page.channel ?: now.channel
                    now.copy(
                        // what the caller already knew (name, picture, subscribers) fills the gaps of the page
                        channel = found.copy(
                            name = found.name.ifBlank { now.channel.name }, avatar = found.avatar.ifBlank { now.channel.avatar },
                            followers = if (found.followers > 0) found.followers else now.channel.followers,
                        ),
                        videos = now.videos + page.videos.filterNot { it.id in seen },
                        more = page.more, next = page.next, loading = false,
                    )
                }
            }
        }
    }

    /** The mark may have been changed on another screen while this channel was loaded. */
    private fun syncFavorite() {
        viewModelScope.launch {
            val favorites = runCatching { VideoData.shelf().channels }.getOrNull() ?: return@launch
            state.update { s -> s?.copy(channel = s.channel.copy(favorite = favorites.any { it.id == s.channel.id })) }
        }
    }

    fun toggleFavorite() {
        val c = state.value?.channel ?: return
        val on = !c.favorite
        state.update { it?.copy(channel = it.channel.copy(favorite = on)) }
        viewModelScope.launch { VideoData.setFavorite(c, on); VideoEngine.shelfChanges.value++ }
    }
}

/** A channel as on YouTube: its picture and name, the favorite button, then its latest videos a page at a time. */
@Composable
fun ChannelScreen(target: ChannelItem, modifier: Modifier = Modifier, vm: ChannelViewModel = viewModel()) {
    LaunchedEffect(target.id) { vm.open(target) }
    BackHandler { VideoNav.close() }
    val s = vm.state.collectAsStateWithLifecycle().value?.takeIf { it.channel.id == target.id } ?: ChannelState(target, loading = true)
    val colors = MaterialTheme.pyusic
    val c = s.channel
    Column(modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = Dimens.HeaderHeight), verticalAlignment = Alignment.CenterVertically) {
            TuiGlyphButton(Glyphs.BACK, stringResource(R.string.cd_back), onClick = { VideoNav.close() })
            Text(c.name, style = MaterialTheme.pyusicText.rowTitle, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = Dimens.ScreenMargin).semantics { heading() })
        }
        LazyColumn(state = vm.list, contentPadding = PaddingValues(bottom = Dimens.Space16)) {
            item(key = "head") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.Space16),
                ) {
                    ChannelAvatar(c, 72.dp)
                    Column {
                        if (c.followers > 0) Text(stringResource(R.string.vd_followers, compact(c.followers)), style = MaterialTheme.pyusicText.rowSub, color = colors.dim,
                            modifier = Modifier.padding(bottom = Dimens.Space4))
                        FavoriteButton(c.favorite, { vm.toggleFavorite() })
                    }
                }
            }
            item(key = "title") { SectionTitle(stringResource(R.string.vd_latest)) }
            items(s.videos, key = { it.id }) { VideoRow(it, showChannel = false) }
            when {
                s.videos.isEmpty() && s.loading -> item(key = "loading") { SkeletonList(5) }
                s.failed -> item(key = "failed") {
                    StatusView(StatusKind.Error, stringResource(R.string.vd_channel_failed), actionLabel = stringResource(R.string.sc_retry), onAction = { vm.loadMore() })
                }
                s.videos.isEmpty() -> item(key = "empty") { StatusView(StatusKind.Empty, stringResource(R.string.vd_channel_empty)) }
                s.more -> item(key = "more") { LoadMore(s.loading) { vm.loadMore() } }
            }
        }
    }
}
