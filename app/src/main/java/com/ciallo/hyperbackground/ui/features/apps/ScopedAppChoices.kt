package com.ciallo.hyperbackground.ui.features.apps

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
import androidx.compose.ui.Alignment
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import com.ciallo.hyperbackground.ui.pages.readScopePackagesResult
import com.ciallo.hyperbackground.ui.imageVector
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared app choices for settings that use the live LSPosed scope. */
@Composable
internal fun ScopedAppChoices(
    activity: MainActivity,
    include: (String) -> Boolean = { true },
    summary: @Composable (String) -> String? = { null },
    onSelect: (String) -> Unit,
) {
    val corePackages = listOf(
        BackgroundContract.PACKAGE_SETTINGS,
        BackgroundContract.PACKAGE_CONTACTS,
        BackgroundContract.PACKAGE_MMS,
        BackgroundContract.PACKAGE_CALENDAR,
    )
    val pinned = listOf(
        BackgroundContract.PACKAGE_SETTINGS to R.string.nav_settings,
        BackgroundContract.PACKAGE_CONTACTS to R.string.background_contacts,
        BackgroundContract.PACKAGE_MMS to R.string.background_mms,
        BackgroundContract.PACKAGE_CALENDAR to R.string.background_calendar,
    )
    var apps by remember { mutableStateOf<List<ScopedApp>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var scopeRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val listener: (XposedService?) -> Unit = { scopeRevision++ }
        HyperBackgroundApp.addServiceListener(listener)
        onDispose { HyperBackgroundApp.removeServiceListener(listener) }
    }
    LaunchedEffect(scopeRevision) {
        try {
            val scope = readScopePackagesResult().getOrThrow()
            val packages = (corePackages + scope).distinct()
            val loaded = withContext(Dispatchers.IO) { loadScopedApps(activity, packages) }
            apps = loaded
            loadFailed = false
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        }
    }
    val loadedApps = apps
    if (loadedApps == null && !loadFailed) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        // Always leave the built-in app choices usable if LSPosed query fails.
        pinned.forEach { (pkg, label) ->
            val app = loadedApps?.find { it.packageName == pkg }
            ScopedAppRow(stringResource(label), app, label, summary(pkg)) { onSelect(pkg) }
        }
        loadedApps.orEmpty().filter { it.packageName !in corePackages && include(it.packageName) }.forEach { app ->
            ScopedAppRow(app.label, app, R.string.app_scope_title, summary(app.packageName)) { onSelect(app.packageName) }
        }
        if (loadFailed) Text(stringResource(R.string.palette_app_load_failed), modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun ScopedAppRow(title: String, app: ScopedApp?, fallbackLabel: Int, summary: String?, onClick: () -> Unit) {
    val icon = app?.icon
    BasicComponent(
        title = title,
        summary = summary,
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

