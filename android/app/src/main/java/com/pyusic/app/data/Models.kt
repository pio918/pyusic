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

data class PlaylistRef(val name: String, val url: String)

data class PlaylistContent(val title: String, val tracks: List<Track>, val stale: Boolean = false)
