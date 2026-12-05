package com.pyusic.app.ui.components

/** Offline state of a track as the row shows it (mapped from the core strings by [downloadStateOf]). */
enum class DownloadState { None, Queued, Downloading, Done, Error }

/** `absent | queued | downloading | done | error` (core) to [DownloadState]; null/unknown means None. */
fun downloadStateOf(core: String?): DownloadState = when (core) {
    "queued" -> DownloadState.Queued
    "downloading" -> DownloadState.Downloading
    "done" -> DownloadState.Done
    "error" -> DownloadState.Error
    else -> DownloadState.None
}

/** Everything that changes how a track row looks (matrix 7.13 of the design). A dead track is never downloaded. */
data class RowState(
    val isCurrent: Boolean = false,
    val isPlaying: Boolean = false,
    val isDead: Boolean = false,
    val isFavorite: Boolean = false,
    val download: DownloadState = DownloadState.None,
)
