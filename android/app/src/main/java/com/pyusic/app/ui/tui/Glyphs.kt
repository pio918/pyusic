package com.pyusic.app.ui.tui

import androidx.annotation.StringRes
import com.pyusic.app.R

/**
 * Alphabet of text glyphs (docs/DESIGN-ANDROID.md 2.3). All of them exist in JetBrains Mono NL, so Compose never falls back
 * to the emoji font. The glyph itself is decorative for TalkBack: the meaning lives in the button's contentDescription.
 */
object Glyphs {
    const val FAV_ON = "◆"
    const val FAV_OFF = "◇"
    const val DOWNLOADED = "↧"
    const val DOWNLOADING = "↓"
    const val QUEUED = "◌"
    const val ERROR = "!"
    const val DEAD = "✗"
    const val PLAY = "▶"
    const val PAUSE = "‖"
    const val NEXT = "▶|"
    const val PREV = "|◀"
    const val SHUFFLE = "↔"
    const val REPEAT = "∞"
    const val REPEAT_ONE = "∞1"
    const val MENU = "⋮"
    const val QUEUE = "≡"
    const val DRAG = "∷"
    const val SLEEP = "◔"
    const val SEARCH = "/"
    const val ADD = "+"
    const val CLEAR = "×"
    const val BACK = "←"
    const val COLLAPSE = "⌄"
    const val EXPAND = "⌃"
    const val OPEN = "›"
    const val CHECK = "✓"
    const val CURRENT_BAR = "▌"
    const val BAR_FILL = "━"
    const val BAR_KNOB = "●"
    const val BAR_EMPTY = "─"
    const val SKELETON = "░"
    const val ELLIPSIS = "…"
    const val SEPARATOR = "·"
    const val CHECKBOX_ON = "(•)"
    const val CHECKBOX_OFF = "( )"
    const val RADIO_ON = "(•)"
    const val RADIO_OFF = "( )"
    const val SWIPE_NEXT = "»"
    const val LOADING_BLOCKS = "░░░"

    /** Default accessible description of a glyph used as a command or status (null: purely decorative). */
    @StringRes
    fun description(glyph: String): Int? = when (glyph) {
        FAV_ON -> R.string.cd_fav_on
        FAV_OFF -> R.string.cd_fav_off
        DOWNLOADED -> R.string.cd_downloaded
        QUEUED -> R.string.cd_queued
        ERROR -> R.string.cd_error
        DEAD -> R.string.cd_dead
        PLAY -> R.string.cd_play
        PAUSE -> R.string.cd_pause
        NEXT -> R.string.cd_next
        PREV -> R.string.cd_prev
        SHUFFLE -> R.string.cd_shuffle
        REPEAT, REPEAT_ONE -> R.string.cd_repeat
        MENU -> R.string.cd_menu
        QUEUE -> R.string.cd_queue
        DRAG -> R.string.cd_drag
        SLEEP -> R.string.cd_sleep
        SEARCH -> R.string.cd_search
        ADD -> R.string.cd_add
        CLEAR -> R.string.cd_clear
        BACK -> R.string.cd_back
        COLLAPSE -> R.string.cd_collapse
        EXPAND -> R.string.cd_expand
        CHECK -> R.string.cd_done
        SKELETON -> R.string.cd_loading
        else -> null
    }
}
