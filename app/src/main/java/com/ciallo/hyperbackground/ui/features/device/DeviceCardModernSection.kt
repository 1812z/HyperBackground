package com.ciallo.hyperbackground.ui.features.device

import com.ciallo.hyperbackground.appearance.DEVICE_INTERFACE_STYLE_TWO
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.AppCard

@Composable
internal fun deviceCardModernSection(
    activity: MainActivity,
    appearance: SettingsAppearanceSettings,
    update: ((SettingsAppearanceSettings) -> SettingsAppearanceSettings) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            SectionTitle(stringResource(R.string.group_text))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextFieldRow(
                    label = stringResource(R.string.cos_card_title),
                    value = appearance.cosCardTitle,
                    enabled = appearance.deviceInterfaceStyle == DEVICE_INTERFACE_STYLE_TWO,
                    onValueChange = { value -> update { it.copy(cosCardTitle = value) } },
                )
                TextFieldRow(
                    label = stringResource(R.string.cos_card_subtitle),
                    value = appearance.cosCardSubtitle,
                    enabled = appearance.deviceInterfaceStyle == DEVICE_INTERFACE_STYLE_TWO,
                    onValueChange = { value -> update { it.copy(cosCardSubtitle = value) } },
                )
                TextFieldRow(
                    label = stringResource(R.string.cos_card_signature),
                    value = appearance.cosCardSignature,
                    enabled = appearance.deviceInterfaceStyle == DEVICE_INTERFACE_STYLE_TWO,
                    onValueChange = { value -> update { it.copy(cosCardSignature = value) } },
                )
            }
        }
    }
}
