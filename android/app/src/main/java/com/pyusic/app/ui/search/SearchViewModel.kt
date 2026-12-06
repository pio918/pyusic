package com.pyusic.app.ui.search

import android.net.ConnectivityManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.data.PlaylistHit
import com.pyusic.app.data.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(val query: String, val tracks: List<Track>, val albums: List<PlaylistHit> = emptyList()) : SearchState
    data class Error(val query: String, val message: String, val offline: Boolean = false) : SearchState
}

private const val MAX_HISTORY = 20

class SearchViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val _state = MutableStateFlow<SearchState>(SearchState.Idle)
    val state: StateFlow<SearchState> = _state.asStateFlow()
    private val _history = MutableStateFlow<List<String>>(emptyList())   // persistent: settings["search_history"]
    val history: StateFlow<List<String>> = _history.asStateFlow()
    private var job: Job? = null
    private var cleared: List<String>? = null

    init { viewModelScope.launch { _history.value = runCatching { repo.searchHistory() }.getOrDefault(emptyList()).take(MAX_HISTORY) } }

    private fun online(): Boolean {
        val cm = AppGraph.appContext.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun saveHistory(items: List<String>) {
        _history.value = items
        viewModelScope.launch { runCatching { repo.setSearchHistory(items) } }
    }

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        saveHistory((listOf(q) + _history.value.filterNot { it.equals(q, true) }).take(MAX_HISTORY))
        if (!online()) {
            _state.value = SearchState.Error(q, AppGraph.string(R.string.sc_offline), offline = true)
            return
        }
        _state.value = SearchState.Loading
        job = viewModelScope.launch {
            // albums and playlists load alongside the songs; they only fill in a section, never hold the songs back
            val albums = async { repo.searchPlaylists(q) }
            repo.search(q)
                .onSuccess {
                    _state.value = SearchState.Results(q, it)
                    val a = albums.await()
                    (_state.value as? SearchState.Results)?.let { cur -> if (cur.query == q) _state.value = cur.copy(albums = a) }
                }
                .onFailure { _state.value = SearchState.Error(q, it.message ?: AppGraph.string(R.string.common_network_error), offline = !online()) }
        }
    }

    fun clear() { job?.cancel(); _state.value = SearchState.Idle }

    fun removeFromHistory(item: String) = saveHistory(_history.value.filterNot { it == item })

    /** Empties the history; [undoClear] puts it back. */
    fun clearHistory() { cleared = _history.value; saveHistory(emptyList()) }
    fun undoClear() { cleared?.let { saveHistory(it) }; cleared = null }
}
