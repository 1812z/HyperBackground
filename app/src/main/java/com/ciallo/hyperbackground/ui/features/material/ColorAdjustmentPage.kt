package com.ciallo.hyperbackground.ui.features.material

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import com.ciallo.hyperbackground.ui.features.*

/** Colors are independent of background media, including unified and inherited background modes. */
@Composable
internal fun ColorAdjustmentPage(activity: MainActivity, padding: PaddingValues) {
    FeatureList(padding = padding) {
        item {
            SectionTitle(stringResource(R.string.feature_color_global))
            BackgroundModeCard(activity, packageName = null)
        }
        item { MiuixPaletteCard(activity) }
    }
}

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun AppColorPage(activity: MainActivity, padding: PaddingValues, packageName: String, open: (String) -> Unit) {
    FeatureList(padding = padding) {
        item { BackgroundModeCard(activity, packageName) }
        item { MiuixPaletteCard(activity, packageName) }
    }
}

