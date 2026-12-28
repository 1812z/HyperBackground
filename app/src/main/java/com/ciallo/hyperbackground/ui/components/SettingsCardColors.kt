package com.ciallo.hyperbackground.ui.components

import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SYSTEM
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.DEFAULT_CARD_BLUR
import com.ciallo.hyperbackground.ui.MainActivity
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared label mapping for the dropdown, inherited state and homepage status. */
internal fun materialTypeLabel(type: Int): Int = when (type) {
    CARD_BACKGROUND_COLOR -> R.string.settings_card_custom
    CARD_BACKGROUND_FROST -> R.string.settings_card_frost
    CARD_BACKGROUND_SOFT_GLASS -> R.string.settings_card_soft_glass
    CARD_BACKGROUND_LIQUID -> R.string.liquid_glass
    else -> R.string.settings_card_system
}

@Composable
internal fun MaterialTypePreference(activity: MainActivity, dark: Boolean) {
    val settings = activity.appearance
    val types = listOf(CARD_BACKGROUND_SYSTEM, CARD_BACKGROUND_COLOR, CARD_BACKGROUND_FROST, CARD_BACKGROUND_SOFT_GLASS, CARD_BACKGROUND_LIQUID)
    PreferenceDropdown(
        title = stringResource(R.string.material_type),
        icon = null,
        summary = null,
        items = types.map { stringResource(materialTypeLabel(it)) },
        selectedIndex = types.indexOf(settings.cardMaterialType(dark)).coerceAtLeast(0),
        onSelectedIndexChange = { index ->
            activity.updateAppearance { it.withCardMaterialType(dark, types[index]) }
        },
    )
}

@Composable
fun CardBlurPreference(
    label: String,
    radius: Int,
    default: Int = DEFAULT_CARD_BLUR,
    onSave: (Int) -> Unit,
) {
    var value by remember(radius) { mutableFloatStateOf(radius.toFloat()) }
    SliderPreference(
        label = label,
        value = value,
        range = 0f..80f,
        defaultValue = default.toFloat(),
        onValueChange = { value = it },
        onValueChangeFinished = { onSave(it.toInt()) },
    )
}

@Composable
fun CardColorPreference(
    title: String,
    color: Int,
    onReset: (() -> Unit)? = null,
    onSave: (Int) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    BasicComponent(
        title = title,
        startAction = { SettingsIcon(featureIcon(R.string.settings_theme)) },
        summary = "#${color.toUInt().toString(16).padStart(8, '0').uppercase()}",
        endActions = { CardColorSwatch(Color(color)) },
        onClick = { show = true },
    )
    ColorPaletteDialog(
        show = show,
        title = title,
        initialColor = Color(color),
        onDismiss = { show = false },
        onReset = onReset?.let { reset -> { reset(); show = false } },
        onSave = { selected ->
            onSave(selected.toArgb())
            show = false
        },
    )
}

@Composable
private fun CardColorSwatch(color: Color) {
    val shape = RoundedCornerShape(8.dp)
    Canvas(
        Modifier.size(36.dp).clip(shape)
            .border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.2f), shape),
    ) {
        val tile = size.width / 4f
        for (row in 0..3) for (column in 0..3) {
            drawRect(
                color = if ((row + column) % 2 == 0) Color.White else Color.LightGray,
                topLeft = Offset(column * tile, row * tile),
                size = Size(tile, tile),
            )
        }
        drawRect(color)
    }
}
