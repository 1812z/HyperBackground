package com.ciallo.hyperbackground.background.rotation

import android.content.SharedPreferences
import com.ciallo.hyperbackground.background.config.BackgroundContract as C
import com.ciallo.hyperbackground.background.config.BackgroundSources

/** A single page-open throttle in the module process, independent of application and image slot. */
internal object RandomPageInterval {
    val minutes = listOf(1, 2, 3, 4, 5, 10, 30, 60, 120, 300, 600, 900, 1440)
    const val DEFAULT_MINUTES = 1

    fun selected(prefs: SharedPreferences): Int =
        prefs.getInt(C.UI_RANDOM_BG_PAGE_INTERVAL_MINUTES, DEFAULT_MINUTES)
            .takeIf { it in minutes } ?: DEFAULT_MINUTES

    fun permits(now: Long, lastPublished: Long, lastAttempt: Long, selectedMinutes: Int): Boolean {
        val duration = (selectedMinutes.takeIf { it in minutes } ?: DEFAULT_MINUTES) * 60_000L
        // Ignore timestamps from a later wall-clock epoch after a clock correction, rather than
        // withholding a new image indefinitely. The in-process gate still excludes overlap.
        return listOf(lastPublished, lastAttempt).none { it > 0 && it <= now && now - it < duration }
    }

    fun due(prefs: SharedPreferences, now: Long = System.currentTimeMillis()): Boolean {
        val published = BackgroundSources.generation(prefs)
            ?.let { prefs.getLong(C.RANDOM_MODIFIED_PREFIX + it, -1L) } ?: -1L
        return permits(now, published, prefs.getLong(C.UI_RANDOM_BG_PAGE_LAST_ATTEMPT, -1L), selected(prefs))
    }
}
