package com.pyusic.app

import com.pyusic.app.data.PyusicRepository
import com.pyusic.app.playback.PlayerController

/** The two services the UI uses. Set up in PyusicApp; the UI never builds them itself. */
object AppGraph {
    lateinit var repository: PyusicRepository
    lateinit var player: PlayerController
}
