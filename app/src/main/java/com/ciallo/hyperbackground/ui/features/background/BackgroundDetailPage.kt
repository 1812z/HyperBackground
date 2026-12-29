package com.ciallo.hyperbackground.ui.features.background

import com.ciallo.hyperbackground.background.config.BackgroundSourceMode
import com.ciallo.hyperbackground.ui.components.BackgroundSourceSettings
import com.ciallo.hyperbackground.ui.components.BackgroundSourceDropdown
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.features.FeatureList
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.BackgroundPickerPreference
import com.ciallo.hyperbackground.ui.components.SliderPreference
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch

@Composable
fun BackgroundDetailPage(
    activity: MainActivity,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    slot: String,
    revision: Int,
    openGlobal: () -> Unit,
    beforeBackground: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {},
) {
    val config = activity.config
    val unified = remember(revision) { config.getBoolean(BackgroundContract.UNIFIED, false) }
    FeatureList(modifier, padding) {
        beforeBackground()
        item(key = "background-selection") {
            SectionTitle(stringResource(R.string.bg_title))
            PreferenceVisibility(unified) {
            AppCard(Modifier.fillMaxWidth()) {
                com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow(
                    title = stringResource(R.string.one_background),
                    icon = featureIcon(R.string.one_background), summary = stringResource(R.string.background_global_summary),
                    onClick = openGlobal,
                )
                if (slot == BackgroundContract.MMS) {
                    BackgroundSourceDropdown(activity, slot, stringResource(R.string.background_source_home), enabled = false)
                    BackgroundSourceDropdown(activity, BackgroundContract.MMS_CHAT, stringResource(R.string.background_source_chat), enabled = false)
                } else {
                    BackgroundSourceDropdown(activity, slot, enabled = false)
                }
            }
            }
            PreferenceVisibility(!unified) {
            AppCard(Modifier.fillMaxWidth()) {
                if (slot == BackgroundContract.MMS) {
                    // 短信大通道：主页背景（列表/验证码/设置页）与聊天背景（会话/新建页）两个二级槽位；
                    BackgroundSourceSettings(
                        activity = activity,
                        slot = BackgroundContract.MMS,
                        sourceTitle = stringResource(R.string.background_source_home),
                        title = stringResource(R.string.mms_set_home_bg),
                    )
                    BackgroundSourceSettings(
                        activity = activity,
                        slot = BackgroundContract.MMS_CHAT,
                        sourceTitle = stringResource(R.string.background_source_chat),
                        title = stringResource(R.string.mms_set_chat_bg),
                    )
                } else {
                    BackgroundSourceSettings(activity = activity, slot = slot, title = stringResource(R.string.bg_parameters))
                }
            }
            }
        }
        if (slot == BackgroundContract.HOME) {
            item {
                val source = remember(slot, revision) { config.backgroundSource(slot) }
                val explicitImage = !unified && (source == BackgroundSourceMode.CUSTOM ||
                    source == BackgroundSourceMode.RANDOM) &&
                    remember(slot, revision) { config.currentBackgroundFile(slot).isFile }
                PreferenceVisibility(explicitImage) {
                    SectionTitle(stringResource(R.string.home_scale_title))
                    HomeScaleCard(activity)
                }
            }
        }
        if (slot == BackgroundContract.CONTACTS) {
            item {
                SectionTitle(stringResource(R.string.contacts_surface_title))
                // 「拨号盘与列表」卡内含适配、键盘不透明度与拨号盘背景。
                ContactsSurfaceCard(activity, revision)
            }
        }

    }
}

/**
 * 设置主页背景缩放与定位。100/50/50 对应 CENTER_CROP 默认观感，参数只写入 home 通道。
 */
@Composable
private fun HomeScaleCard(activity: MainActivity) {
    val config = activity.config
    var zoom by remember {
        mutableFloatStateOf(
            config.getInt(
                BackgroundContract.HOME_ZOOM,
                BackgroundContract.CONTACTS_DIALPAD_ZOOM_DEFAULT,
            ).coerceIn(
                BackgroundContract.CONTACTS_DIALPAD_ZOOM_MIN,
                BackgroundContract.CONTACTS_DIALPAD_ZOOM_MAX,
            ).toFloat(),
        )
    }
    var focusX by remember {
        mutableFloatStateOf(
            config.getInt(BackgroundContract.HOME_FOCUS_X, 50)
                .coerceIn(0, 100)
                .toFloat(),
        )
    }
    var focusY by remember {
        mutableFloatStateOf(
            config.getInt(BackgroundContract.HOME_FOCUS_Y, 50)
                .coerceIn(0, 100)
                .toFloat(),
        )
    }
    AppCard(Modifier.fillMaxWidth()) {
        Column {
            SliderPreference(
                label = stringResource(R.string.home_zoom),
                value = zoom,
                range = BackgroundContract.CONTACTS_DIALPAD_ZOOM_MIN.toFloat()..
                    BackgroundContract.CONTACTS_DIALPAD_ZOOM_MAX.toFloat(),
                suffix = "%",
                defaultValue = BackgroundContract.CONTACTS_DIALPAD_ZOOM_DEFAULT.toFloat(),
                onValueChange = { zoom = it },
                onValueChangeFinished = {
                    config.edit().putInt(BackgroundContract.HOME_ZOOM, zoom.toInt()).apply()
                },
            )
            SliderPreference(
                label = stringResource(R.string.home_focus_x),
                value = focusX,
                range = 0f..100f,
                suffix = "%",
                defaultValue = 50f,
                onValueChange = { focusX = it },
                onValueChangeFinished = {
                    config.edit().putInt(BackgroundContract.HOME_FOCUS_X, focusX.toInt()).apply()
                },
            )
            SliderPreference(
                label = stringResource(R.string.home_focus_y),
                value = focusY,
                range = 0f..100f,
                suffix = "%",
                defaultValue = 50f,
                onValueChange = { focusY = it },
                onValueChangeFinished = {
                    config.edit().putInt(BackgroundContract.HOME_FOCUS_Y, focusY.toInt()).apply()
                },
            )
        }
    }
}

@Composable
private fun ContactsSurfaceCard(activity: MainActivity, revision: Int) {
    val config = activity.config
    val blurKey = BackgroundContract.BLUR_ENABLED_PREFIX + BackgroundContract.CONTACTS_DIALPAD
    val radiusKey = BackgroundContract.BLUR_RADIUS_PREFIX + BackgroundContract.CONTACTS_DIALPAD
    var blur by remember(revision) { mutableStateOf(config.getBoolean(blurKey, false)) }
    var blurRadius by remember(revision) {
        mutableFloatStateOf(config.getInt(radiusKey, 20).coerceIn(0, 80).toFloat())
    }
    var enabled by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.CONTACTS_SURFACE_ADAPT, true))
    }
    var opacity by remember {
        mutableFloatStateOf(
            config.getInt(BackgroundContract.CONTACTS_DIALPAD_OPACITY, 60)
                .coerceIn(0, 100)
                .toFloat(),
        )
    }
    var dialpadMode by remember {
        mutableIntStateOf(
            config.getInt(
                BackgroundContract.CONTACTS_DIALPAD_BG_MODE,
                BackgroundContract.CONTACTS_DIALPAD_BG_DEFAULT,
            ),
        )
    }
    var focusY by remember {
        mutableFloatStateOf(
            config.getInt(BackgroundContract.CONTACTS_DIALPAD_FOCUS_Y, 50)
                .coerceIn(0, 100)
                .toFloat(),
        )
    }
    var zoom by remember {
        mutableFloatStateOf(
            config.getInt(
                BackgroundContract.CONTACTS_DIALPAD_ZOOM,
                BackgroundContract.CONTACTS_DIALPAD_ZOOM_DEFAULT,
            ).coerceIn(
                BackgroundContract.CONTACTS_DIALPAD_ZOOM_MIN,
                BackgroundContract.CONTACTS_DIALPAD_ZOOM_MAX,
            ).toFloat(),
        )
    }
    val dialpadModeOptions = listOf(
        stringResource(R.string.contacts_dialpad_bg_default),
        stringResource(R.string.contacts_dialpad_bg_custom),
    )
    AppCard(Modifier.fillMaxWidth()) {
        Column {
            PreferenceSwitch(
                title = stringResource(R.string.contacts_surface_adapt),
                icon = featureIcon(R.string.contacts_surface_adapt),
                summary = stringResource(R.string.contacts_surface_adapt_summary),
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    config.edit().putBoolean(BackgroundContract.CONTACTS_SURFACE_ADAPT, it).apply()
                },
            )
            PreferenceVisibility(enabled) {
                Column {
                    SliderPreference(
                        label = stringResource(R.string.contacts_dialpad_opacity),
                        value = opacity,
                        range = 0f..100f,
                        suffix = "%",
                        defaultValue = 60f,
                        onValueChange = { opacity = it },
                        onValueChangeFinished = {
                            config.edit()
                                .putInt(BackgroundContract.CONTACTS_DIALPAD_OPACITY, it.toInt())
                                .apply()
                        },
                    )
                    PreferenceSwitch(
                        title = stringResource(R.string.contacts_dialpad_blur),
                        icon = featureIcon(R.string.contacts_dialpad_blur),
                        summary = stringResource(R.string.contacts_dialpad_blur_summary),
                        checked = blur,
                        onCheckedChange = {
                            blur = it
                            config.edit().putBoolean(blurKey, it).apply()
                        },
                    )
                    PreferenceVisibility(blur) {
                        SliderPreference(
                            label = stringResource(R.string.blur_strength),
                            value = blurRadius,
                            range = 0f..80f,
                            defaultValue = 20f,
                            onValueChange = { blurRadius = it },
                            onValueChangeFinished = {
                                config.edit().putInt(radiusKey, it.toInt()).apply()
                            },
                        )
                    }
                }
            }
            // 「拨号盘背景 默认/自定义」并入本卡：选「自定义」展开与其它通道一致的选图 + 透明度 + 清除。
            PreferenceDropdown(
                title = stringResource(R.string.contacts_dialpad_bg_mode),
                icon = featureIcon(R.string.contacts_dialpad_bg_mode),
                summary = null,
                items = dialpadModeOptions,
                selectedIndex = dialpadMode.coerceIn(dialpadModeOptions.indices),
                onSelectedIndexChange = {
                    dialpadMode = it
                    config.edit().putInt(BackgroundContract.CONTACTS_DIALPAD_BG_MODE, it).apply()
                },
            )
            PreferenceVisibility(dialpadMode == BackgroundContract.CONTACTS_DIALPAD_BG_CUSTOM) {
                Column {
                    BackgroundPickerPreference(
                        activity = activity,
                        slot = BackgroundContract.CONTACTS_DIALPAD,
                        showBlurControls = false,
                    ) {
                        // 缩放大小：等比缩放，100% 为贴满基准，可放大到 200% 或缩小到 1%。
                        SliderPreference(
                            label = stringResource(R.string.contacts_dialpad_zoom),
                            value = zoom,
                            range = BackgroundContract.CONTACTS_DIALPAD_ZOOM_MIN.toFloat()..
                                BackgroundContract.CONTACTS_DIALPAD_ZOOM_MAX.toFloat(),
                            suffix = "%",
                            defaultValue = BackgroundContract.CONTACTS_DIALPAD_ZOOM_DEFAULT.toFloat(),
                            onValueChange = { zoom = it },
                            onValueChangeFinished = {
                                config.edit().putInt(BackgroundContract.CONTACTS_DIALPAD_ZOOM, zoom.toInt())
                                    .apply()
                            },
                        )
                        // 纵向位置（屏幕坐标系）：0 图顶部对齐、50 居中、100 底部对齐，控制透过拨号盘看到图的哪一段。
                        // 横向恒居中铺满（以屏幕宽为基准），故不再提供横向位置。滑块 + 数值输入框可精确调节。
                        SliderPreference(
                            label = stringResource(R.string.contacts_dialpad_focus_y),
                            value = focusY,
                            range = 0f..100f,
                            suffix = "%",
                            defaultValue = 50f,
                            onValueChange = { focusY = it },
                            onValueChangeFinished = {
                                config.edit().putInt(BackgroundContract.CONTACTS_DIALPAD_FOCUS_Y, focusY.toInt())
                                    .apply()
                            },
                        )
                    }
                }
            }
        }
    }
}
