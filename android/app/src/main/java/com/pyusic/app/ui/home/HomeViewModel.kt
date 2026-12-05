package com.pyusic.app.ui.home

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

/** Everything the Home carousels show; each part fills in by itself as it arrives (an empty list hides its carousel). */
data class HomeUi(
    val loaded: Boolean = false,
    /** Most played songs of all time (from the statistics). */
    val top: List<Track> = emptyList(),
    /** Suggestions from Discover (based on favorites and what is playing). */
    val recommended: List<Track> = emptyList(),
    /** Your most listened artist and songs of theirs you have not heard (from a search), to find new music. */
    val artist: String? = null,
    val fromArtist: List<Track> = emptyList(),
    val playlists: List<PlaylistRef> = emptyList(),
)

class HomeViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val prefs = AppGraph.appContext.getSharedPreferences("ui", 0)
    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()

    /** Carousel id -> shown as rows instead of a carousel (remembered between launches). */
    private val _rows = MutableStateFlow(setOf("top", "recommended", "artist", "playlists").filter { prefs.getBoolean("home_rows_$it", false) }.toSet())
    val rows: StateFlow<Set<String>> = _rows.asStateFlow()

    fun toggleRows(id: String) {
        val on = id !in _rows.value
        prefs.edit().putBoolean("home_rows_$id", on).apply()
        _rows.update { if (on) it + id else it - id }
    }

    init {
        load()
        viewModelScope.launch { AppGraph.libraryReloads.collect { load() } }
    }

    fun load() {
        viewModelScope.launch { _ui.update { it.copy(playlists = runCatching { repo.playlists() }.getOrDefault(emptyList())) } }
        viewModelScope.launch {
            val s = repo.statsSummary("all").getOrNull()
            val top = s?.topTracks?.filter { it.plays > 0 }?.map { it.track }.orEmpty()
            _ui.update { it.copy(loaded = true, top = top, artist = s?.topArtists?.firstOrNull()?.name) }
            val artist = s?.topArtists?.firstOrNull()?.name ?: return@launch
            val heard = top.map { it.id }.toSet()
            val found = repo.search(artist).getOrNull().orEmpty().filter { it.id !in heard && !it.dead }.take(12)
            _ui.update { it.copy(fromArtist = found) }
        }
        viewModelScope.launch {
            val r = repo.discover(false, AppGraph.player.state.value.current?.id).getOrNull()
            _ui.update { it.copy(recommended = r?.tracks?.take(12).orEmpty()) }
        }
    }
}
