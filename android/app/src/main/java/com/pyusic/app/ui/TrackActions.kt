package com.pyusic.app.ui

import androidx.compose.runtime.Stable
import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.StateFlow

/** What a track row / menu can do. Implemented by [AppViewModel]; screens only see this. */
@Stable
interface TrackActions {
    /** Local favorite overrides (id -> is favorite) applied on top of Track.fav, so every list updates at once. */
    val favOverrides: StateFlow<Map<String, Boolean>>

    /**
     * Download state per track id as the core reports it: `absent | queued | downloading | done | error` (a missing id
     * means "not asked yet", treat as absent). Only ids passed to [watchDownloads] are kept fresh (TrackRow does it itself).
     */
    val downloadStates: StateFlow<Map<String, String>>

    fun play(tracks: List<Track>, index: Int)
    fun playNext(track: Track)
    fun enqueue(track: Track)
    fun toggleFav(track: Track)
    fun radio(track: Track)
    /** Hide the track's channel from search, Discover and Home (undo from the snackbar, or from Settings). */
    fun blockChannel(track: Track)
    fun notify(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null)

    /** Opens the "Add to playlist" sheet for [track] (shown by `SheetHost`, see AppViewModel.addToPlaylistTarget). */
    fun addToPlaylist(track: Track)

    /** Starts an offline download (foreground service) of one track / of all the given tracks. Dead tracks are skipped. */
    fun download(track: Track)
    fun downloadPlaylist(tracks: List<Track>)

    /** Deletes the downloaded file of [track] (it stays in its playlists). */
    fun removeDownload(track: Track)

    /** Asks for the download state of these ids (batched and debounced); the answer arrives in [downloadStates]. */
    fun watchDownloads(ids: Collection<String>)
}

fun Track.isFav(overrides: Map<String, Boolean>): Boolean = overrides[id] ?: fav
