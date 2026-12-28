package com.ciallo.hyperbackground.ui.features

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*

@Composable
internal fun FeatureOverview(activity: MainActivity, modifier: Modifier, padding: PaddingValues, open: (String) -> Unit) {
    FeatureList(modifier, padding) {
        item {
            SectionTitle(stringResource(R.string.bg_options))
            AppCard(Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(stringResource(R.string.bg_title), MiuixIcons.Symbol.Image.imageVector) { open(FeatureRoutes.BACKGROUNDS) }
                SettingsActionWithArrow(stringResource(R.string.random_background), MiuixIcons.Symbol.Refresh.imageVector) { open(FeatureRoutes.RANDOM) }
            }
        }
        item {
            SectionTitle(stringResource(R.string.material_label))
            AppCard(Modifier.fillMaxWidth()) {
                FeatureLink(R.string.top_gradient, FeatureRoutes.TOP, open)
                FeatureLink(R.string.bottom_gradient, FeatureRoutes.BOTTOM, open)
                FeatureLink(R.string.settings_card_background, FeatureRoutes.CARD_MATERIAL, open)
                FeatureLink(R.string.card_customization_title, FeatureRoutes.CARD_CUSTOMIZATION, open)
                FeatureLink(R.string.feature_color_adjustment, FeatureRoutes.COLOR_ADJUSTMENT, open)
            }
        }
        item {
            SectionTitle(stringResource(R.string.dynamic_scope_title))
            AppCard(Modifier.fillMaxWidth()) { FeatureLink(R.string.app_scope_title, FeatureRoutes.APP_SCOPE, open) }
        }
    }
}

@Composable
internal fun FeatureList(modifier: Modifier = Modifier, padding: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(
        start = 16.dp, end = 16.dp,
        top = padding.calculateTopPadding() + 8.dp,
        bottom = padding.calculateBottomPadding() + 28.dp
    ), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
internal fun FeatureLink(@StringRes title: Int, id: String, open: (String) -> Unit) =
    SettingsActionWithArrow(title = stringResource(title), icon = featureIcon(title)) { open(id) }
