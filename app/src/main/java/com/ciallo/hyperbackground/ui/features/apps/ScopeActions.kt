package com.ciallo.hyperbackground.ui.features.apps

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.PageTopBarIconButton
import com.ciallo.hyperbackground.ui.components.uiGlassBackdrop
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.theme.uiGlassPopupVisuals
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.ScopeActions(activity: MainActivity) {
    val scope = LocalScopeApps.current
    val apps = scope.apps
    val available = scope.active && !scope.failed && !apps.isNullOrEmpty()
    var expanded by remember(apps, available) { mutableStateOf(false) }
    val anchor = rememberGlassPopupAnchor()
    val label = stringResource(R.string.list_actions)
    val tint = MiuixTheme.colorScheme.onSurface
    PageTopBarIconButton(
        enabled = available,
        onClick = { expanded = true },
        modifier = Modifier.glassPopupAnchor(anchor, cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2),
    ) {
        Icon(MiuixIcons.Symbol.More.imageVector, label, Modifier.glassPopupAnchorContent(anchor), tint)
    }
    fun setAll(enabled: Boolean) {
        expanded = false
        if (!available) return
        val packages = apps.orEmpty().mapTo(mutableSetOf()) { it.packageName }
        activity.updateAppearance { settings ->
            val disabled = settings.disabledAppScopes
            settings.copy(disabledAppScopes = if (enabled) disabled - packages else disabled + packages)
        }
    }
    GlassIconDropdownMenu(
        show = expanded,
        onDismissRequest = { expanded = false },
        anchor = anchor,
        anchorContent = { Icon(MiuixIcons.Symbol.More.imageVector, label, tint = tint) },
        entries = listOf(DropdownEntry(items = listOf(
            DropdownItem(text = stringResource(R.string.scope_enable_all), onClick = { setAll(true) }),
            DropdownItem(text = stringResource(R.string.scope_disable_all), onClick = { setAll(false) }),
        ))),
        backdrop = uiGlassBackdrop(),
        visuals = uiGlassPopupVisuals(),
    )
}
