package com.pyusic.app.data

/**
 * Everything the UI needs from the Python core. All calls are suspend and safe to call from the main thread
 * (the implementation moves work to a background dispatcher). Failures come back as Result.failure with a
 * message fit to show to the user.
 */
interface PyusicRepository {
    suspend fun search(query: String): Result<List<Track>>
    suspend fun radio(trackId: String): Result<List<Track>>
    suspend fun playlist(url: String): Result<PlaylistContent>      // network, falls back to the cached copy
    suspend fun cachedPlaylist(url: String): List<Track>             // instant, may be empty
    suspend fun playlists(): List<PlaylistRef>
    suspend fun addPlaylist(name: String, url: String)
    suspend fun removePlaylist(index: Int)
    suspend fun favorites(): List<Track>
    suspend fun toggleFavorite(track: Track): Boolean                // returns true when it is now a favorite
}
