package com.ciallo.hyperbackground.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.ciallo.hyperbackground.ui.theme.uiGlassPopupVisuals
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference



@Composable
internal fun PreferenceDropdown(
    title: String,
    summary: String?,
    icon: ImageVector?,
    items: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    insideMargin: PaddingValues = SettingsItemMargin,
    onSelectedIndexChange: (Int) -> Unit,
) {
    PageDropdownPreference(
        title = title,
        summary = summary,
        items = items,
        selectedIndex = selectedIndex,
        enabled = enabled,
        startAction = icon?.let { image -> { SettingsIcon(image) } },
        insideMargin = insideMargin,
        onSelectedIndexChange = onSelectedIndexChange,
    )
}

@Composable
internal fun PageDropdownPreference(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    summary: String? = null,
    enabled: Boolean = true,
    insideMargin: PaddingValues = SettingsItemMargin,
    startAction: (@Composable () -> Unit)? = null,
    onSelectedIndexChange: (Int) -> Unit,
) {
    GlassDropdownPreference(
        title = title,
        summary = summary,
        items = items,
        selectedIndex = selectedIndex,
        backdrop = uiGlassBackdrop(),
        visuals = uiGlassPopupVisuals(),
        enabled = enabled,
        renderInRootScaffold = false,
        startAction = startAction,
        insideMargin = insideMargin,
        onSelectedIndexChange = onSelectedIndexChange,
    )
}
