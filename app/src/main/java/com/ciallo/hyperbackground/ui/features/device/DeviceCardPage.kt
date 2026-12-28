package com.ciallo.hyperbackground.ui.features.device

import androidx.compose.runtime.remember
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode
import com.ciallo.hyperbackground.ui.components.BackgroundSourceSettings
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_ONE
import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_SYSTEM
import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_THREE
import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_TWO
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.BackgroundPickerPreference
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.features.FeatureList

@Composable
fun DeviceCardPage(
    activity: MainActivity,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
) {
    val appearance = activity.appearance
    val update: ((SettingsAppearanceSettings) -> SettingsAppearanceSettings) -> Unit = { transform ->
        activity.updateAppearance(transform)
    }
    val style = appearance.deviceInterfaceStyle.coerceIn(DEVICE_INTERFACE_STYLE_SYSTEM, DEVICE_INTERFACE_STYLE_THREE)
    val selectStyle: (Int) -> Unit = { selected ->
        update {
            it.copy(
                deviceInterfaceStyle = selected,
                tutorialCardEnabled = selected == DEVICE_INTERFACE_STYLE_ONE,
                tutorialCardInfoCardsEnabled = selected == DEVICE_INTERFACE_STYLE_ONE,
            )
        }
    }
    FeatureList(modifier, padding) {
        item {
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceDropdown(
                    title = stringResource(R.string.device_card_style),
                    icon = featureIcon(R.string.device_card_style),
                    summary = null,
                    items = listOf(
                        stringResource(R.string.device_card_style_system),
                        stringResource(R.string.device_card_style_one),
                        stringResource(R.string.device_card_style_two),
                        stringResource(R.string.device_card_style_three),
                    ),
                    selectedIndex = style,
                    onSelectedIndexChange = selectStyle,
                )
            }
        }

        // 原「我的设备背景」通道并入本页：复用带预览+透明度的 BackgroundPickerPreference（DEVICE 槽位）。
        item {
            AppCard(Modifier.fillMaxWidth()) {
                val revision = activity.revision
                val unified = remember(revision) { activity.config.getBoolean(BackgroundContract.UNIFIED, false) }
                val source = remember(revision) { activity.config.backgroundSource(BackgroundContract.DEVICE) }
                val explicitImage = remember(revision) { activity.config.currentBackgroundFile(BackgroundContract.DEVICE).isFile }
                PreferenceVisibility(!unified) {
                    BackgroundSourceSettings(
                        activity = activity,
                        slot = BackgroundContract.DEVICE,
                        title = stringResource(R.string.bg_parameters),
                        summary = stringResource(R.string.dynamic_background_summary),
                    )
                }
                PreferenceVisibility(unified) {
                    top.yukonga.miuix.kmp.basic.BasicComponent(
                        title = stringResource(R.string.one_background),
                        summary = stringResource(R.string.background_global_summary),
                        insideMargin = com.ciallo.hyperbackground.ui.components.SettingsItemMargin,
                    )
                }
                PreferenceVisibility(!unified && explicitImage &&
                    (source == BackgroundSourceMode.CUSTOM || source == BackgroundSourceMode.RANDOM)) {
                    PreferenceSwitch(
                        title = stringResource(R.string.device_background_preload),
                        icon = featureIcon(R.string.device_background_preload),
                        summary = stringResource(R.string.device_background_preload_summary),
                        checked = appearance.deviceBackgroundPreload,
                        onCheckedChange = { value -> update { it.copy(deviceBackgroundPreload = value) } },
                    )
                }
            }
        }

        item(key = "device-card-style-options") {
            PreferenceVisibility(style == DEVICE_INTERFACE_STYLE_SYSTEM) {
                deviceCardSystemSection(activity, appearance, update)
            }
            PreferenceVisibility(style == DEVICE_INTERFACE_STYLE_ONE) {
                deviceCardTutorialSection(activity, appearance, update)
            }
            PreferenceVisibility(style == DEVICE_INTERFACE_STYLE_TWO) {
                deviceCardModernSection(activity, appearance, update)
            }
            PreferenceVisibility(style == DEVICE_INTERFACE_STYLE_THREE) {
                deviceCardCustomSection(activity, appearance, update)
            }
        }
    }
}
