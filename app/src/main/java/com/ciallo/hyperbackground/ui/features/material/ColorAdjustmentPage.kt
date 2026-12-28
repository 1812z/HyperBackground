package com.ciallo.hyperbackground.ui.features.material

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.HyperBackgroundApp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import com.ciallo.hyperbackground.ui.features.*
import com.ciallo.hyperbackground.ui.features.apps.ScopedApp
import com.ciallo.hyperbackground.ui.features.apps.loadScopedApps
import androidx.compose.ui.Alignment
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import com.ciallo.hyperbackground.ui.pages.readScopePackages
import com.ciallo.hyperbackground.ui.imageVector
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Colors are independent from background-media selection, but keep the same unified-mode rules. */
@Composable
internal fun ColorAdjustmentPage(activity: MainActivity, padding: PaddingValues, open: (String) -> Unit) {
    val unified = activity.config.getBoolean(BackgroundContract.UNIFIED, false)
    val corePackages = listOf(
        BackgroundContract.PACKAGE_SETTINGS,
        BackgroundContract.PACKAGE_CONTACTS,
        BackgroundContract.PACKAGE_MMS,
    )
    val pinned = listOf(
        BackgroundContract.PACKAGE_SETTINGS to R.string.nav_settings,
        BackgroundContract.PACKAGE_CONTACTS to R.string.background_contacts,
        BackgroundContract.PACKAGE_MMS to R.string.background_mms,
    )
    var apps by remember { mutableStateOf<List<ScopedApp>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var scopeRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val listener: (XposedService?) -> Unit = { scopeRevision++ }
        HyperBackgroundApp.addServiceListener(listener)
        onDispose { HyperBackgroundApp.removeServiceListener(listener) }
    }
    LaunchedEffect(unified, scopeRevision) {
        if (!unified) {
            val packages = (corePackages + readScopePackages()).distinct()
            try {
                val loaded = withContext(Dispatchers.IO) { loadScopedApps(activity, packages) }
                apps = loaded
                loadFailed = false
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                loadFailed = true
            }
        }
    }
    FeatureList(padding = padding) {
        item {
            SectionTitle(stringResource(if (unified) R.string.feature_color_global else R.string.feature_color_default))
            BackgroundModeCard(activity, packageName = null)
        }
        item { MiuixPaletteCard(activity) }
        item(key = "color-scope-apps") {
            PreferenceVisibility(!unified) {
                SectionTitle(stringResource(R.string.per_app))
                AppCard(Modifier.fillMaxWidth()) {
                    val loadedApps = apps
                    if (loadedApps == null) {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            if (loadFailed) Text(stringResource(R.string.palette_app_load_failed))
                            else CircularProgressIndicator()
                        }
                    } else {
                    pinned.forEach { (pkg, label) ->
                        val app = loadedApps.find { it.packageName == pkg }
                        ColorAppRow(stringResource(label), app, label) { open(FeatureRoutes.appColor(pkg)) }
                    }
                    loadedApps.filterNot { it.packageName in corePackages }.forEach { app ->
                        ColorAppRow(app.label, app, R.string.app_scope_title) { open(FeatureRoutes.appColor(app.packageName)) }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorAppRow(title: String, app: ScopedApp?, fallbackLabel: Int, onClick: () -> Unit) {
    val icon = app?.icon
    BasicComponent(
        title = title,
        insideMargin = SettingsItemMargin,
        startAction = {
            if (icon != null) Image(icon, null, Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)))
            else SettingsIcon(featureIcon(fallbackLabel))
        },
        endActions = {
            Icon(
                imageVector = MiuixIcons.Symbol.Next.imageVector,
                contentDescription = null,
                modifier = Modifier.size(width = 10.dp, height = 16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        onClick = onClick,
    )
}

@Composable
internal fun AppColorPage(activity: MainActivity, padding: PaddingValues, packageName: String, open: (String) -> Unit) {
    FeatureList(padding = padding) {
        item {
            val unified = activity.config.getBoolean(BackgroundContract.UNIFIED, false)
            PreferenceVisibility(unified) {
                AppCard(Modifier.fillMaxWidth()) {
                    SettingsActionWithArrow(
                        title = stringResource(R.string.feature_color_global),
                        icon = featureIcon(R.string.feature_color_adjustment),
                        onClick = { open(FeatureRoutes.COLOR_ADJUSTMENT) },
                    )
                }
            }
            PreferenceVisibility(!unified) {
                BackgroundModeCard(activity, packageName)
            }
        }
    }
}
