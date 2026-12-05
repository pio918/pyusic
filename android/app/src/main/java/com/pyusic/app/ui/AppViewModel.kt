package com.pyusic.app.ui

import com.pyusic.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.Track
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class Tab { Library, Search }

/** A library detail page: a saved playlist, or the favorites when [url] is null. */
data class Detail(val name: String, val url: String?)

data class UiMessage(val text: String, val actionLabel: String? = null, val onAction: (() -> Unit)? = null)

/** Activity-wide state: navigation, snackbar messages, favorites and the track actions shared by all screens. */
class AppViewModel : ViewModel(), TrackActions {
    private val repo = AppGraph.repository
    private val player = AppGraph.player

    val tab = MutableStateFlow(Tab.Library)
    val detail = MutableStateFlow<Detail?>(null)
    val nowPlayingOpen = MutableStateFlow(false)

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _fav = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    override val favOverrides: StateFlow<Map<String, Boolean>> = _fav.asStateFlow()

    val streamMode = MutableStateFlow("auto")

    fun setStreamMode(mode: String) {
        streamMode.value = mode
        viewModelScope.launch { repo.setStreamMode(mode) }
    }

    init {
        viewModelScope.launch { streamMode.value = runCatching { repo.streamMode() }.getOrDefault("auto") }
        // the service posts short notices (skipped track...): show them once, then clear
        viewModelScope.launch {
            player.state.map { it.message }.filterNotNull().distinctUntilChanged().collect {
                notify(it); player.clearMessage()
            }
        }
    }

    override fun notify(text: String, actionLabel: String?, onAction: (() -> Unit)?) {
        _messages.trySend(UiMessage(text, actionLabel, onAction))
    }

    override fun play(tracks: List<Track>, index: Int) = player.playQueue(tracks, index)

    override fun playNext(track: Track) { player.enqueue(track, true); notify(AppGraph.string(R.string.app_added_next)) }
    override fun enqueue(track: Track) { player.enqueue(track, false); notify(AppGraph.string(R.string.app_added_queue)) }

    override fun toggleFav(track: Track) {
        val before = track.isFav(_fav.value)
        _fav.update { it + (track.id to !before) }      // optimistic
        viewModelScope.launch {
            val now = runCatching { repo.toggleFavorite(track.copy(fav = before)) }.getOrNull()
            if (now == null) { _fav.update { it + (track.id to before) }; notify(AppGraph.string(R.string.app_favorite_failed)) }
            else _fav.update { it + (track.id to now) }
        }
    }

    override fun radio(track: Track) {
        notify(AppGraph.string(R.string.app_radio_starting))
        viewModelScope.launch {
            repo.radio(track.id)
                .onSuccess { if (it.isEmpty()) notify(AppGraph.string(R.string.app_radio_empty)) else player.playQueue(it, 0) }
                .onFailure { notify(it.message ?: AppGraph.string(R.string.app_radio_unavailable)) }
        }
    }

    fun selectTab(t: Tab) {
        if (t == tab.value && t == Tab.Library) detail.value = null
        tab.value = t
    }
}
