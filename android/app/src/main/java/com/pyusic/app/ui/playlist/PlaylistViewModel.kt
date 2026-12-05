package com.pyusic.app.ui.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistUi(
    val title: String,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = true,        // nothing to show yet: skeleton
    val refreshing: Boolean = false,    // cached copy shown, network refresh running
    val stale: Boolean = false,         // offline copy
    val refreshFailed: Boolean = false, // cached copy shown, the refresh failed
    val error: String? = null,          // no cache and the network failed
)

/**
 * One playlist: a saved YouTube playlist (by [url]), a local playlist (by [localIndex]) or the favorites (both null).
 * The mutating functions (local playlists only) are suspend and return a [Result]; the screen shows the messages.
 */
class PlaylistViewModel(private val url: String?, name: String, private val localIndex: Int? = null) : ViewModel() {
    private val repo = AppGraph.repository
    private val _ui = MutableStateFlow(PlaylistUi(name))
    val ui: StateFlow<PlaylistUi> = _ui.asStateFlow()

    init { load() }

    fun load(silent: Boolean = false) {
        viewModelScope.launch {
            if (localIndex != null || url == null) {
                if (!silent) _ui.update { it.copy(loading = true, error = null) }
                val r = if (localIndex != null) repo.localPlaylist(localIndex) else runCatching { repo.favorites() }
                _ui.update {
                    it.copy(tracks = r.getOrDefault(it.tracks.takeIf { silent } ?: emptyList()), loading = false, error = r.exceptionOrNull()?.message)
                }
                return@launch
            }
            val cached = repo.cachedPlaylist(url)
            _ui.update { it.copy(tracks = cached, loading = cached.isEmpty(), refreshing = cached.isNotEmpty(), refreshFailed = false, error = null) }
            repo.playlist(url)
                .onSuccess { c -> _ui.update { it.copy(title = c.title.ifBlank { it.title }, tracks = c.tracks, stale = c.stale, loading = false, refreshing = false) } }
                .onFailure { e ->
                    _ui.update {
                        if (cached.isNotEmpty()) it.copy(stale = true, refreshFailed = true, loading = false, refreshing = false)
                        else it.copy(loading = false, refreshing = false, error = e.message ?: AppGraph.string(R.string.common_network_error))
                    }
                }
        }
    }

    /** Removes the tracks at [positions] (positions in the playlist). Returns how many were removed. */
    suspend fun remove(positions: Collection<Int>): Result<Int> {
        val idx = localIndex ?: return Result.failure(IllegalStateException())
        var n = 0
        for (p in positions.sortedDescending()) {
            val r = repo.removeFromPlaylist(idx, p)
            if (r.isFailure) { load(silent = true); return Result.failure(r.exceptionOrNull()!!) }
            n++
        }
        load(silent = true)
        return Result.success(n)
    }

    suspend fun move(from: Int, to: Int): Result<Unit> {
        val idx = localIndex ?: return Result.failure(IllegalStateException())
        return repo.moveInPlaylist(idx, from, to).also { load(silent = true) }
    }

    suspend fun rename(newName: String): Result<Unit> {
        val idx = localIndex ?: return Result.failure(IllegalStateException())
        val clean = newName.trim()
        if (repo.playlists().any { it.isLocal && it.index != idx && it.name.equals(clean, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException(AppGraph.string(R.string.plc_name_exists)))
        }
        return repo.renamePlaylist(idx, clean).onSuccess { _ui.update { it.copy(title = clean) } }
    }

    suspend fun delete(): Boolean {
        val idx = localIndex ?: return false
        return runCatching { repo.removePlaylist(idx) }.isSuccess
    }

    suspend fun localPlaylists(): List<PlaylistRef> = repo.playlists().filter { it.isLocal }

    suspend fun addTo(playlistIndex: Int, tracks: List<Track>): Result<Int> = repo.addToPlaylist(playlistIndex, tracks)
}
