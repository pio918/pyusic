package com.pyusic.app.data

/**
 * Everything the UI needs from the Python core. All calls are suspend and safe to call from the main thread
 * (the implementation moves work to a background dispatcher). Failures come back as Result.failure with a
 * message fit to show to the user.
 */
data class ResumeData(val tracks: List<Track>, val index: Int, val positionMs: Long)

interface PyusicRepository {
    /** The queue and position saved by the playback service, or null on a first run. */
    suspend fun resume(): ResumeData?
    suspend fun search(query: String): Result<List<Track>>
    /** The same search with more candidates than [asked]; returns them with the number to pass next time. */
    suspend fun searchMore(query: String, asked: Int): Result<Pair<List<Track>, Int>>
    /** Albums and playlists matching the query; empty on any trouble. */
    suspend fun searchPlaylists(query: String): List<PlaylistHit>
    suspend fun searchOnline(): Boolean
    suspend fun setSearchOnline(enabled: Boolean)
    suspend fun blockedChannels(): List<String>
    suspend fun blockChannel(name: String): List<String>
    suspend fun unblockChannel(name: String): List<String>
    suspend fun radio(trackId: String): Result<List<Track>>
    suspend fun playlist(url: String): Result<PlaylistContent>      // network, falls back to the cached copy
    suspend fun cachedPlaylist(url: String): List<Track>             // instant, may be empty
    suspend fun playlists(): List<PlaylistRef>
    suspend fun addPlaylist(name: String, url: String)

    // ---- Spotify import ----
    /** Blocking until the playlist is saved: run it in its own coroutine and poll [spotifyProgress]. Result = final progress. */
    suspend fun spotifyImport(link: String, name: String): Result<SpotifyProgress>
    suspend fun spotifyProgress(): SpotifyProgress
    suspend fun spotifyCancel()
    /** Songs of an imported playlist that were not found or may be the wrong version. */
    suspend fun playlistReview(index: Int): List<ReviewItem>
    suspend fun playlistReviewDone(index: Int, query: String)

    // ---- local playlists (made in the app) ----
    suspend fun createPlaylist(name: String): Result<Int>
    /** [kind] collage (re-rolls the random pick) | track ([ref] = track id) | file ([ref] = saved file name) | none. */
    suspend fun setPlaylistCover(index: Int, kind: String, ref: String = ""): Result<Unit>
    suspend fun renamePlaylist(index: Int, name: String): Result<Unit>
    suspend fun addToPlaylist(index: Int, tracks: List<Track>): Result<Int>     // returns how many were new
    suspend fun removeFromPlaylist(index: Int, position: Int): Result<Unit>
    suspend fun moveInPlaylist(index: Int, from: Int, to: Int): Result<Unit>
    suspend fun localPlaylist(index: Int): Result<List<Track>>

    // ---- discovery ----
    suspend fun discover(refresh: Boolean = false, nowPlayingId: String? = null): Result<DiscoverResult>

    // ---- yt-dlp self-update ----
    suspend fun ytdlpStatus(): YtdlpStatus
    suspend fun ytdlpUpdate(force: Boolean): Result<Boolean>                    // true when a newer version was installed
    suspend fun setYtdlpAuto(enabled: Boolean)

    // ---- offline downloads ----
    suspend fun downloadStates(ids: List<String>): Map<String, String>          // absent|queued|downloading|done|error
    suspend fun downloadProgress(): DownloadProgress
    suspend fun downloadsInfo(): DownloadsInfo
    /** Tracks kept offline (newest first) with their file size. */
    suspend fun downloadsList(): List<DownloadedTrack>
    /** Setting `downloads_wifi_only` (default true): the download service should wait for Wi-Fi. */
    suspend fun downloadsWifiOnly(): Boolean
    suspend fun setDownloadsWifiOnly(enabled: Boolean)
    /** Copy every finished download to the public Download folder too. */
    suspend fun exportDownloads(): Boolean
    suspend fun setExportDownloads(enabled: Boolean)
    /** Where a downloaded track is on disk and its title, or null. */
    suspend fun downloadFile(id: String): Pair<String, String>?
    suspend fun statsSummary(period: String): Result<StatsSummary>
    /** Sets the user's own genre for [artist]; an empty [genre] removes the correction. */
    suspend fun genreSet(artist: String, genre: String): Result<Unit>
    /** Deletes ALL user data (library, downloads, statistics, genres, caches). */
    suspend fun wipeAll(): Result<Unit>
    suspend fun statsClear()
    /** Forget listening done by mistake: [kind] "track" (video id) or "artist" (name). Returns how many events were removed. */
    suspend fun statsRemove(kind: String, key: String): Int
    suspend fun genresOnline(): Boolean
    suspend fun setGenresOnline(enabled: Boolean)
    /** Looks up the genre of a few heard artists that are not cached yet (needs the network). */
    suspend fun genresResolve(limit: Int): Result<GenreSync>

    /** Backup of the user's data as JSON text; the caller writes it to the file the user picked. */
    suspend fun backupExport(): Result<BackupFile>
    suspend fun backupInspect(text: String): Result<BackupSummary>
    /** [mode] is "merge" or "replace". */
    suspend fun backupImport(text: String, mode: String): Result<BackupResult>
    /** Epoch seconds of the last export, 0 when never. */
    suspend fun lastBackup(): Double
    suspend fun backupReminder(): Boolean
    suspend fun setBackupReminder(enabled: Boolean)
    suspend fun removeDownload(id: String)
    suspend fun removeAllDownloads()
    suspend fun removePlaylist(index: Int)
    suspend fun favorites(): List<Track>
    suspend fun toggleFavorite(track: Track): Boolean                // returns true when it is now a favorite

    /** "auto" and "hls" play HLS (AAC); "opus" prefers the direct Opus file. Applies from tracks queued afterwards. */
    suspend fun streamMode(): String
    suspend fun setStreamMode(mode: String)

    /** Theme id (`mocha`, `tokyo-night`, `gruvbox`, `nord`, `rose-pine`, `latte`), setting key `theme`. */
    suspend fun theme(): String
    suspend fun setTheme(id: String)

    /** Search history (setting key `search_history`, newest first, strings). */
    suspend fun searchHistory(): List<String>
    suspend fun setSearchHistory(items: List<String>)
}
