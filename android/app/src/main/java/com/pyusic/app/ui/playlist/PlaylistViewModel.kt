package com.pyusic.app.ui.playlist

import com.pyusic.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistUi(
    val title: String,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = true,      // nothing to show yet: skeleton
    val refreshing: Boolean = false,  // cached copy shown, network refresh running
    val stale: Boolean = false,       // offline copy
    val error: String? = null,        // no cache and the network failed
)

/** One saved playlist (by [url]) or the favorites ([url] == null). */
class PlaylistViewModel(private val url: String?, name: String) : ViewModel() {
    private val repo = AppGraph.repository
    private val _ui = MutableStateFlow(PlaylistUi(name))
    val ui: StateFlow<PlaylistUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            if (url == null) {
                _ui.update { it.copy(loading = true, error = null) }
                val favs = runCatching { repo.favorites() }
                _ui.update { it.copy(tracks = favs.getOrDefault(emptyList()), loading = false, error = favs.exceptionOrNull()?.message) }
                return@launch
            }
            val cached = repo.cachedPlaylist(url)
            _ui.update { it.copy(tracks = cached, loading = cached.isEmpty(), refreshing = cached.isNotEmpty(), error = null) }
            repo.playlist(url)
                .onSuccess { c -> _ui.update { it.copy(title = c.title.ifBlank { it.title }, tracks = c.tracks, stale = c.stale, loading = false, refreshing = false) } }
                .onFailure { e ->
                    _ui.update {
                        if (cached.isNotEmpty()) it.copy(stale = true, loading = false, refreshing = false)
                        else it.copy(loading = false, refreshing = false, error = e.message ?: AppGraph.string(R.string.common_network_error))
                    }
                }
        }
    }
}
