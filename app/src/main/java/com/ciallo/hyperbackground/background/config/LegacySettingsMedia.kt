package com.ciallo.hyperbackground.background.config

import android.content.Context
import android.content.SharedPreferences
import com.ciallo.hyperbackground.background.config.BackgroundContract as C
import java.io.File
import kotlin.math.roundToInt

/** Old versions also published Settings' home/device wallpapers through a separate provider.
 * Adopt those files read-only: upgrades never copy a large video on the main thread, and the
 * original file is never deleted. A later user import writes to the normal backgrounds folder.
 */
internal object LegacySettingsMedia {
    const val OWNED = "background_source_owns_settings_media_v1"
    fun aliasKey(slot: String) = "legacy_settings_media:$slot"
    fun pendingKey(slot: String) = "legacy_settings_media_pending:$slot"
    private val slots = setOf(C.HOME, C.DEVICE)
    private fun path(context: Context, slot: String) = File(File(context.filesDir, "settings_appearance"), "$slot.bin")

    fun readFile(context: Context, prefs: SharedPreferences, canonical: File, slot: String): File =
        if (!canonical.isFile && slot in slots && prefs.getBoolean(aliasKey(slot), false)) path(context, slot)
        else canonical

    fun adopt(context: Context, prefs: SharedPreferences, backgrounds: File) {
        if (prefs.getBoolean(OWNED, false)) return
        val old = context.getSharedPreferences("settings_appearance", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        for (slot in slots) {
            val f = path(context, slot)
            if (File(backgrounds, "$slot.bin").isFile || !old.getBoolean("${slot}_enabled", false) || !f.isFile) continue
            editor.putBoolean(aliasKey(slot), true).putBoolean(pendingKey(slot), true)
                .putLong(C.SIZE_PREFIX + slot, f.length())
                .putLong(C.MODIFIED_PREFIX + slot, f.lastModified())
                .putString(C.MIME_PREFIX + slot, old.getString("${slot}_mime", "")?.takeIf { it.isNotBlank() } ?: "image/*")
            if (!prefs.contains(C.OPACITY_PREFIX + slot))
                editor.putInt(C.OPACITY_PREFIX + slot, old.getInt("${slot}_opacity", 100).coerceIn(0, 100))
            val blur = (old.all["${slot}_blur"] as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: 0f
            if (!prefs.contains(C.BLUR_ENABLED_PREFIX + slot))
                editor.putBoolean(C.BLUR_ENABLED_PREFIX + slot, blur > 0f)
            if (blur > 0f && !prefs.contains(C.BLUR_RADIUS_PREFIX + slot))
                editor.putInt(C.BLUR_RADIUS_PREFIX + slot, blur.roundToInt().coerceIn(0, 80))
        }
        editor.putBoolean(OWNED, true).commit()
    }
}
