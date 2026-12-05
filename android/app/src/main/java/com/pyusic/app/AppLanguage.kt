package com.pyusic.app

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** App language, independent of the phone's: English unless the user picked Italian. */
object AppLanguage {
    val supported = listOf("en", "it")

    /** "en" or "it". */
    fun current(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        return if (locales.isEmpty) "en" else locales[0]?.language?.takeIf { it in supported } ?: "en"
    }

    fun set(code: String) {
        val c = if (code in supported) code else "en"
        if (current() != c || AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(c))
        }
    }

    /** First run: pin English so an Italian phone does not silently change the app language. */
    fun ensureDefault() {
        if (AppCompatDelegate.getApplicationLocales().isEmpty) set("en")
    }
}
