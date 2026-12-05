package com.pyusic.app.playback

import com.pyusic.app.data.Track
import kotlinx.coroutines.flow.StateFlow

enum class RepeatMode { OFF, ALL, ONE }

/** What the UI shows about playback. Position is updated about once a second while playing. */
data class PlayerState(
    val current: Track? = null,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,                 // position of `current` in `queue`
    val isPlaying: Boolean = false,
    val loading: Boolean = false,        // resolving the stream or buffering
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val message: String? = null,         // last notice worth a snackbar ("skipped: video unavailable")
    val sleepLeftMin: Int = 0,           // minutes until the sleep timer pauses playback, 0 = off
)

/** The UI's handle on the playback service (a MediaController underneath). */
interface PlayerController {
    val state: StateFlow<PlayerState>
    fun playQueue(tracks: List<Track>, startIndex: Int)
    fun toggle()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun skipTo(queueIndex: Int)
    fun enqueue(track: Track, playNext: Boolean)
    /** Stops playback and empties the queue completely. */
    fun stopAndClear()
    /** Empties the queue except the track that is playing (it keeps playing). */
    fun clearUpcoming()
    fun removeFromQueue(queueIndex: Int)
    fun moveInQueue(from: Int, to: Int)
    fun toggleShuffle()
    fun cycleRepeat()
    /** Pause after [minutes] (volume fades out over the last 10 s). 0 cancels. */
    fun setSleepTimer(minutes: Int)
    fun clearMessage()
}
