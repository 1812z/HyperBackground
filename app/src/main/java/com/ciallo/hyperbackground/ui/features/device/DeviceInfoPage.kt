package com.ciallo.hyperbackground.ui.features.device

import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Column
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.DeviceProfileSettings
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.features.FeatureList
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch

/**
 * 「设备信息覆盖」二级页（仅 C-1 显示覆盖）。照搬 HyperChanger 的 SystemSettings + DeviceProfileEditor：
 * - 设置应用：启用开关（自定义 LOGO 已迁至「自定义我的设备」页）。
 * - 设备信息各字段的文本覆盖（基础参数 / 全部参数与信息 / 我的设备影像参数）。
 *
 * 覆盖值仅改变设置页面的显示，不修改任何系统属性。
 */
@Composable
fun DeviceInfoPage(
    activity: MainActivity,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
) {
    val profile = activity.deviceProfile
    val updateProfile: ((DeviceProfileSettings) -> DeviceProfileSettings) -> Unit = { transform ->
        activity.updateDeviceProfile(transform)
    }

    // 字段映射严格对应 HyperChanger DeviceProfileEditor 的顺序与 setter。
    val fields = listOf(
        stringResource(R.string.device_field_model) to profile.model,
        stringResource(R.string.device_field_processor) to profile.processor,
        stringResource(R.string.device_field_ram) to profile.ram,
        stringResource(R.string.device_field_battery) to profile.battery,
        stringResource(R.string.device_field_screen_size) to profile.screenSize,
        stringResource(R.string.device_field_resolution) to profile.resolution,
        stringResource(R.string.device_field_camera_rear) to profile.cameraRear,
        stringResource(R.string.device_field_camera_front) to profile.cameraFront,
        stringResource(R.string.device_field_camera) to profile.camera,
        stringResource(R.string.device_field_os_version) to profile.osVersion,
        stringResource(R.string.device_field_android_version) to profile.androidVersion,
        stringResource(R.string.device_field_storage) to profile.storage,
        stringResource(R.string.device_field_kernel) to profile.kernel,
        stringResource(R.string.device_field_baseband) to profile.baseband,
        stringResource(R.string.device_field_hardware) to profile.hardware,
    )
    val setters: List<(DeviceProfileSettings, String) -> DeviceProfileSettings> = listOf(
        { p, v -> p.copy(model = v) }, { p, v -> p.copy(processor = v) },
        { p, v -> p.copy(ram = v) }, { p, v -> p.copy(battery = v) },
        { p, v -> p.copy(screenSize = v) }, { p, v -> p.copy(resolution = v) },
        { p, v -> p.copy(cameraRear = v) }, { p, v -> p.copy(cameraFront = v) },
        { p, v -> p.copy(camera = v) }, { p, v -> p.copy(osVersion = v) },
        { p, v -> p.copy(androidVersion = v) }, { p, v -> p.copy(storage = v) },
        { p, v -> p.copy(kernel = v) }, { p, v -> p.copy(baseband = v) },
        { p, v -> p.copy(hardware = v) },
    )

    FeatureList(modifier, padding) {
        item {
            SectionTitle(stringResource(R.string.device_info_group_settings))
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.device_info_enable),
                    icon = featureIcon(R.string.device_info_enable),
                    summary = null,
                    checked = profile.enabled,
                    onCheckedChange = { enabled -> updateProfile { it.copy(enabled = enabled) } },
                )
            }
        }

        item(key = "device-profile-fields") {
            PreferenceVisibility(profile.enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val groups = listOf(
                        R.string.device_info_group_basic to (0 until 6),
                        R.string.device_info_group_all to (8 until fields.size),
                        R.string.device_info_group_camera to (6 until 8),
                    )
                    groups.forEach { (title, indices) ->
                        Column {
                            SectionTitle(stringResource(title))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (index in indices) {
                                    key(index) {
                                        TextFieldRow(
                                            label = fields[index].first,
                                            value = fields[index].second,
                                            enabled = profile.enabled,
                                        ) { next -> updateProfile { setters[index](it, next) } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
