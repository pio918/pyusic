package com.pyusic.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.SpotifyProgress
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

data class LibraryUi(
    val playlists: List<PlaylistRef> = emptyList(),
    val favoriteCount: Int = 0,
    val loading: Boolean = true,
    val failed: Boolean = false,
)

/** Discover panel state (design 7.1 and 7.8). */
sealed interface DiscoverUi {
    data object Loading : DiscoverUi
    data class Ready(val tracks: List<Track>, val cachedOffline: Boolean) : DiscoverUi
    data object NoSeeds : DiscoverUi
    data object AllKnown : DiscoverUi
    data object Offline : DiscoverUi
    data object Failed : DiscoverUi
}

/** Sheet shown over the whole window by [LibrarySheets]. */
sealed interface LibrarySheet {
    data object None : LibrarySheet
    data object Add : LibrarySheet
    data object NewPlaylist : LibrarySheet
    data object AddLink : LibrarySheet
    data class Rename(val index: Int, val name: String) : LibrarySheet
    data class Cover(val index: Int, val name: String, val url: String? = null) : LibrarySheet
}

sealed interface AddResult {
    data class Playlist(val name: String) : AddResult
    data class Video(val track: Track) : AddResult
    data class Failed(val message: String) : AddResult
}

/** Activity-scoped: the root composable hosts the sheets, the screen shows the lists; both share this instance. */
class LibraryViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val _ui = MutableStateFlow(LibraryUi())
    val ui: StateFlow<LibraryUi> = _ui.asStateFlow()
    private val _discover = MutableStateFlow<DiscoverUi>(DiscoverUi.Loading)
    val discover: StateFlow<DiscoverUi> = _discover.asStateFlow()
    private val _sheet = MutableStateFlow<LibrarySheet>(LibrarySheet.None)
    val sheet: StateFlow<LibrarySheet> = _sheet.asStateFlow()
    private val _busy = MutableStateFlow(false)
    /** True while a link or a new name is being saved (the sheet shows a loading button). */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** The Spotify import screen: null = hidden. */
    private val _import = MutableStateFlow<SpotifyProgress?>(null)
    val importState: StateFlow<SpotifyProgress?> = _import.asStateFlow()
    private var importJob: kotlinx.coroutines.Job? = null

    /** Reads a Spotify playlist/album, finds each song on YouTube and saves a local playlist, showing 0..100%. */
    private fun startImport(link: String, name: String) {
        _sheet.value = LibrarySheet.None
        _import.value = SpotifyProgress("reading")
        importJob = viewModelScope.launch {
            val poll = launch {
                while (true) {
                    kotlinx.coroutines.delay(400)
                    val p = runCatching { repo.spotifyProgress() }.getOrNull()
                    if (p != null && (p.state == "reading" || p.state == "matching")) _import.value = p
                }
            }
            val r = repo.spotifyImport(link, name)
            poll.cancel()
            _import.value = r.getOrNull() ?: SpotifyProgress("failed", error = r.exceptionOrNull()?.message.orEmpty())
            refresh()
        }
    }

    fun cancelImport() { viewModelScope.launch { repo.spotifyCancel() } }
    fun closeImport() { _import.value = null }

    init {
        refresh(); loadDiscover(false)
        viewModelScope.launch { AppGraph.libraryReloads.drop(1).collect { refresh(); loadDiscover(false) } }
    }

    fun showSheet(s: LibrarySheet) { _sheet.value = s }
    fun closeSheet() { if (!_busy.value) _sheet.value = LibrarySheet.None }

    fun refresh() {
        viewModelScope.launch {
            val p = runCatching { repo.playlists() }
            val f = runCatching { repo.favorites().size }.getOrDefault(0)
            _ui.update { it.copy(playlists = p.getOrDefault(it.playlists), favoriteCount = f, loading = false, failed = p.isFailure) }
        }
    }

    fun loadDiscover(refresh: Boolean) {
        _discover.value = DiscoverUi.Loading
        viewModelScope.launch {
            val now = AppGraph.player.state.value.current?.id
            _discover.value = repo.discover(refresh, now).fold(
                onSuccess = { r ->
                    when {
                        r.tracks.isNotEmpty() -> DiscoverUi.Ready(r.tracks.take(DISCOVER_SHOWN), r.fromCache && r.reason == "network")
                        r.reason == "no_seeds" -> DiscoverUi.NoSeeds
                        r.reason == "network" -> DiscoverUi.Offline
                        else -> DiscoverUi.AllKnown
                    }
                },
                onFailure = { DiscoverUi.Failed },
            )
        }
    }

    /** Creates a local playlist; [onDone] gets the new index or null when the name was refused (empty, duplicate). */
    fun create(name: String, onDone: (Int?) -> Unit) {
        val clean = name.trim()
        _busy.value = true
        viewModelScope.launch {
            val r = repo.createPlaylist(clean)
            _busy.value = false
            if (r.isSuccess) { refresh(); _sheet.value = LibrarySheet.None }
            onDone(r.getOrNull())
        }
    }

    fun rename(index: Int, name: String, onDone: (Boolean) -> Unit) {
        _busy.value = true
        viewModelScope.launch {
            val r = repo.renamePlaylist(index, name.trim())
            _busy.value = false
            if (r.isSuccess) { refresh(); _sheet.value = LibrarySheet.None }
            onDone(r.isSuccess)
        }
    }

    /** Sets the cover of local playlist [index] (see PyusicRepository.setPlaylistCover) and refreshes the list. */
    fun setCover(index: Int, kind: String, ref: String = "", onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val r = repo.setPlaylistCover(index, kind, ref)
            if (r.isSuccess) {
                refresh()
                _sheet.value = LibrarySheet.None
                runCatching {       // forget gallery images that no playlist uses any more
                    com.pyusic.app.data.CoverFiles.prune(AppGraph.appContext, repo.playlists().mapNotNull { it.cover?.file?.takeIf { f -> f.isNotEmpty() } }.toSet())
                }
            }
            onDone(r.isSuccess)
        }
    }

    /** Songs of playlist [index] (a YouTube one: [url], its cached songs), to pick a cover from. */
    suspend fun songsOf(index: Int, url: String? = null): List<Track> =
        if (url != null) repo.cachedPlaylist(url) else repo.localPlaylist(index).getOrDefault(emptyList())

    /** Playlist URL -> saved (name proposed from the title when blank); a single video -> returned to play. */
    fun add(url: String, name: String, onDone: (AddResult) -> Unit) {
        val u = url.trim()
        if (isSpotify(u)) { startImport(u, name.trim()); return }
        _busy.value = true
        viewModelScope.launch {
            val video = videoId(u)
            if (video != null && !u.contains("list=")) {
                _busy.value = false
                _sheet.value = LibrarySheet.None
                onDone(AddResult.Video(Track(id = video, title = AppGraph.string(R.string.lib_video_title, video))))
                return@launch
            }
            var title = name.trim()
            val loaded = repo.playlist(u)
            if (loaded.isFailure && title.isEmpty()) {
                _busy.value = false
                onDone(AddResult.Failed(AppGraph.string(R.string.lib_link_unreachable))); return@launch
            }
            if (title.isEmpty()) title = loaded.getOrNull()?.title?.takeIf { it.isNotBlank() } ?: u
            repo.addPlaylist(title, u)
            refresh()
            _busy.value = false
            _sheet.value = LibrarySheet.None
            onDone(AddResult.Playlist(title))
        }
    }

    /** Tracks of [ref] for Play / Download all; empty list on failure. */
    fun tracksOf(ref: PlaylistRef, onLoaded: (List<Track>?) -> Unit) {
        viewModelScope.launch {
            val tracks = if (ref.isLocal) repo.localPlaylist(ref.index).getOrNull()
            else repo.playlist(ref.url).getOrNull()?.tracks ?: repo.cachedPlaylist(ref.url).ifEmpty { null }
            onLoaded(tracks)
        }
    }

    /** Removes a playlist (local ones keep their tracks aside for Undo); [onDone] gets what is needed to restore it. */
    fun remove(ref: PlaylistRef, onDone: (restore: () -> Unit) -> Unit) {
        viewModelScope.launch {
            val kept = if (ref.isLocal) repo.localPlaylist(ref.index).getOrNull().orEmpty() else emptyList()
            repo.removePlaylist(ref.index)
            refresh()
            onDone { restore(ref, kept) }
        }
    }

    private fun restore(ref: PlaylistRef, kept: List<Track>) {
        viewModelScope.launch {
            if (ref.isLocal) {
                repo.createPlaylist(ref.name).onSuccess { i -> if (kept.isNotEmpty()) repo.addToPlaylist(i, kept) }
            } else repo.addPlaylist(ref.name, ref.url)
            refresh()
        }
    }

    companion object {
        const val DISCOVER_SHOWN = 10
        /** A new link pasted after an old one leaves two in the field: keep the last (the one just added). */
        fun lastLink(u: String): String {
            val i = Regex("""https?://""", RegexOption.IGNORE_CASE).findAll(u).lastOrNull()?.range?.first ?: return u
            return u.substring(i)
        }
        fun isSpotify(u: String) = Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(?:playlist|album)/|spotify:(?:playlist|album):""", RegexOption.IGNORE_CASE).containsMatchIn(u)
        fun isYouTube(u: String) = Regex("""youtube\.com/|youtu\.be/""", RegexOption.IGNORE_CASE).containsMatchIn(u)
        fun videoId(u: String): String? =
            Regex("""(?:youtu\.be/|[?&]v=|/shorts/)([\w-]{11})""").find(u)?.groupValues?.get(1)
    }
}
