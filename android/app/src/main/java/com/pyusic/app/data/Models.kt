package com.pyusic.app.data

/** A YouTube track as the Python core describes it (see pyusic/core/api.py). */
data class Track(
    val id: String,
    val title: String,
    val channel: String = "",
    val durationSec: Int = 0,
    val topic: Boolean = false,   // auto-generated "Artist - Topic" channel: the official audio
    val fav: Boolean = false,
    val dead: Boolean = false,    // failed for good (private, removed, region): shown greyed, skipped
) {
    /** Cover image URL (no network call needed to build it): 1280x720, 16:9, no black bars. May 404 for old videos. */
    val coverUrl: String get() = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"

    /** Fallback when maxresdefault is missing: 480x360, 4:3 with black bars (CoverImage crops and zooms it). */
    val coverFallbackUrl: String get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
}

/** A library playlist: remote (YouTube [url]) or local (made in the app: [kind] "local", [url] empty, [count] tracks). */
/** What to draw for a local playlist: [kind] "none", "file" (image [file] in the app's covers folder) or "tracks" (1 cover or a 2x2 grid of [tracks]; also the fallback for "file"). */
data class PlaylistCover(val kind: String, val file: String, val tracks: List<Track>)

data class PlaylistRef(val name: String, val url: String, val kind: String = "remote", val index: Int = -1, val count: Int? = null, val cover: PlaylistCover? = null) {
    val isLocal: Boolean get() = kind == "local"
}

/** Result of asking for suggestions: [reason] explains an empty list ("no_seeds", "network", "all_known"). */
data class DiscoverResult(val tracks: List<Track>, val reason: String? = null, val fromCache: Boolean = false)

/** State of the downloaded yt-dlp: [active] is the downloaded version, [bundled] the one inside the APK. */
data class YtdlpStatus(
    val bundled: String, val active: String?, val inUse: String?, val auto: Boolean,
    val restartNeeded: Boolean, val checkedAt: Double?, val lastError: String?,
)

data class DownloadProgress(val done: Int, val failed: Int, val total: Int, val running: Boolean)
/** A song of an imported playlist worth a look: [state] "missing" (nothing found) or "unsure" ([video] = the doubtful match). */
data class ReviewItem(val state: String, val title: String, val artists: String, val query: String, val video: String = "")

/** Progress of a Spotify import ([state]: reading | matching | done | failed). */
data class SpotifyProgress(
    val state: String, val done: Int = 0, val total: Int = 0, val found: Int = 0, val name: String = "",
    val index: Int = -1, val missing: List<String> = emptyList(), val unsure: List<String> = emptyList(), val error: String = "", val limited: Boolean = false, val repeated: Int = 0,
) {
    /** 0..100 for the progress screen: reading counts as 0, finished as 100. */
    val percent: Int get() = when {
        state == "done" -> 100
        total <= 0 -> 0
        else -> (done * 100 / total).coerceIn(0, 99)
    }
}

data class DownloadsInfo(val bytes: Long, val count: Int)

/** A track kept offline, with the size of its file in bytes. */
/** An album or playlist found by a search; [official] = the artist's own album. */
data class PlaylistHit(val title: String, val channel: String, val url: String, val official: Boolean)

data class DownloadedTrack(val track: Track, val bytes: Long)

data class PlaylistContent(val title: String, val tracks: List<Track>, val stale: Boolean = false)

/** What a backup file holds (shown before importing). */
data class BackupSummary(val playlists: Int, val localPlaylists: Int, val tracks: Int, val favorites: Int, val exportedAt: Double, val statsPlays: Int = 0)
data class BackupFile(val name: String, val text: String, val summary: BackupSummary)
data class BackupResult(val playlistsAdded: Int, val favoritesAdded: Int, val safetyCopy: String, val statsAdded: Int = 0)

data class StatGenre(val name: String?, val ms: Long, val plays: Int)
data class GenreSync(val resolved: Int, val notFound: Int, val pending: Int, val stopped: Boolean)
data class StatArtist(val name: String, val ms: Long, val plays: Int, val genre: String? = null)
data class StatTrack(val track: Track, val ms: Long, val plays: Int)
/** Listening statistics for one period ("today", "week", "month", "year", "all"); the totals are all-time. */
data class StatsSummary(
    val period: String, val ms: Long, val plays: Int, val daysActive: Int,
    val topArtists: List<StatArtist>, val topTracks: List<StatTrack>,
    /** Listening ms of the last 14 days, oldest first. */
    val series: List<Long>, val totalMs: Long, val totalPlays: Int, val firstTs: Double, val streak: Int, val bestHour: Int?,
    /** Minutes per genre (name null = unknown); null when "look up genres online" is off. */
    val genres: List<StatGenre>?, val genresOnline: Boolean,
    /** Most listened artist of the current calendar month, or null. */
    val artistMonth: StatArtist? = null,
)
