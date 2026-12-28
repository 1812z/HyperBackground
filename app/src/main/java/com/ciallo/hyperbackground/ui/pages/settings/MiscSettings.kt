package com.ciallo.hyperbackground.ui.pages.settings

import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.PageDropdownPreference
import com.ciallo.hyperbackground.ui.components.UiCard
import com.ciallo.hyperbackground.util.DesktopIcon
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons

/**
 * 「配置」栏目：模块级开关。
 *
 * 1）设置页软件入口——hook HyperOS 设置首页，在 Header 列表里插入一条指向本模块的入口，
 *    可选插入位置与「是否与相邻项同组」（同组=落在上一项那张卡片里）；
 * 2）隐藏桌面图标——桌面图标由 MainActivityAlias 这个 activity-alias 承载，禁用别名即可隐藏，
 *    MainActivity 仍保留 LSPosed 管理器入口，隐藏后依旧能进模块界面。
 */
@Composable
internal fun ModuleConfigCard(activity: MainActivity) {
    val config = activity.config
    val positions = listOf(
        BackgroundContract.SETTINGS_ENTRY_POSITION_TOP,
        BackgroundContract.SETTINGS_ENTRY_POSITION_MIDDLE,
        BackgroundContract.SETTINGS_ENTRY_POSITION_BOTTOM,
    )
    var settingsEntry by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_SETTINGS_ENTRY_ENABLED, true))
    }
    var settingsEntrySameGroup by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_SETTINGS_ENTRY_SAME_GROUP, true))
    }
    var settingsEntryPosition by remember {
        mutableStateOf(
            config.getString(BackgroundContract.UI_SETTINGS_ENTRY_POSITION, positions.first())
                ?: positions.first(),
        )
    }
    // 状态以组件实际值为准：用户可能在系统里改过，或卸载重装后回到默认。
    var hideDesktopIcon by remember { mutableStateOf(!DesktopIcon.isVisible(activity)) }

    UiCard(activity, Modifier.fillMaxWidth()) {
        Column {
            PreferenceSwitch(
                title = stringResource(R.string.settings_entry),
                    icon = MiuixIcons.Symbol.Settings.imageVector,
                summary = stringResource(R.string.settings_entry_summary),
                checked = settingsEntry,
                onCheckedChange = {
                    settingsEntry = it
                    config.edit().putBoolean(BackgroundContract.UI_SETTINGS_ENTRY_ENABLED, it).apply()
                    toast(activity, R.string.settings_entry_hint)
                },
            )
            PreferenceVisibility(settingsEntry) {
                PreferenceSwitch(
                    title = stringResource(R.string.settings_entry_same_group),
                    icon = MiuixIcons.Symbol.Layers.imageVector,
                    summary = stringResource(R.string.settings_entry_same_group_summary),
                    checked = settingsEntrySameGroup,
                    onCheckedChange = {
                        settingsEntrySameGroup = it
                        config.edit()
                            .putBoolean(BackgroundContract.UI_SETTINGS_ENTRY_SAME_GROUP, it).apply()
                        toast(activity, R.string.settings_entry_hint)
                    },
                )
            }
            PreferenceVisibility(settingsEntry) {
                PreferenceDropdown(
                    title = stringResource(R.string.settings_entry_position),
                    icon = MiuixIcons.Symbol.Sidebar.imageVector,
                    summary = null,
                    items = listOf(
                        stringResource(R.string.settings_entry_position_top),
                        stringResource(R.string.settings_entry_position_middle),
                        stringResource(R.string.settings_entry_position_bottom),
                    ),
                    selectedIndex = positions.indexOf(settingsEntryPosition).coerceAtLeast(0),
                    onSelectedIndexChange = { index ->
                        settingsEntryPosition = positions[index]
                        config.edit()
                            .putString(BackgroundContract.UI_SETTINGS_ENTRY_POSITION, positions[index])
                            .apply()
                        toast(activity, R.string.settings_entry_hint)
                    },
                )
            }
            PreferenceSwitch(
                title = stringResource(R.string.hide_desktop_icon),
                    icon = MiuixIcons.Symbol.Hide.imageVector,
                summary = stringResource(R.string.hide_desktop_icon_summary),
                checked = hideDesktopIcon,
                onCheckedChange = { hide ->
                    if (DesktopIcon.setVisible(activity, !hide)) {
                        hideDesktopIcon = hide
                        config.edit().putBoolean(BackgroundContract.UI_HIDE_DESKTOP_ICON, hide).apply()
                        toast(
                            activity,
                            if (hide) R.string.hide_desktop_icon_done else R.string.hide_desktop_icon_visible,
                        )
                    } else {
                        toast(activity, R.string.hide_desktop_icon_failed)
                    }
                },
            )
            listOf(Triple(BackgroundContract.AUTO_UPDATE, R.string.auto_check, true),
                Triple(BackgroundContract.DEBUG, R.string.debug_log, false)).forEach { (key, label, default) ->
                var enabled by remember(key, activity.revision) { mutableStateOf(activity.config.getBoolean(key, default)) }
                PreferenceSwitch(title = stringResource(label), summary = null, icon = if (label == R.string.auto_check) MiuixIcons.Symbol.Update.imageVector else MiuixIcons.Symbol.Tune.imageVector, checked = enabled, onCheckedChange = {
                    enabled = it
                    activity.config.edit().putBoolean(key, it).apply()
                    if (key == BackgroundContract.DEBUG) activity.refreshUi()
                })
            }
        }
    }
}

private fun toast(activity: MainActivity, resId: Int) {
    android.widget.Toast.makeText(activity, resId, android.widget.Toast.LENGTH_SHORT).show()
}
