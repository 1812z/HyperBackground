package com.ciallo.hyperbackground.ui.features.background

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import com.ciallo.hyperbackground.ui.features.*
import com.ciallo.hyperbackground.ui.features.apps.ScopedAppChoices

@Composable
internal fun BackgroundsPage(activity: MainActivity, padding: PaddingValues, open: (String) -> Unit) {
    val config = activity.config
    var unified by remember(activity.revision) { mutableStateOf(config.getBoolean(BackgroundContract.UNIFIED, false)) }
    FeatureList(padding = padding) {
        item {
            SectionTitle(stringResource(R.string.bg_options))
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceSwitch(stringResource(R.string.one_background),
                    if (unified) stringResource(R.string.unified_background_hint) else null, featureIcon(R.string.one_background), unified) {
                    config.edit().putBoolean(BackgroundContract.UNIFIED, it).apply()
                    unified = it
                    config.onBackgroundScopeChanged()
                    activity.refreshUi()
                }
                BackgroundSourceSettings(activity, BackgroundContract.GLOBAL, title = stringResource(R.string.bg_parameters),
                    summary = stringResource(R.string.background_global_summary))
            }
        }
        item(key = "background-per-app") {
            PreferenceVisibility(!unified) {
                SectionTitle(stringResource(R.string.per_app))
                AppCard(Modifier.fillMaxWidth()) {
                    ScopedAppChoices(
                        activity = activity,
                        include = { BackgroundContract.isAppSlot(BackgroundContract.appSlot(it)) },
                        summary = { selectedBackgroundSourceLabel(activity, BackgroundContract.settingsSlotForApp(it)) },
                    ) { pkg -> open(FeatureRoutes.appBackground(pkg)) }
                }
            }
        }
    }
}
