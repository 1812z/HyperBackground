package com.ciallo.hyperbackground.appearance

import android.content.SharedPreferences

/** Unset colors retain the installed skin's originals, even when the switch is on. */
object MiuixPaletteConfig {
    const val ENABLED = "miuix_palette_enabled"
    private const val PREFIX = "miuix_palette_"

    enum class Role(val suffix: String) { PRIMARY("primary"), SECONDARY("secondary"), DISABLED("disabled") }

    data class Entry(val dark: Boolean, val role: Role) {
        val key: String get() = PREFIX + (if (dark) "dark_" else "light_") + role.suffix
        val preview: Int get() = when (role) {
            Role.PRIMARY -> if (dark) 0xF2FFFFFF.toInt() else 0xFF000000.toInt()
            Role.SECONDARY -> if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt()
            Role.DISABLED -> if (dark) 0x4DFFFFFF else 0x4D000000
        }
    }

    val entries = listOf(false, true).flatMap { dark -> Role.entries.map { Entry(dark, it) } }
    fun affects(key: String?): Boolean = key == null || key.startsWith(PREFIX)
    fun read(prefs: SharedPreferences): Map<Entry, Int> = entries.mapNotNull { entry ->
        if (!prefs.contains(entry.key)) null
        else runCatching { entry to prefs.getInt(entry.key, entry.preview) }.getOrNull()
    }.toMap()
}
