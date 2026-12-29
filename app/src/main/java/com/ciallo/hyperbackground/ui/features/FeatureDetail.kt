package com.ciallo.hyperbackground.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.navigation.DetailPageScaffold
import com.ciallo.hyperbackground.ui.features.apps.*
import com.ciallo.hyperbackground.ui.features.background.*
import com.ciallo.hyperbackground.ui.features.device.*
import com.ciallo.hyperbackground.ui.features.material.*
import com.ciallo.hyperbackground.ui.features.random.RandomBackgroundPage

@Composable
internal fun FeatureDetail(activity: MainActivity, route: String, open: (String) -> Unit, back: () -> Unit) {
    if (route == FeatureRoutes.CARD_MATERIAL || route == FeatureRoutes.SOFT_GLASS || route == FeatureRoutes.COMPONENTS) {
        key(route) {
            MaterialEditor(activity, onBack = back, initialTab = if (route == FeatureRoutes.COMPONENTS) 2 else 0)
        }
        return
    }
    val componentsPackage = route.takeIf { it.startsWith(FeatureRoutes.APP_COMPONENTS) }?.removePrefix(FeatureRoutes.APP_COMPONENTS)
    val scopedPackage = route.takeIf { it.startsWith(FeatureRoutes.SCOPE_DETAIL) }?.removePrefix(FeatureRoutes.SCOPE_DETAIL)
    val colorPackage = route.takeIf { it.startsWith(FeatureRoutes.COLOR_APP) }?.removePrefix(FeatureRoutes.COLOR_APP)
    val wallpaperPackage = route.takeIf { it.startsWith(FeatureRoutes.APP_BACKGROUND) }
        ?.removePrefix(FeatureRoutes.APP_BACKGROUND)
        ?.takeIf { BackgroundContract.isAppSlot(BackgroundContract.appSlot(it)) }
    val appPackage = scopedPackage ?: colorPackage ?: wallpaperPackage
    val title = if (componentsPackage != null) stringResource(R.string.app_components) else if (appPackage != null) scopedAppLabel(activity, appPackage) else stringResource(when (route) {
        FeatureRoutes.BACKGROUNDS -> R.string.bg_title
        FeatureRoutes.MODULE_ENTRY -> R.string.module_entry_title
        FeatureRoutes.SETTINGS_APP -> R.string.nav_settings
        FeatureRoutes.SETTINGS_HOME -> R.string.background_home
        FeatureRoutes.CONTACTS_APP -> R.string.background_contacts
        FeatureRoutes.SMS_APP -> R.string.background_mms
        FeatureRoutes.CALENDAR_APP -> R.string.background_calendar
        FeatureRoutes.DEVICE_CARD -> R.string.device_card_title
        FeatureRoutes.DEVICE_INFO -> R.string.device_info_title
        FeatureRoutes.TOP -> R.string.top_gradient
        FeatureRoutes.BOTTOM -> R.string.bottom_gradient
        FeatureRoutes.RANDOM -> R.string.random_background
        FeatureRoutes.COLOR_ADJUSTMENT -> R.string.feature_color_adjustment
        FeatureRoutes.CARD_CUSTOMIZATION -> R.string.card_customization_title
        else -> R.string.app_scope_title
    })

    key(route) { DetailPageScaffold(title, back) { padding ->
        when (route) {
            FeatureRoutes.BACKGROUNDS -> BackgroundsPage(activity, padding)
            FeatureRoutes.SETTINGS_APP -> FeatureList(padding = padding) {
                item { AppCard(Modifier.fillMaxWidth()) {
                    FeatureLink(R.string.background_home, FeatureRoutes.SETTINGS_HOME, open)
                    FeatureLink(R.string.device_card_title, FeatureRoutes.DEVICE_CARD, open)
                    FeatureLink(R.string.device_info_title, FeatureRoutes.DEVICE_INFO, open)
                    FeatureLink(R.string.module_entry_title, FeatureRoutes.MODULE_ENTRY, open)
                } }
            }
            FeatureRoutes.SETTINGS_HOME, FeatureRoutes.CONTACTS_APP, FeatureRoutes.SMS_APP, FeatureRoutes.CALENDAR_APP -> {
                val slot = when (route) {
                    FeatureRoutes.SETTINGS_HOME -> BackgroundContract.HOME
                    FeatureRoutes.CONTACTS_APP -> BackgroundContract.CONTACTS
                    FeatureRoutes.CALENDAR_APP -> BackgroundContract.CALENDAR
                    else -> BackgroundContract.MMS
                }
                BackgroundDetailPage(activity, padding = padding, slot = slot, revision = activity.revision,
                    openGlobal = { open(FeatureRoutes.BACKGROUNDS) }, beforeBackground = {
                        if (route == FeatureRoutes.SETTINGS_HOME) item(key = "home-layout") { SettingsHomeLayoutSection(activity) }
                    })
            }
            FeatureRoutes.DEVICE_CARD -> DeviceCardPage(activity, padding = padding)
            FeatureRoutes.MODULE_ENTRY -> com.ciallo.hyperbackground.ui.modules.ModuleEntryPreferences(activity, padding)
            FeatureRoutes.DEVICE_INFO -> DeviceInfoPage(activity, padding = padding)
            FeatureRoutes.TOP, FeatureRoutes.BOTTOM -> GradientPage(activity, padding, top = route == FeatureRoutes.TOP)
            FeatureRoutes.RANDOM -> RandomBackgroundPage(activity, padding = padding)
            FeatureRoutes.COLOR_ADJUSTMENT -> ColorAdjustmentPage(activity, padding)
            FeatureRoutes.CARD_CUSTOMIZATION -> CardCustomizationPage(activity, padding)
            FeatureRoutes.APP_SCOPE -> AppScopePage(activity, padding = padding) { open(FeatureRoutes.scope(it)) }
            else -> when {
                !componentsPackage.isNullOrBlank() -> AppComponentsPage(activity, componentsPackage, padding = padding)
                !scopedPackage.isNullOrBlank() -> AppScopeDetailPage(activity, scopedPackage, padding, open)
                wallpaperPackage != null -> BackgroundDetailPage(
                    activity, padding = padding, slot = BackgroundContract.settingsSlotForApp(wallpaperPackage),
                    revision = activity.revision, openGlobal = { open(FeatureRoutes.BACKGROUNDS) },
                )
                !colorPackage.isNullOrBlank() -> AppColorPage(activity, padding, colorPackage, open)
                else -> Unit
            }
        }
    } }
}
