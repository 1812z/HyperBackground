package com.ciallo.hyperbackground.hook.targets.settings.appearance

import com.ciallo.hyperbackground.appearance.COS_CARD_DEFAULT_SIGNATURE
import com.ciallo.hyperbackground.appearance.COS_CARD_DEFAULT_SUBTITLE
import com.ciallo.hyperbackground.appearance.COS_CARD_DEFAULT_TITLE
import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_SYSTEM
import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_THREE
import com.ciallo.hyperbackground.appearance.LOGO_MODE_KEEP_ADVANCED_MATERIAL
import com.ciallo.hyperbackground.appearance.LOGO_MODE_SYSTEM
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_AUTHORITY
import com.ciallo.hyperbackground.appearance.SettingsAppearanceProvider
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSource

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ciallo.hyperbackground.util.InvalidatingCache
import java.util.concurrent.atomic.AtomicBoolean

object SettingsAppearanceSources {
    private data class CachedSource(val source: SettingsAppearanceSource, val retryAt: Long)
    private val cache = InvalidatingCache<String, CachedSource>()
    private val observing = AtomicBoolean(false)
    private var preferences: SharedPreferences? = null
    // SharedPreferences keeps listeners weakly; keep both listeners alive for this process.
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> cache.invalidate() }
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = cache.invalidate()
    }

    fun initialize(value: SharedPreferences) {
        preferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        preferences = value
        value.registerOnSharedPreferenceChangeListener(preferenceListener)
        cache.invalidate()
    }

    private fun observe(context: Context) {
        if (!observing.compareAndSet(false, true)) return
        runCatching {
            context.contentResolver.registerContentObserver(
                Uri.parse("content://$SETTINGS_APPEARANCE_AUTHORITY"), true, observer,
            )
        }.onFailure { observing.set(false) }
    }

    fun uri(slot: String) = Uri.Builder()
        .scheme("content")
        .authority(SETTINGS_APPEARANCE_AUTHORITY)
        .appendPath(slot)
        .build()

    fun query(context: Context, slot: String): SettingsAppearanceSource {
        observe(context)
        return cache.getOrLoad(slot, { SystemClock.uptimeMillis() < it.retryAt }) {
            val source = readSource(context, slot)
            CachedSource(
                source ?: missing(slot, uri(slot)),
                // A temporarily unavailable provider must recover without restarting Settings.
                if (source == null) SystemClock.uptimeMillis() + 1_000L else Long.MAX_VALUE,
            )
        }.source
    }

    private fun readSource(context: Context, slot: String): SettingsAppearanceSource? {
        val uri = uri(slot)
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val mime = cursor.string(SettingsAppearanceProvider.COLUMN_MIME)
                SettingsAppearanceSource(
                    slot = slot,
                    uri = uri,
                    mime = mime,
                    size = cursor.long(SettingsAppearanceProvider.COLUMN_SIZE),
                    modified = cursor.long(SettingsAppearanceProvider.COLUMN_MODIFIED),
                    enabled = cursor.int(SettingsAppearanceProvider.COLUMN_ENABLED) != 0,
                    opacity = cursor.int(SettingsAppearanceProvider.COLUMN_OPACITY).coerceIn(0, 100),
                    blur = cursor.float(SettingsAppearanceProvider.COLUMN_BLUR).coerceIn(0f, 20f),
                    fontMode = cursor.int(SettingsAppearanceProvider.COLUMN_FONT).coerceIn(0, 2),
                    scale = cursor.int(SettingsAppearanceProvider.COLUMN_SCALE).coerceIn(50, 200),
                    logoMode = cursor.int(SettingsAppearanceProvider.COLUMN_LOGO_MODE).coerceIn(LOGO_MODE_SYSTEM, LOGO_MODE_KEEP_ADVANCED_MATERIAL),
                    lightCardOpacity = cursor.int(SettingsAppearanceProvider.COLUMN_LIGHT_CARD_OPACITY).coerceIn(0, 100),
                    tutorialCardEnabled = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_ENABLED) != 0,
                    tutorialCardTitle = cursor.string(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_TITLE),
                    tutorialCardSlogan = cursor.string(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_SLOGAN),
                    tutorialCardAuthor = cursor.string(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_AUTHOR),
                    tutorialCardImageScale = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_IMAGE_SCALE).coerceIn(40, 200),
                    tutorialCardLogoScale = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_LOGO_SCALE).coerceIn(40, 200),
                    tutorialCardLogoVerticalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_LOGO_VERTICAL_OFFSET).coerceIn(-120, 120),
                    tutorialCardImageLogoSpacing = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_IMAGE_LOGO_SPACING).coerceIn(-120, 120),
                    tutorialCardTextSpacing = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_TEXT_SPACING).coerceIn(-120, 120),
                    tutorialCardInfoCardsEnabled = cursor.int(SettingsAppearanceProvider.COLUMN_TUTORIAL_CARD_INFO_CARDS_ENABLED) != 0,
                    tutorialCardBackgroundBlur = cursor.float(SettingsAppearanceProvider.COLUMN_STYLE1_BACKGROUND_BLUR).coerceIn(0f, 25f),
                    tutorialCardBackgroundVerticalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE1_BACKGROUND_VERTICAL_OFFSET).coerceIn(-120, 120),
                    tutorialCardBackgroundHorizontalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE1_BACKGROUND_HORIZONTAL_OFFSET).coerceIn(-120, 120),
                    tutorialCardBackgroundScale = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE1_BACKGROUND_SCALE).coerceIn(40, 200),
                    deviceInterfaceStyle = cursor.int(SettingsAppearanceProvider.COLUMN_DEVICE_INTERFACE_STYLE).coerceIn(DEVICE_INTERFACE_STYLE_SYSTEM, DEVICE_INTERFACE_STYLE_THREE),
                    style2ImageScale = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_IMAGE_SCALE).coerceIn(40, 200),
                    style2LogoVerticalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_LOGO_VERTICAL_OFFSET).coerceIn(-120, 120),
                    style2ImageLogoSpacing = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_IMAGE_LOGO_SPACING).coerceIn(-50, 50),
                    style2LogoHorizontalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_LOGO_HORIZONTAL_OFFSET).coerceIn(-120, 120),
                    style2LogoAlignment = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_LOGO_ALIGNMENT).coerceIn(0, 2),
                    style2LogoVersionSpacing = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_LOGO_VERSION_SPACING).coerceIn(-120, 120),
                    style2TextEnabled = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_ENABLED) != 0,
                    style2Text = cursor.string(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT),
                    style2TextIndependent = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_INDEPENDENT) != 0,
                    style2TextScale = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_SCALE).coerceIn(40, 200),
                    style2TextPosition = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_POSITION).coerceIn(0, 1),
                    style2TextSpacingAbove = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_SPACING_ABOVE).coerceIn(-120, 120),
                    style2TextSpacingBelow = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_SPACING_BELOW).coerceIn(-120, 120),
                    style2TextAlignment = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_ALIGNMENT).coerceIn(0, 2),
                    style2TextHorizontalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_HORIZONTAL_OFFSET).coerceIn(-120, 120),
                    style2TextHorizontalOffsetLeft = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_HORIZONTAL_OFFSET_LEFT).coerceIn(-120, 120),
                    style2TextHorizontalOffsetCenter = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_HORIZONTAL_OFFSET_CENTER).coerceIn(-120, 120),
                    style2TextHorizontalOffsetRight = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_HORIZONTAL_OFFSET_RIGHT).coerceIn(-120, 120),
                    style2TextVerticalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_VERTICAL_OFFSET).coerceIn(-120, 120),
                    style2TextVerticalOffsetLeft = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_VERTICAL_OFFSET_LEFT).coerceIn(-120, 120),
                    style2TextVerticalOffsetCenter = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_VERTICAL_OFFSET_CENTER).coerceIn(-120, 120),
                    style2TextVerticalOffsetRight = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_VERTICAL_OFFSET_RIGHT).coerceIn(-120, 120),
                    style2LogoColorMode = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_LOGO_COLOR_MODE).coerceIn(0, 2),
                    style2VersionColorMode = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_VERSION_COLOR_MODE).coerceIn(0, 2),
                    style2TextColorMode = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_TEXT_COLOR_MODE).coerceIn(0, 2),
                    style2BackgroundBlur = cursor.float(SettingsAppearanceProvider.COLUMN_STYLE2_BACKGROUND_BLUR).coerceIn(0f, 25f),
                    style2BackgroundVerticalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_BACKGROUND_VERTICAL_OFFSET).coerceIn(-120, 120),
                    style2BackgroundHorizontalOffset = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_BACKGROUND_HORIZONTAL_OFFSET).coerceIn(-120, 120),
                    style2BackgroundScale = cursor.int(SettingsAppearanceProvider.COLUMN_STYLE2_BACKGROUND_SCALE).coerceIn(40, 200),
                    cosCardTitle = cursor.string(SettingsAppearanceProvider.COLUMN_COS_CARD_TITLE).ifBlank { COS_CARD_DEFAULT_TITLE },
                    cosCardSubtitle = cursor.string(SettingsAppearanceProvider.COLUMN_COS_CARD_SUBTITLE).ifBlank { COS_CARD_DEFAULT_SUBTITLE },
                    cosCardSignature = cursor.string(SettingsAppearanceProvider.COLUMN_COS_CARD_SIGNATURE).ifBlank { COS_CARD_DEFAULT_SIGNATURE },
                )
            }
        }.getOrNull()
    }

    private fun missing(slot: String, uri: Uri) = SettingsAppearanceSource(
        slot = slot, uri = uri, mime = "", size = -1L, modified = -1L, enabled = false,
        opacity = 100, blur = 0f, fontMode = 0, scale = 100, logoMode = LOGO_MODE_SYSTEM,
        lightCardOpacity = 100, tutorialCardEnabled = false, tutorialCardTitle = "",
        tutorialCardSlogan = "", tutorialCardAuthor = "", tutorialCardImageScale = 100, tutorialCardLogoScale = 100,
        tutorialCardLogoVerticalOffset = 0, tutorialCardImageLogoSpacing = 0,
        tutorialCardTextSpacing = 0, tutorialCardInfoCardsEnabled = false,
        tutorialCardBackgroundBlur = 0f, tutorialCardBackgroundVerticalOffset = 0,
        tutorialCardBackgroundHorizontalOffset = 0, tutorialCardBackgroundScale = 100,
        deviceInterfaceStyle = DEVICE_INTERFACE_STYLE_SYSTEM, style2ImageScale = 100,
        style2LogoVerticalOffset = 0, style2ImageLogoSpacing = 0, style2LogoHorizontalOffset = 0,
        style2LogoAlignment = 1, style2LogoVersionSpacing = 0, style2TextEnabled = false,
        style2Text = "", style2TextIndependent = false, style2TextScale = 100,
        style2TextPosition = 0, style2TextSpacingAbove = 0, style2TextSpacingBelow = 0,
        style2TextAlignment = 0, style2TextHorizontalOffset = 0,
        style2TextHorizontalOffsetLeft = 0, style2TextHorizontalOffsetCenter = 0,
        style2TextHorizontalOffsetRight = 0, style2TextVerticalOffset = 0,
        style2TextVerticalOffsetLeft = 0, style2TextVerticalOffsetCenter = 0,
        style2TextVerticalOffsetRight = 0, style2BackgroundBlur = 0f,
        style2LogoColorMode = 0, style2VersionColorMode = 0, style2TextColorMode = 0,
        style2BackgroundVerticalOffset = 0, style2BackgroundHorizontalOffset = 0,
        style2BackgroundScale = 100,
        cosCardTitle = COS_CARD_DEFAULT_TITLE,
        cosCardSubtitle = COS_CARD_DEFAULT_SUBTITLE,
        cosCardSignature = COS_CARD_DEFAULT_SIGNATURE,
    )

    private fun android.database.Cursor.index(name: String) = getColumnIndex(name)
    private fun android.database.Cursor.string(name: String): String = getString(index(name)).orEmpty()
    private fun android.database.Cursor.int(name: String): Int = getInt(index(name))
    private fun android.database.Cursor.float(name: String): Float = getFloat(index(name))
    private fun android.database.Cursor.long(name: String): Long = getLong(index(name))
}
