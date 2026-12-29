package com.ciallo.hyperbackground.ui.modules

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.ui.features.apps.ScopeSearchField
import com.ciallo.hyperbackground.ui.components.AppTextField
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.window.WindowDialog
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.SettingsItemMargin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.ModuleEntryConfig
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.features.FeatureList

@Composable
internal fun ModuleEntryPreferences(activity: MainActivity, padding: PaddingValues) {
    val config = activity.config
    var enabled by remember(activity.revision) { mutableStateOf(config.getBoolean(ModuleEntryConfig.ENABLED, false)) }
    var whitelistEnabled by remember(activity.revision) { mutableStateOf(config.getBoolean(ModuleEntryConfig.WHITELIST_ENABLED, false)) }
    var selected by remember(activity.revision) { mutableStateOf(config.getStringSet(ModuleEntryConfig.WHITELIST, mutableSetOf()).orEmpty().toSet()) }
    var entryLabel by remember(activity.revision) { mutableStateOf(ModuleEntryConfig.title(config.getString(ModuleEntryConfig.LABEL_KEY, null))) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var modules by remember { mutableStateOf<List<ModuleRow>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(enabled, whitelistEnabled) {
        if (enabled && whitelistEnabled) {
            val catalog = ModuleCatalog(activity)
            modules = catalog.peek() ?: runCatching { withContext(Dispatchers.IO) { catalog.load() } }.getOrDefault(emptyList())
        }
    }
    fun choose(packageName: String, on: Boolean) {
        selected = if (on) selected + packageName else selected - packageName
        config.edit().putStringSet(ModuleEntryConfig.WHITELIST, selected.toMutableSet()).apply()
    }
    WindowDialog(
        show = enabled && editing,
        title = stringResource(R.string.module_entry_customize_label),
        onDismissRequest = { editing = false },
    ) {
        val dismiss = LocalDismissState.current
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppTextField(value = draft,
                onValueChange = { if (ModuleEntryConfig.acceptsDraft(it)) draft = it },
                label = stringResource(R.string.module_entry_label_hint), useLabelAsPlaceholder = true,
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = stringResource(R.string.cancel), modifier = Modifier.weight(1f),
                    onClick = { dismiss?.invoke() ?: run { editing = false } })
                TextButton(text = stringResource(R.string.save), modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(), onClick = {
                        entryLabel = ModuleEntryConfig.title(draft)
                        config.edit().apply {
                            if (entryLabel == ModuleEntryConfig.TITLE) remove(ModuleEntryConfig.LABEL_KEY)
                            else putString(ModuleEntryConfig.LABEL_KEY, entryLabel)
                        }.apply()
                        dismiss?.invoke() ?: run { editing = false }
                    })
            }
        }
    }
    FeatureList(padding = padding) {
        item { AppCard(Modifier.fillMaxWidth()) {
            PreferenceSwitch(title = stringResource(R.string.module_entry_enable),
                summary = stringResource(R.string.module_entry_description), icon = null, checked = enabled,
                onCheckedChange = { enabled = it; config.edit().putBoolean(ModuleEntryConfig.ENABLED, it).apply() })
            PreferenceVisibility(enabled) {
                BasicComponent(
                    title = stringResource(R.string.module_entry_customize_label),
                    summary = entryLabel,
                    insideMargin = SettingsItemMargin,
                    onClick = { draft = entryLabel; editing = true },
                )
                PreferenceSwitch(title = stringResource(R.string.module_entry_whitelist_enabled),
                    summary = stringResource(R.string.module_entry_whitelist_summary), icon = null,
                    checked = whitelistEnabled, onCheckedChange = { whitelistEnabled = it; config.edit().putBoolean(ModuleEntryConfig.WHITELIST_ENABLED, it).apply() })
            }
        } }
        if (enabled && whitelistEnabled) {
            item {
                SectionTitle(stringResource(R.string.module_entry_whitelist_title))
                ScopeSearchField(stringResource(R.string.module_entry_search), query, { query = it }, onCancel = { query = "" })
            }
            if (modules == null) item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            } else {
                val filtered = modules.orEmpty().filter { ModuleEntryConfig.matches(it.label, query) }
                if (filtered.isEmpty()) item { AppCard(Modifier.fillMaxWidth()) { BasicComponent(title = stringResource(R.string.module_entry_no_match)) } }
                else item { AppCard(Modifier.fillMaxWidth()) {
                    filtered.forEach { row ->
                        val checked = row.packageName in selected
                        BasicComponent(title = row.label, insideMargin = SettingsItemMargin,
                            startAction = { row.icon?.let { Image(it.asImageBitmap(), null, Modifier.padding(end = 12.dp).size(36.dp).clip(RoundedCornerShape(9.dp))) } },
                            endActions = { Switch(checked = checked, onCheckedChange = { choose(row.packageName, it) }) },
                            onClick = { choose(row.packageName, !checked) })
                    }
                } }
            }
        }
    }
}
