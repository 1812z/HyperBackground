package com.ciallo.hyperbackground.ui.pages

import android.app.LocaleManager
import android.os.LocaleList
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.PageDropdownPreference
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow
import com.ciallo.hyperbackground.ui.components.SettingsIcon
import com.ciallo.hyperbackground.ui.components.UiCard
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.navigation.ShellRoutes
import com.ciallo.hyperbackground.ui.theme.ThemeOptions
import com.ciallo.hyperbackground.ui.features.material.MaterialTransferCard
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.pages.settings.*

@Composable
fun SettingsOverview(activity: MainActivity, modifier: Modifier, padding: PaddingValues, open: (String) -> Unit) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(
        start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() + 12.dp,
        bottom = padding.calculateBottomPadding() + 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionTitle(stringResource(R.string.misc_title))
            UiCard(activity, Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(title = stringResource(R.string.misc_title),
                    icon = MiuixIcons.Symbol.MoreSettings.imageVector, onClick = { open(ShellRoutes.MISC) })
            }
        }
        item {
            SectionTitle(stringResource(R.string.module_appearance))
            UiCard(activity, Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(title = stringResource(R.string.theme_title),
                    icon = MiuixIcons.Symbol.Theme.imageVector, onClick = { open(ShellRoutes.THEME) })
                LanguageCard(activity)
                SettingsActionWithArrow(title = stringResource(R.string.backup_restore),
                    icon = MiuixIcons.Symbol.Backup.imageVector, onClick = { open(ShellRoutes.BACKUP) })
                SettingsActionWithArrow(title = stringResource(R.string.auto_check), icon = MiuixIcons.Symbol.Update.imageVector, summary = stringResource(R.string.github_releases),
                    onClick = { open(ShellRoutes.CHANGELOG) })
            }
        }
        item {
            SectionTitle(stringResource(R.string.saying_settings))
            UiCard(activity, Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(title = stringResource(R.string.saying_settings), icon = MiuixIcons.Symbol.QuotationMarks.imageVector, onClick = { open(ShellRoutes.QUOTE) })
            }
        }
        item {
            SectionTitle(stringResource(R.string.nav_about))
            UiCard(activity, Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(title = stringResource(R.string.nav_about),
                    icon = MiuixIcons.Symbol.Info.imageVector, onClick = { open(ShellRoutes.ABOUT) })
            }
        }
    }
}

@Composable
internal fun SettingsPage(
    activity: MainActivity,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    theme: ThemeOptions,
    detail: String,
    onOpenGlass: () -> Unit,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 12.dp,
            start = 12.dp,
            end = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (detail == ShellRoutes.BACKUP) {
            item {
                SectionTitle(stringResource(R.string.settings_card_material_title))
                MaterialTransferCard(activity)
            }
        } else if (detail == ShellRoutes.QUOTE) {
            item { SayingSettingsCard(activity) }
        } else if (detail == ShellRoutes.LANGUAGE) {
            item { UiCard(activity, Modifier.fillMaxWidth()) { LanguageCard(activity) } }
        } else if (detail == ShellRoutes.MISC) {
            item { ModuleConfigCard(activity) }
        } else {
            item {
                ModuleAppearanceCard(
                    activity,
                    theme.mode,
                    theme.colorEnabled,
                    theme.monet,
                    theme.accent,
                    theme.onThemeMode,
                    theme.onColorEnabled,
                    theme.onMonet,
                    theme.onAccent,
                    onOpenGlass,
                )
            }
        }
    }
}

@Composable
private fun LanguageCard(activity: MainActivity) {
    val manager = activity.getSystemService(LocaleManager::class.java)
    val current = manager.applicationLocales.toLanguageTags()
    val tags = listOf("", "zh-CN", "en")
    val options = listOf(stringResource(R.string.language_system), "简体中文", "English")
    val selected = tags.indexOfFirst { it.isNotEmpty() && current.startsWith(it.substringBefore('-')) }.coerceAtLeast(0)
    PageDropdownPreference(
        title = stringResource(R.string.language),
        items = options,
        selectedIndex = selected,
        startAction = { SettingsIcon(MiuixIcons.Symbol.Translate.imageVector) },
        onSelectedIndexChange = { manager.applicationLocales = LocaleList.forLanguageTags(tags[it]) },
    )
}
