package com.ciallo.hyperbackground.ui.features.device

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_LOGO
import com.ciallo.hyperbackground.appearance.LOGO_MODE_SYSTEM
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppearancePickerPreference
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown

@Composable
internal fun deviceCardSystemSection(
    activity: MainActivity,
    appearance: SettingsAppearanceSettings,
    update: ((SettingsAppearanceSettings) -> SettingsAppearanceSettings) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            AppCard(Modifier.fillMaxWidth()) {
                // 「自定义 LOGO」整卡自设备信息覆盖页迁入：下拉选材质模式，非系统默认时暴露带预览的导入行与缩放。
                PreferenceDropdown(
                    title = stringResource(R.string.logo_mode_title),
                    icon = featureIcon(R.string.logo_mode_title),
                    summary = null,
                    items = listOf(
                        stringResource(R.string.logo_mode_system),
                        stringResource(R.string.logo_mode_no_material),
                        stringResource(R.string.logo_mode_keep_material),
                    ),
                    selectedIndex = appearance.logoMode.coerceIn(0, 2),
                    onSelectedIndexChange = { index -> update { it.copy(logoMode = index) } },
                )
                PreferenceVisibility(appearance.logoMode != LOGO_MODE_SYSTEM) {
                    AppearancePickerPreference(
                        activity = activity,
                        slot = APPEARANCE_SLOT_LOGO,
                        title = stringResource(R.string.group_logo),
                        summary = appearance.logoMime.ifBlank { stringResource(R.string.logo_not_imported) },
                        logo = true,
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.logo_scale),
                        value = appearance.logoScale.toFloat(),
                        range = 50f..200f,
                        suffix = "%",
                        defaultValue = 100f,
                        onValueChangeFinished = { value -> update { it.copy(logoScale = value.toInt()) } },
                    )
                }
            }
        }
    }
}
