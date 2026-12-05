package com.pyusic.app.ui.library

import com.pyusic.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUi(
    val playlists: List<PlaylistRef> = emptyList(),
    val favoriteCount: Int = 0,
    val loading: Boolean = true,
)

sealed interface AddResult {
    data class Playlist(val name: String) : AddResult
    data class Video(val track: Track) : AddResult
    data class Failed(val message: String) : AddResult
}

class LibraryViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val _ui = MutableStateFlow(LibraryUi())
    val ui: StateFlow<LibraryUi> = _ui.asStateFlow()
    private val _adding = MutableStateFlow(false)
    val adding: StateFlow<Boolean> = _adding.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val p = repo.playlists()
            _ui.update { it.copy(playlists = p, loading = false) }
            val f = runCatching { repo.favorites().size }.getOrDefault(0)
            _ui.update { it.copy(favoriteCount = f) }
        }
    }

    /** Playlist URL -> saved (name proposed from the title when blank); a single video -> returned to play. */
    fun add(url: String, name: String, onDone: (AddResult) -> Unit) {
        val u = url.trim()
        _adding.value = true
        viewModelScope.launch {
            val video = videoId(u)
            if (video != null && !u.contains("list=")) {
                _adding.value = false
                onDone(AddResult.Video(Track(id = video, title = AppGraph.string(R.string.library_video_title, video))))
                return@launch
            }
            var title = name.trim()
            val loaded = repo.playlist(u)
            if (loaded.isFailure && title.isEmpty()) {
                _adding.value = false
                onDone(AddResult.Failed(loaded.exceptionOrNull()?.message ?: AppGraph.string(R.string.library_playlist_unreachable))); return@launch
            }
            if (title.isEmpty()) title = loaded.getOrNull()?.title?.takeIf { it.isNotBlank() } ?: u
            repo.addPlaylist(title, u)
            refresh()
            _adding.value = false
            onDone(AddResult.Playlist(title))
        }
    }

    fun remove(index: Int, onDone: (PlaylistRef) -> Unit) {
        val ref = _ui.value.playlists.getOrNull(index) ?: return
        viewModelScope.launch { repo.removePlaylist(index); refresh(); onDone(ref) }
    }

    fun restore(ref: PlaylistRef) { viewModelScope.launch { repo.addPlaylist(ref.name, ref.url); refresh() } }

    companion object {
        fun isYouTube(u: String) = Regex("""youtube\.com/|youtu\.be/""", RegexOption.IGNORE_CASE).containsMatchIn(u)
        fun videoId(u: String): String? =
            Regex("""(?:youtu\.be/|[?&]v=|/shorts/)([\w-]{11})""").find(u)?.groupValues?.get(1)
    }
}
