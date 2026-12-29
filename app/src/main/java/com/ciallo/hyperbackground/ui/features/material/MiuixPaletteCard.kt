package com.ciallo.hyperbackground.ui.features.material

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig.Entry
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig.Role
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.features.featureIcon
import com.ciallo.hyperbackground.ui.components.*
import top.yukonga.miuix.kmp.basic.BasicComponent

@Composable
internal fun MiuixPaletteCard(activity: MainActivity, packageName: String? = null) {
    val prefs = activity.config
    var enabled by remember(activity.revision) {
        mutableStateOf(MiuixPaletteConfig.globalEnabled(prefs))
    }
    var mode by remember(activity.revision, packageName) {
        mutableIntStateOf(packageName?.let { MiuixPaletteConfig.mode(prefs, it) } ?: MiuixPaletteConfig.INHERIT)
    }
    var colors by remember(activity.revision, packageName) {
        mutableStateOf(MiuixPaletteConfig.read(prefs, packageName))
    }
    var editing by remember(packageName) { mutableStateOf<Entry?>(null) }

    if (packageName == null) SectionTitle(stringResource(R.string.palette_heading))
    AppCard(Modifier.fillMaxWidth()) {
        if (packageName == null) {
            PreferenceSwitch(
                title = stringResource(R.string.palette_enabled),
                summary = stringResource(R.string.palette_summary),
                icon = featureIcon(R.string.palette_enabled),
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    prefs.edit().putBoolean(MiuixPaletteConfig.ENABLED, it).apply()
                },
            )
        } else {
            val off = stringResource(R.string.palette_off)
            val on = stringResource(R.string.palette_on)
            PreferenceDropdown(
                title = stringResource(R.string.palette_enabled),
                summary = stringResource(R.string.palette_scope_summary),
                icon = featureIcon(R.string.palette_enabled),
                items = listOf(stringResource(R.string.palette_follow_global, if (enabled) on else off), off, on),
                selectedIndex = mode,
                onSelectedIndexChange = {
                    mode = it
                    prefs.edit().putInt(MiuixPaletteConfig.modeKey(packageName), it).apply()
                },
            )
        }
        PreferenceVisibility(if (packageName == null) enabled else mode == MiuixPaletteConfig.ON) {
            Column {
                for (entry in MiuixPaletteConfig.entries) {
                    val current = colors[entry]
                    BasicComponent(
                        title = paletteLabel(entry),
                        summary = current?.let { String.format("#%08X", it) } ?: stringResource(R.string.palette_original),
                        insideMargin = SettingsItemMargin,
                        endActions = {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(Color(current ?: entry.preview)))
                        },
                        onClick = {
                            editing = entry
                        },
                    )
                }
            }
        }
    }

    editing?.let { entry ->
        ColorPaletteDialog(
            show = true,
            title = paletteLabel(entry),
            initialColor = Color(colors[entry] ?: entry.preview),
            onDismiss = { editing = null },
            resetLabel = stringResource(R.string.palette_reset),
            onReset = {
                prefs.edit().remove(entry.keyFor(packageName)).apply()
                colors = MiuixPaletteConfig.read(prefs, packageName)
                editing = null
            },
            onSave = { selected ->
                prefs.edit().putInt(entry.keyFor(packageName), selected.toArgb()).apply()
                colors = MiuixPaletteConfig.read(prefs, packageName)
                editing = null
            },
        )
    }
}

@Composable
private fun paletteLabel(entry: Entry): String {
    val mode = stringResource(if (entry.dark) R.string.dark else R.string.light)
    val role = stringResource(when (entry.role) {
        Role.PRIMARY -> R.string.palette_primary
        Role.SECONDARY -> R.string.palette_secondary
        Role.DISABLED -> R.string.palette_disabled
    })
    return stringResource(R.string.palette_role_format, mode, role)
}

