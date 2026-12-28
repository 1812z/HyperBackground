package com.ciallo.hyperbackground.ui.features.device

import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_ONE
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_CUSTOM_DEVICE_LOGO
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_DEVICE_IMAGE
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_STYLE1_UPDATE_BACKGROUND
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppearancePickerPreference
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.AppCard

@Composable
internal fun deviceCardTutorialSection(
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
                    slot = APPEARANCE_SLOT_DEVICE_IMAGE,
                    title = stringResource(R.string.group_device_image),
                    summary = appearance.tutorialCardImageMime.ifBlank { stringResource(R.string.image_not_imported) },
                )
                AppearanceSlider(
                    label = stringResource(R.string.device_image_scale),
                    value = appearance.tutorialCardImageScale.toFloat(),
                    range = 40f..200f,
                    suffix = "%",
                    defaultValue = 100f,
                    onValueChangeFinished = { value -> update { it.copy(tutorialCardImageScale = value.toInt()) } },
                )
                AppearanceSlider(
                    label = stringResource(R.string.device_image_logo_spacing),
                    value = appearance.tutorialCardImageLogoSpacing.toFloat(),
                    range = -120f..120f,
                    suffix = "%",
                    defaultValue = 0f,
                    onValueChangeFinished = { value -> update { it.copy(tutorialCardImageLogoSpacing = value.toInt()) } },
                )
            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_background_image))
            AppCard(Modifier.fillMaxWidth()) {
                AppearancePickerPreference(
                    activity = activity,
                    slot = APPEARANCE_SLOT_STYLE1_UPDATE_BACKGROUND,
                    title = stringResource(R.string.bg_parameters),
                    summary = appearance.tutorialCardBackgroundMime.ifBlank { stringResource(R.string.image_not_imported) },
                )
                PreferenceVisibility(
                    visible = androidx.compose.runtime.remember(activity.appearanceRevision) {
                        activity.appearanceImageFile(APPEARANCE_SLOT_STYLE1_UPDATE_BACKGROUND).isFile
                    },
                ) {
                    BlurSlider(
                        label = stringResource(R.string.background_image_blur),
                        value = appearance.tutorialCardBackgroundBlur,
                        onValueChangeFinished = { value -> update { it.copy(tutorialCardBackgroundBlur = value) } },
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.background_image_h_offset),
                        value = appearance.tutorialCardBackgroundHorizontalOffset.toFloat(),
                        range = -120f..120f,
                        suffix = "%",
                        defaultValue = 0f,
                        onValueChangeFinished = { value -> update { it.copy(tutorialCardBackgroundHorizontalOffset = value.toInt()) } },
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.background_image_v_offset),
                        value = appearance.tutorialCardBackgroundVerticalOffset.toFloat(),
                        range = -120f..120f,
                        suffix = "%",
                        defaultValue = 0f,
                        onValueChangeFinished = { value -> update { it.copy(tutorialCardBackgroundVerticalOffset = value.toInt()) } },
                    )
                    AppearanceSlider(
                        label = stringResource(R.string.background_image_scale),
                        value = appearance.tutorialCardBackgroundScale.toFloat(),
                        range = 40f..200f,
                        suffix = "%",
                        defaultValue = 100f,
                        onValueChangeFinished = { value -> update { it.copy(tutorialCardBackgroundScale = value.toInt()) } },
                    )
                }
            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_logo))
            AppCard(Modifier.fillMaxWidth()) {
                AppearancePickerPreference(
                    activity = activity,
                    slot = APPEARANCE_SLOT_CUSTOM_DEVICE_LOGO,
                    title = stringResource(R.string.group_logo),
                    summary = appearance.tutorialCardLogoMime.ifBlank { stringResource(R.string.logo_not_imported) },
                    logo = true,
                )
                AppearanceSlider(
                    label = stringResource(R.string.logo_scale),
                    value = appearance.tutorialCardLogoScale.toFloat(),
                    range = 40f..200f,
                    suffix = "%",
                    defaultValue = 100f,
                    onValueChangeFinished = { value -> update { it.copy(tutorialCardLogoScale = value.toInt()) } },
                )
                AppearanceSlider(
                    label = stringResource(R.string.logo_v_offset),
                    value = appearance.tutorialCardLogoVerticalOffset.toFloat(),
                    range = -120f..120f,
                    suffix = "%",
                    defaultValue = 0f,
                    onValueChangeFinished = { value -> update { it.copy(tutorialCardLogoVerticalOffset = value.toInt()) } },
                )
            }
        }
        Column {
            SectionTitle(stringResource(R.string.group_bottom_mark))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppCard(Modifier.fillMaxWidth()) {
                    AppearanceSlider(
                        label = stringResource(R.string.bottom_logo_text_spacing),
                        value = appearance.tutorialCardTextSpacing.toFloat(),
                        range = -120f..120f,
                        suffix = "%",
                        defaultValue = 0f,
                        onValueChangeFinished = { value -> update { it.copy(tutorialCardTextSpacing = value.toInt()) } },
                    )
                }
                TextFieldRow(
                    label = stringResource(R.string.signature),
                    value = appearance.tutorialCardAuthor,
                    enabled = appearance.deviceInterfaceStyle == DEVICE_INTERFACE_STYLE_ONE,
                    onValueChange = { value -> update { it.copy(tutorialCardAuthor = value) } },
                )
            }
        }
    }
}
