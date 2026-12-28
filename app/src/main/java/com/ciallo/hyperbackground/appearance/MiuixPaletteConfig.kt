package com.ciallo.hyperbackground.appearance

import android.content.SharedPreferences

/** Global defaults are unchanged. An app can inherit them, disable the palette,
 * or use its own independent role colors. Missing role colors use OEM originals.
 */
object MiuixPaletteConfig {
    const val ENABLED = "miuix_palette_enabled"
    private const val PREFIX = "miuix_palette_"
    private const val APP_PREFIX = "miuix_palette_app:"
    const val INHERIT = 0
    const val OFF = 1
    const val ON = 2

    enum class Role(val suffix: String) { PRIMARY("primary"), SECONDARY("secondary"), DISABLED("disabled") }

    data class Entry(val dark: Boolean, val role: Role) {
        val key: String get() = PREFIX + (if (dark) "dark_" else "light_") + role.suffix
        val preview: Int get() = when (role) {
            Role.PRIMARY -> if (dark) 0xF2FFFFFF.toInt() else 0xFF000000.toInt()
            Role.SECONDARY -> if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt()
            Role.DISABLED -> if (dark) 0x4DFFFFFF else 0x4D000000
        }
        fun keyFor(packageName: String?): String =
            if (packageName == null) key else APP_PREFIX + packageName + ":" + key
    }

    val entries = listOf(false, true).flatMap { dark -> Role.entries.map { Entry(dark, it) } }
    fun modeKey(packageName: String) = APP_PREFIX + packageName + ":mode"

    fun mode(prefs: SharedPreferences, packageName: String): Int =
        runCatching { prefs.getInt(modeKey(packageName), INHERIT) }.getOrDefault(INHERIT)
            .takeIf { it in INHERIT..ON } ?: INHERIT

    fun globalEnabled(prefs: SharedPreferences): Boolean =
        runCatching { prefs.getBoolean(ENABLED, false) }.getOrDefault(false)

    fun enabled(prefs: SharedPreferences, packageName: String): Boolean =
        when (mode(prefs, packageName)) {
            OFF -> false
            ON -> true
            else -> globalEnabled(prefs)
        }

    fun affects(key: String?): Boolean = key == null || key.startsWith(PREFIX)

    /** Avoid rebuilding a scoped process's palette because another app was edited. */
    fun affects(key: String?, packageName: String): Boolean =
        key == null || key.startsWith(APP_PREFIX + packageName + ":") ||
            (key.startsWith(PREFIX) && !key.startsWith(APP_PREFIX))

    fun read(prefs: SharedPreferences, packageName: String? = null): Map<Entry, Int> =
        entries.mapNotNull { entry ->
            val key = entry.keyFor(packageName)
            if (!prefs.contains(key)) null
            else runCatching { entry to prefs.getInt(key, entry.preview) }.getOrNull()
        }.toMap()

    fun effective(prefs: SharedPreferences, packageName: String): Map<Entry, Int> =
        when (mode(prefs, packageName)) {
            OFF -> emptyMap()
            ON -> read(prefs, packageName)
            else -> if (globalEnabled(prefs)) read(prefs) else emptyMap()
        }
}
