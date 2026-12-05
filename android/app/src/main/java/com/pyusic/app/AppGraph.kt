package com.pyusic.app

import com.pyusic.app.data.PyusicRepository
import com.pyusic.app.playback.PlayerController
import kotlinx.coroutines.flow.MutableStateFlow

/** The two services the UI uses. Set up in PyusicApp; the UI never builds them itself. */
object AppGraph {
    lateinit var repository: PyusicRepository
    lateinit var player: PlayerController

    /** Bumped when the playback notification asks to show Now Playing; the root composable reacts to each change. */
    val openPlayerRequests = MutableStateFlow(0)
}
