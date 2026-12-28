package com.ciallo.hyperbackground.ui.features.random

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.HyperBackgroundApp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.BackgroundSourceDropdown
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SettingsIcon
import com.ciallo.hyperbackground.ui.components.SettingsItemMargin
import com.ciallo.hyperbackground.ui.features.apps.scopedAppLabel
import com.ciallo.hyperbackground.ui.features.featureIcon
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.pages.readScopePackages
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.GridView

/** Provider-page remote control. exactly the same saved choices as the background detail pages. */
@Composable
internal fun RandomSlotControls(activity: MainActivity) {
    val config = activity.config
    val revision = activity.revision
    val unified = remember(revision) { config.getBoolean(BackgroundContract.UNIFIED, false) }
    val roots = listOf(
        BackgroundContract.GLOBAL to R.string.background_global,
        BackgroundContract.RANDOM_SLOT_UI to R.string.module_background,
    )
    // Dialpad uses its own native/manual mode and never participates in shared random images.
    val appSlots = listOf(
        BackgroundContract.HOME to R.string.background_home,
        BackgroundContract.DEVICE to R.string.background_device,
        BackgroundContract.CONTACTS to R.string.background_contacts,
        BackgroundContract.MMS to R.string.background_mms,
        BackgroundContract.MMS_CHAT to R.string.background_mms_chat,
        BackgroundContract.CALENDAR to R.string.background_calendar,
    )
    val knownPackages = setOf(
        BackgroundContract.PACKAGE_SETTINGS,
        BackgroundContract.PACKAGE_CONTACTS,
        BackgroundContract.PACKAGE_MMS,
        BackgroundContract.PACKAGE_CALENDAR,
    )
    var slotsExpanded by remember { mutableStateOf(false) }
    var scopeVersion by remember { mutableIntStateOf(0) }
    var otherApps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    DisposableEffect(Unit) {
        val listener: (XposedService?) -> Unit = { scopeVersion++ }
        HyperBackgroundApp.addServiceListener(listener)
        onDispose { HyperBackgroundApp.removeServiceListener(listener) }
    }
    LaunchedEffect(scopeVersion) {
        val packages = readScopePackages().filterNot { it in knownPackages || it == activity.packageName }
        otherApps = withContext(Dispatchers.IO) {
            packages.map { BackgroundContract.appSlot(it) to scopedAppLabel(activity, it) }
                .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        }
    }
    val visibleSlots = roots.map { it.first } +
        if (unified) emptyList() else appSlots.map { it.first } + otherApps.map { it.first }
    val activeCount = remember(revision, visibleSlots) {
        visibleSlots.distinct().count { config.effectiveBackgroundSource(it) == BackgroundSourceMode.RANDOM }
    }
    AppCard(Modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(R.string.random_slots_title),
            startAction = { SettingsIcon(featureIcon(R.string.random_slots_title)) },
            insideMargin = SettingsItemMargin,
            summary = stringResource(R.string.random_active_source_count, activeCount),
            endActions = {
                Icon(
                    MiuixIcons.Symbol.ChevronForward.imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (slotsExpanded) 90f else 0f),
                )
            },
            onClick = { slotsExpanded = !slotsExpanded },
        )
        PreferenceVisibility(slotsExpanded) {
            Column {
                roots.forEach { (slot, label) ->
                    BackgroundSourceDropdown(activity, slot, stringResource(label), featureIcon(label))
                }
                PreferenceVisibility(!unified) {
                    appSlots.forEach { (slot, label) ->
                        BackgroundSourceDropdown(activity, slot, stringResource(label), featureIcon(label))
                    }
                    otherApps.forEach { (slot, label) ->
                        BackgroundSourceDropdown(activity, slot, label, MiuixIcons.Symbol.GridView.imageVector)
                    }
                }
            }
        }
    }
}
