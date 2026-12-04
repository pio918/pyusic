package com.pyusic.app.ui

import androidx.compose.runtime.Stable
import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.StateFlow

/** What a track row / menu can do. Implemented by [AppViewModel]; screens only see this. */
@Stable
interface TrackActions {
    /** Local favorite overrides (id -> is favorite) applied on top of Track.fav, so every list updates at once. */
    val favOverrides: StateFlow<Map<String, Boolean>>
    fun play(tracks: List<Track>, index: Int)
    fun playNext(track: Track)
    fun enqueue(track: Track)
    fun toggleFav(track: Track)
    fun radio(track: Track)
    fun notify(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null)
}

fun Track.isFav(overrides: Map<String, Boolean>): Boolean = overrides[id] ?: fav
