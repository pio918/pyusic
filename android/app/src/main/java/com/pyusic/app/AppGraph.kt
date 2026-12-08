package com.pyusic.app

import com.pyusic.app.data.PyusicRepository
import com.pyusic.app.playback.PlayerController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The two services the UI uses. Set up in PyusicApp; the UI never builds them itself. */
object AppGraph {
    /** Application context for strings needed outside composables (ViewModels). Set in PyusicApp. */
    lateinit var appContext: android.content.Context

    fun string(@androidx.annotation.StringRes id: Int, vararg args: Any): String = appContext.getString(id, *args)

    lateinit var repository: PyusicRepository
    lateinit var player: PlayerController

    /** Bumped when the playback notification asks to show Now Playing; the root composable reacts to each change. */
    /** Current theme id; read by PyusicTheme. Persisted through [setTheme]. */
    val themeId = MutableStateFlow(com.pyusic.app.ui.theme.Palettes.DEFAULT_ID)

    /** Applies a theme at once and saves it in the core settings. */
    fun setTheme(id: String) {
        themeId.value = id
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { repository.setTheme(id) }
    }

    /** Debug gallery request (theme ids to show), set by DebugIntents; null = normal app. */
    val galleryThemes = MutableStateFlow<List<String>?>(null)

    /** Visual style: false = sharp "pure TUI", true = "soft TUI" (rounded, filled panels). Persisted in SharedPreferences. */
    val softStyle = MutableStateFlow(false)

    /** Third style: traditional player (system sans font, rounded cards, plain headers). Implies [softStyle] = true. */
    val classicStyle = MutableStateFlow(false)
    fun setStyle(mode: String) {
        softStyle.value = mode != "pure"
        classicStyle.value = mode == "classic"
        appContext.getSharedPreferences("ui", 0).edit().putString("style", mode).putBoolean("soft", mode != "pure").apply()
    }
    fun setSoftStyle(on: Boolean) = setStyle(if (on) "soft" else "pure")
    fun loadStyle() {
        val p = appContext.getSharedPreferences("ui", 0)
        videoMode.value = p.getBoolean("video", false)
        setStyleState(p.getString("style", null) ?: if (p.getBoolean("soft", false)) "soft" else "pure")
    }
    private fun setStyleState(mode: String) { softStyle.value = mode != "pure"; classicStyle.value = mode == "classic" }

    /** The Music / Video switch: which half of the app is shown. Remembered. */
    val videoMode = MutableStateFlow(false)
    fun setVideoMode(on: Boolean) {
        videoMode.value = on
        appContext.getSharedPreferences("ui", 0).edit().putBoolean("video", on).apply()
    }

    /** A video search asked from outside the screen (debug builds). */
    val videoSearchRequest = MutableStateFlow<String?>(null)
    val tabRequest = MutableStateFlow<String?>(null)      // debug intents only

    /** Bumped after a backup import so screens that cache the library reload it. */
    val libraryReloads = MutableStateFlow(0)

    /** A search typed for the user elsewhere (e.g. "find an alternative" of an imported playlist); Search runs it and clears it. */
    val searchRequest = MutableStateFlow<String?>(null)

    val openPlayerRequests = MutableStateFlow(0)
}
