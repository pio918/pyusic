package com.pyusic.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.StatsSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

val STAT_PERIODS = listOf("today", "week", "month", "year", "all")

data class StatsUi(val period: String = "week", val summary: StatsSummary? = null, val loading: Boolean = true, val failed: Boolean = false)

class StatsViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val _ui = MutableStateFlow(StatsUi())
    val ui: StateFlow<StatsUi> = _ui.asStateFlow()

    init { load("week") }

    fun load(period: String = _ui.value.period) {
        _ui.value = _ui.value.copy(period = period, loading = _ui.value.summary == null, failed = false)
        viewModelScope.launch {
            repo.statsSummary(period)
                .onSuccess {
                    if (_ui.value.period == period) _ui.value = StatsUi(period, it, loading = false)
                    if (it.genresOnline) viewModelScope.launch {          // fill in missing genres in the background, then refresh once
                        if (com.pyusic.app.data.GenreSyncRunner.run() > 0) {
                            repo.statsSummary(period).onSuccess { s2 -> if (_ui.value.period == period) _ui.value = StatsUi(period, s2, loading = false) }
                        }
                    }
                }
                .onFailure { if (_ui.value.period == period) _ui.value = _ui.value.copy(loading = false, failed = true) }
        }
    }

    /** Saves the user's own genre for [artist] (empty = look it up again), then refreshes. */
    fun setGenre(artist: String, genre: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = repo.genreSet(artist, genre).isSuccess
            if (ok) load()
            onDone(ok)
        }
    }

    /** Removes one track or artist from the statistics, then reloads them. */
    fun remove(kind: String, key: String, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val n = runCatching { repo.statsRemove(kind, key) }.getOrDefault(0)
            load()
            onDone(n)
        }
    }

    fun clear(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { repo.statsClear() }
            _ui.value = StatsUi(_ui.value.period, null, loading = true)
            load()
            onDone()
        }
    }
}
