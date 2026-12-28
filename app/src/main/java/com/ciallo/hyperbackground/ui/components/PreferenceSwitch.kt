package com.ciallo.hyperbackground.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.preference.SwitchPreference



@Composable
internal fun PreferenceSwitch(
    title: String,
    summary: String?,
    icon: ImageVector?,
    checked: Boolean,
    enabled: Boolean = true,
    insideMargin: PaddingValues = SettingsItemMargin,
    titleBadge: (@Composable () -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (titleBadge != null) {
        BasicComponent(
            startAction = icon?.let { image -> { SettingsIcon(image) } },
            endActions = {
                Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
            },
            insideMargin = insideMargin,
            enabled = enabled,
            role = Role.Switch,
            onClick = { onCheckedChange(!checked) },
        ) {
            PreferenceTitleWithBadge(title, summary, enabled, titleBadge)
        }
        return
    }
    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        enabled = enabled,
        startAction = icon?.let { image -> { SettingsIcon(image) } },
        insideMargin = insideMargin,
        onCheckedChange = onCheckedChange,
    )
}
