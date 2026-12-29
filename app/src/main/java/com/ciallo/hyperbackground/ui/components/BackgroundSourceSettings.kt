package com.ciallo.hyperbackground.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.features.featureIcon

private fun sourceLabel(mode: BackgroundSourceMode): Int = when (mode) {
    BackgroundSourceMode.DEFAULT -> R.string.default_option
    BackgroundSourceMode.CUSTOM -> R.string.background_source_custom
    BackgroundSourceMode.RANDOM -> R.string.random_background
    BackgroundSourceMode.INHERIT -> R.string.palette_follow_global
}

@Composable
internal fun selectedBackgroundSourceLabel(activity: MainActivity, slot: String): String {
    val config = activity.config
    val revision = activity.revision
    val mode = remember(slot, revision) { config.backgroundSource(slot) }
    return if (mode == BackgroundSourceMode.INHERIT) {
        val global = remember(revision) { config.backgroundSource(BackgroundContract.GLOBAL) }
        stringResource(R.string.palette_follow_global, stringResource(sourceLabel(global)))
    } else stringResource(sourceLabel(mode))
}

/** Root sources are independent; an application source may inherit the live global selection. */
@Composable
internal fun BackgroundSourceDropdown(
    activity: MainActivity,
    slot: String,
    title: String = stringResource(R.string.background_source_title),
    icon: ImageVector? = featureIcon(R.string.bg_title),
    enabled: Boolean = true,
) {
    val config = activity.config
    val revision = activity.revision
    val selected = remember(slot, revision) { config.backgroundSource(slot) }
    val global = remember(revision) { config.backgroundSource(BackgroundContract.GLOBAL) }
    val root = slot == BackgroundContract.GLOBAL || slot == BackgroundContract.RANDOM_SLOT_UI
    val modes = buildList {
        if (!root) add(BackgroundSourceMode.INHERIT)
        add(BackgroundSourceMode.DEFAULT)
        add(BackgroundSourceMode.CUSTOM)
        add(BackgroundSourceMode.RANDOM)
    }
    PreferenceDropdown(
        title = title,
        enabled = enabled,
        summary = null,
        icon = icon,
        items = modes.map { mode ->
            if (mode == BackgroundSourceMode.INHERIT) {
                stringResource(R.string.palette_follow_global, stringResource(sourceLabel(global)))
            } else {
                stringResource(sourceLabel(mode))
            }
        },
        selectedIndex = modes.indexOf(selected).coerceAtLeast(0),
        onSelectedIndexChange = { index ->
            config.setBackgroundSource(slot, modes[index])
            activity.refreshUi()
        },
    )
}

/** The choice is saved independently of the media: selecting DEFAULT/INHERIT never deletes it. */
@Composable
internal fun BackgroundSourceSettings(
    activity: MainActivity,
    slot: String? = null,
    sourceTitle: String = stringResource(R.string.background_source_title),
    title: String? = null,
    summary: String? = null,
) {
    val sourceSlot = slot ?: BackgroundContract.RANDOM_SLOT_UI
    val revision = activity.revision
    val mode = remember(sourceSlot, revision) { activity.config.backgroundSource(sourceSlot) }
    BackgroundSourceDropdown(activity, sourceSlot, title = sourceTitle)
    // A random image has visual parameters, but never exposes the manual media picker.
    BackgroundPickerPreference(
        activity = activity,
        slot = slot,
        title = title,
        summary = summary,
        showPicker = mode == BackgroundSourceMode.CUSTOM,
        showParameters = mode == BackgroundSourceMode.CUSTOM || mode == BackgroundSourceMode.RANDOM,
    )
}
