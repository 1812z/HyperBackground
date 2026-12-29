package com.ciallo.hyperbackground.ui.features.device

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.SettingsHomeLayoutConfig as C
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import kotlin.math.roundToInt

@Composable
internal fun SettingsHomeLayoutSection(activity: MainActivity) {
    val prefs = activity.config
    var mode by remember(activity.revision) { mutableIntStateOf(if (prefs.getInt(C.MODE, C.SYSTEM) == C.DOUBLE) C.DOUBLE else C.SYSTEM) }
    var height by remember(activity.revision) { mutableFloatStateOf(C.height(prefs.getInt(C.HEIGHT, C.DEFAULT_DP)).toFloat()) }
    var info by remember(activity.revision) { mutableStateOf(prefs.getBoolean(C.DEVICE_INFO, false)) }
    SectionTitle(stringResource(R.string.home_layout_section))
    AppCard(Modifier.fillMaxWidth()) {
        PreferenceDropdown(title = stringResource(R.string.home_layout_selection), icon = null, summary = null,
            items = listOf(stringResource(R.string.home_layout_system), stringResource(R.string.home_layout_double)),
            selectedIndex = mode, onSelectedIndexChange = { mode = it; prefs.edit().putInt(C.MODE, it).apply() })
        PreferenceVisibility(mode == C.DOUBLE) {
            SliderPreference(label = stringResource(R.string.home_layout_height), value = height, suffix = " dp",
                range = C.MIN_DP.toFloat()..C.MAX_DP.toFloat(), defaultValue = C.DEFAULT_DP.toFloat(),
                onValueChange = { height = it }, onValueChangeFinished = { prefs.edit().putInt(C.HEIGHT, C.height(it.roundToInt())).apply() })
        }
        PreferenceSwitch(title = stringResource(R.string.home_layout_device_info), icon = null, summary = null,
            checked = info, onCheckedChange = { info = it; prefs.edit().putBoolean(C.DEVICE_INFO, it).apply() })
    }
}
