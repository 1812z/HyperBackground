package com.ciallo.hyperbackground.ui.features.material

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.CardCornerSettings
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SliderPreference
import com.ciallo.hyperbackground.ui.features.FeatureList
import kotlin.math.roundToInt

/** Shared card geometry, independent of either glass material's optical radius. */
@Composable
internal fun CardCustomizationPage(activity: MainActivity, padding: PaddingValues) {
    val corners = activity.appearance.cardCorners
    FeatureList(padding = padding) {
        item {
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.card_corner_custom),
                    summary = null,
                    icon = null,
                    checked = corners.enabled,
                    onCheckedChange = { enabled ->
                        activity.updateAppearance { it.copy(cardCorners = it.cardCorners.copy(enabled = enabled)) }
                    },
                )
                PreferenceVisibility(corners.enabled) {
                    var radius by remember(corners.radiusDp) { mutableFloatStateOf(corners.radiusDp.toFloat()) }
                    SliderPreference(
                        label = stringResource(R.string.card_corner_radius),
                        value = radius,
                        range = CardCornerSettings.MIN_DP.toFloat()..CardCornerSettings.MAX_DP.toFloat(),
                        suffix = "dp",
                        defaultValue = CardCornerSettings.DEFAULT_DP.toFloat(),
                        onValueChange = { radius = it },
                        onValueChangeFinished = { value ->
                            activity.updateAppearance {
                                it.copy(cardCorners = it.cardCorners.copy(radiusDp = value.roundToInt()).normalized())
                            }
                        },
                    )
                }
            }
        }
    }
}
