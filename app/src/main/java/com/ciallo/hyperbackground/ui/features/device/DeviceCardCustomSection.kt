package com.ciallo.hyperbackground.ui.features.device

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_STYLE2_CUSTOM_DEVICE_LOGO
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_STYLE2_DEVICE_IMAGE
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_STYLE2_UPDATE_BACKGROUND
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.appearance.style2LogoHorizontalOffsetForAlignment
import com.ciallo.hyperbackground.appearance.style2LogoVerticalOffsetForAlignment
import com.ciallo.hyperbackground.appearance.style2TextHorizontalOffsetForAlignment
import com.ciallo.hyperbackground.appearance.style2TextVerticalOffsetForAlignment
import com.ciallo.hyperbackground.appearance.withStyle2LogoHorizontalOffset
import com.ciallo.hyperbackground.appearance.withStyle2LogoVerticalOffset
import com.ciallo.hyperbackground.appearance.withStyle2TextHorizontalOffset
import com.ciallo.hyperbackground.appearance.withStyle2TextVerticalOffset
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppearancePickerPreference
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch

@Composable
internal fun deviceCardCustomSection(
    activity: MainActivity,
    appearance: SettingsAppearanceSettings,
    update: ((SettingsAppearanceSettings) -> SettingsAppearanceSettings) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            SectionTitle(stringResource(R.string.group_device_image))
            AppCard(Modifier.fillMaxWidth()) {
                AppearancePickerPreference(
                    activity = activity,
                    slot = APPEARANCE_SLOT_STYLE2_DEVICE_IMAGE,
                    title = stringResource(R.string.group_device_image),
                    summary = appearance.style2ImageMime.ifBlank { stringResource(R.string.image_not_imported) },
                )
                AppearanceSlider(
                    label = stringResource(R.string.device_image_scale),
                    value = appearance.style2ImageScale.toFloat(),
                    range = 40f..200f,
                    suffix = "%",
                    defaultValue = 100f,
                    onValueChangeFinished = { value -> update { it.copy(style2ImageScale = value.toInt()) } },
                )
            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_background_image))
            AppCard(Modifier.fillMaxWidth()) {
                AppearancePickerPreference(
                    activity = activity,
                    slot = APPEARANCE_SLOT_STYLE2_UPDATE_BACKGROUND,
                    title = stringResource(R.string.bg_parameters),
                    summary = appearance.style2BackgroundMime.ifBlank { stringResource(R.string.image_not_imported) },
                )
                PreferenceVisibility(
                    visible = androidx.compose.runtime.remember(activity.appearanceRevision) {
                        activity.appearanceImageFile(APPEARANCE_SLOT_STYLE2_UPDATE_BACKGROUND).isFile
                    },
                ) {
                    BlurSlider(
                        label = stringResource(R.string.background_image_blur),
                        value = appearance.style2BackgroundBlur,
                        onValueChangeFinished = { value -> update { it.copy(style2BackgroundBlur = value) } },
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.background_image_h_offset),
                        value = appearance.style2BackgroundHorizontalOffset.toFloat(),
                        range = -120f..120f,
                        suffix = "%",
                        defaultValue = 0f,
                        onValueChangeFinished = { value -> update { it.copy(style2BackgroundHorizontalOffset = value.toInt()) } },
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.background_image_v_offset),
                        value = appearance.style2BackgroundVerticalOffset.toFloat(),
                        range = -120f..120f,
                        suffix = "%",
                        defaultValue = 0f,
                        onValueChangeFinished = { value -> update { it.copy(style2BackgroundVerticalOffset = value.toInt()) } },
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.background_image_scale),
                        value = appearance.style2BackgroundScale.toFloat(),
                        range = 40f..200f,
                        suffix = "%",
                        defaultValue = 100f,
                        onValueChangeFinished = { value -> update { it.copy(style2BackgroundScale = value.toInt()) } },
                    )
                }
            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_logo_version))
            AppCard(Modifier.fillMaxWidth()) {
                AppearancePickerPreference(
                    activity = activity,
                    slot = APPEARANCE_SLOT_STYLE2_CUSTOM_DEVICE_LOGO,
                    title = stringResource(R.string.group_logo),
                    summary = appearance.style2LogoMime.ifBlank { stringResource(R.string.logo_not_imported) },
                    logo = true,
                )
                PreferenceDropdown(
                    title = stringResource(R.string.logo_version_alignment),
                    icon = featureIcon(R.string.logo_version_alignment),
                    summary = null,
                    items = listOf(
                        stringResource(R.string.align_left),
                        stringResource(R.string.align_center),
                        stringResource(R.string.align_right),
                    ),
                    selectedIndex = appearance.style2LogoAlignment.coerceIn(0, 2),
                    onSelectedIndexChange = { value -> update { it.copy(style2LogoAlignment = value) } },
                )
                AppearanceSlider(
                    label = stringResource(R.string.logo_version_line_spacing),
                    value = appearance.style2LogoVersionSpacing.toFloat(),
                    range = -120f..120f,
                    suffix = "%",
                    defaultValue = 0f,
                    onValueChangeFinished = { value -> update { it.copy(style2LogoVersionSpacing = value.toInt()) } },
                )
                AppearanceSlider(
                    label = stringResource(R.string.logo_version_h_offset),
                    value = appearance.style2LogoHorizontalOffsetForAlignment().toFloat(),
                    range = -120f..120f,
                    suffix = "%",
                    defaultValue = 0f,
                    onValueChangeFinished = { value -> update { current -> current.withStyle2LogoHorizontalOffset(current.style2LogoAlignment, value.toInt()) } },
                )
                AppearanceSlider(
                    label = stringResource(R.string.logo_version_v_offset),
                    value = appearance.style2LogoVerticalOffsetForAlignment().toFloat(),
                    range = -120f..120f,
                    suffix = "%",
                    defaultValue = 0f,
                    onValueChangeFinished = { value -> update { current -> current.withStyle2LogoVerticalOffset(current.style2LogoAlignment, value.toInt()) } },
                )
            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_text))
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.text_show_custom),
                    icon = featureIcon(R.string.text_show_custom),
                    summary = null,
                    checked = appearance.style2TextEnabled,
                    onCheckedChange = { value -> update { it.copy(style2TextEnabled = value) } },
                )
            }
            PreferenceVisibility(appearance.style2TextEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextFieldRow(
                        label = stringResource(R.string.text_content),
                        value = appearance.style2Text,
                        enabled = appearance.style2TextEnabled,
                        onValueChange = { value -> update { it.copy(style2Text = value) } },
                    )
                    AppCard(Modifier.fillMaxWidth()) {
                        PreferenceSwitch(
                            title = stringResource(R.string.text_independent),
                            icon = featureIcon(R.string.text_independent),
                            summary = null,
                            checked = appearance.style2TextIndependent,
                            onCheckedChange = { value -> update { it.copy(style2TextIndependent = value) } },
                        )
                        AppearanceSlider(
                            label = stringResource(R.string.text_scale),
                            value = appearance.style2TextScale.toFloat(),
                            range = 40f..200f,
                            suffix = "%",
                            defaultValue = 100f,
                            onValueChangeFinished = { value -> update { it.copy(style2TextScale = value.toInt()) } },
                        )
                        PreferenceVisibility(!appearance.style2TextIndependent) {
                            PreferenceDropdown(
                                title = stringResource(R.string.text_position),
                                icon = featureIcon(R.string.text_position),
                                summary = null,
                                items = listOf(
                                    stringResource(R.string.text_position_above),
                                    stringResource(R.string.text_position_below),
                                ),
                                selectedIndex = appearance.style2TextPosition.coerceIn(0, 1),
                                onSelectedIndexChange = { value -> update { it.copy(style2TextPosition = value) } },
                            )
                            PreferenceVisibility(appearance.style2TextPosition == 0) {
                                AppearanceSlider(
                                    label = stringResource(R.string.text_logo_line_spacing),
                                    value = appearance.style2TextSpacingAbove.toFloat(),
                                    range = -120f..120f,
                                    suffix = "%",
                                    defaultValue = 0f,
                                    onValueChangeFinished = { value -> update { it.copy(style2TextSpacingAbove = value.toInt()) } },
                                )
                            }
                            PreferenceVisibility(appearance.style2TextPosition != 0) {
                                AppearanceSlider(
                                    label = stringResource(R.string.text_version_line_spacing),
                                    value = appearance.style2TextSpacingBelow.toFloat(),
                                    range = -120f..120f,
                                    suffix = "%",
                                    defaultValue = 0f,
                                    onValueChangeFinished = { value -> update { it.copy(style2TextSpacingBelow = value.toInt()) } },
                                )
                            }
                        }
                        PreferenceVisibility(appearance.style2TextIndependent) {
                            PreferenceDropdown(
                                title = stringResource(R.string.text_position),
                                icon = featureIcon(R.string.text_position),
                                summary = null,
                                items = listOf(
                                    stringResource(R.string.text_align_center),
                                    stringResource(R.string.align_left),
                                    stringResource(R.string.align_right),
                                ),
                                selectedIndex = appearance.style2TextAlignment.coerceIn(0, 2),
                                onSelectedIndexChange = { value -> update { it.copy(style2TextAlignment = value) } },
                            )
                            AppearanceSlider(
                                label = stringResource(R.string.text_v_offset),
                                value = appearance.style2TextVerticalOffsetForAlignment().toFloat(),
                                range = -120f..120f,
                                suffix = "%",
                                defaultValue = 0f,
                                onValueChangeFinished = { value -> update { current -> current.withStyle2TextVerticalOffset(current.style2TextAlignment, value.toInt()) } },
                            )
                            AppearanceSlider(
                                label = stringResource(R.string.text_h_offset),
                                value = appearance.style2TextHorizontalOffsetForAlignment().toFloat(),
                                range = -120f..120f,
                                suffix = "%",
                                defaultValue = 0f,
                                onValueChangeFinished = { value -> update { current -> current.withStyle2TextHorizontalOffset(current.style2TextAlignment, value.toInt()) } },
                            )
                        }
                    }
                }

            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_text_color_mode))
            AppCard(Modifier.fillMaxWidth()) {
                val colorModes = listOf(
                    stringResource(R.string.color_mode_follow),
                    stringResource(R.string.color_mode_dark),
                    stringResource(R.string.color_mode_light),
                )
                PreferenceDropdown(
                    title = stringResource(R.string.color_mode_logo),
                    icon = featureIcon(R.string.color_mode_logo),
                    summary = null,
                    items = colorModes,
                    selectedIndex = appearance.style2LogoColorMode.coerceIn(0, 2),
                    onSelectedIndexChange = { value -> update { it.copy(style2LogoColorMode = value) } },
                )
                PreferenceDropdown(
                    title = stringResource(R.string.color_mode_version),
                    icon = featureIcon(R.string.color_mode_version),
                    summary = null,
                    items = colorModes,
                    selectedIndex = appearance.style2VersionColorMode.coerceIn(0, 2),
                    onSelectedIndexChange = { value -> update { it.copy(style2VersionColorMode = value) } },
                )
                PreferenceDropdown(
                    title = stringResource(R.string.color_mode_text),
                    icon = featureIcon(R.string.color_mode_text),
                    summary = null,
                    items = colorModes,
                    selectedIndex = appearance.style2TextColorMode.coerceIn(0, 2),
                    onSelectedIndexChange = { value -> update { it.copy(style2TextColorMode = value) } },
                )
            }
        }
    }
}
