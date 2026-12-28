package com.ciallo.hyperbackground.ui.features.device

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.ui.components.SliderPreference
import com.ciallo.hyperbackground.ui.components.AppTextField



/**
 * 带本地状态的滑块：拖动时更新本地状态使滑块实时跟手，松手时才落库。
 * 与 背景参数页 中 `remember` 驱动滑块的写法一致，避免只在松手时才刷新导致拖动无动画。
 */
@Composable
internal fun AppearanceSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    suffix: String = "%",
    defaultValue: Float,
    onValueChangeFinished: (Float) -> Unit,
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    SliderPreference(
        label = label,
        value = local,
        range = range,
        suffix = suffix,
        defaultValue = defaultValue,
        onValueChange = { local = it },
        onValueChangeFinished = onValueChangeFinished,
    )
}

/** 背景模糊滑块：0..25dp，与源码取值范围一致（本项目滑块按整数 dp 展示）。 */
@Composable
internal fun BlurSlider(
    label: String,
    value: Float,
    onValueChangeFinished: (Float) -> Unit,
) {
    AppearanceSlider(
        label = label,
        value = value,
        range = 0f..25f,
        suffix = "dp",
        defaultValue = 0f,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/** 单行文本输入：照搬源码 TutorialCardTextField，用 Miuix TextField。 */
@Composable
internal fun TextFieldRow(label: String, value: String, enabled: Boolean = true, onValueChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    AppTextField(
        value = text,
        onValueChange = { next -> if (enabled) { text = next; onValueChange(next) } },
        enabled = enabled,
        label = label,
        useLabelAsPlaceholder = true,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
