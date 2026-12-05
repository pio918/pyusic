package com.pyusic.app.ui.search

import com.pyusic.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(val query: String, val tracks: List<Track>) : SearchState
    data class Error(val query: String, val message: String) : SearchState
}

class SearchViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val _state = MutableStateFlow<SearchState>(SearchState.Idle)
    val state: StateFlow<SearchState> = _state.asStateFlow()
    private val _history = MutableStateFlow<List<String>>(emptyList())   // this session only
    val history: StateFlow<List<String>> = _history.asStateFlow()
    private var job: Job? = null

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        _state.value = SearchState.Loading
        _history.update { (listOf(q) + it.filterNot { h -> h.equals(q, true) }).take(8) }
        job = viewModelScope.launch {
            repo.search(q)
                .onSuccess { _state.value = SearchState.Results(q, it) }
                .onFailure { _state.value = SearchState.Error(q, it.message ?: AppGraph.string(R.string.common_network_error)) }
        }
    }

    fun clear() { job?.cancel(); _state.value = SearchState.Idle }
}
