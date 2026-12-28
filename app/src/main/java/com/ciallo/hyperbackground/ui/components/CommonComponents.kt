package com.ciallo.hyperbackground.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.ciallo.hyperbackground.ui.MainActivity
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt



/** Full-bleed group: the MIUIX row itself applies its content Insets after indication.
 * Never add a wrapper's inside padding or inter-row spacing; it creates an untappable rim.
 */
@Composable
fun UiCard(activity: MainActivity, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    AppCard(
        modifier = modifier,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(
            color = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = activity.cardOpacity),
            contentColor = MiuixTheme.colorScheme.onSurfaceContainer,
        ),
        glassOnCustomSurface = true,
        content = content,
    )
}

/**
 * 统一滑块条目。传 [defaultValue]（页面级滑块）时数值右侧带 ArrowRight，点击条目任意空白区域
 * 弹出数值输入弹窗（范围提示 + 恢复默认/取消/保存）；弹窗内部的滑块不传该参数，保持纯滑条。
 * [decimal] 为小数模式：0.1 步进显示与量化，用于 -50..50 的柔光玻璃百分比刻度。
 */
@Composable
fun SliderPreference(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    suffix: String = "",
    defaultValue: Float? = null,
    decimal: Boolean = false,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
) {
    PreferenceSlider(
        title = label,
        icon = null,
        value = value,
        valueText = formatSliderValue(value, decimal) + suffix,
        valueRange = range,
        steps = if (decimal) ((range.endInclusive - range.start) * 10).roundToInt().minus(1).coerceAtLeast(0)
            else (range.endInclusive - range.start).roundToInt().minus(1).coerceAtLeast(0),
        resetVisible = defaultValue != null,
        onReset = defaultValue?.let { default -> {
            onValueChange(default)
            onValueChangeFinished(default)
        } },
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
    )

}

private fun formatSliderValue(value: Float, decimal: Boolean): String =
    if (decimal) String.format(Locale.ROOT, "%.1f", value) else value.roundToInt().toString()
