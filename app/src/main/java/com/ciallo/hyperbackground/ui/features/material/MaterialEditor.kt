package com.ciallo.hyperbackground.ui.features.material

import com.ciallo.hyperbackground.ui.features.featureIcon
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.CardConfigCodec
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.components.*
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.ciallo.hyperbackground.ui.theme.uiGlassPopupVisuals

/** The tabs own their scroll state independently, matching HyperIsland's material editor. */
@Composable
internal fun MaterialEditor(activity: MainActivity, onBack: () -> Unit, initialTab: Int = 0) {
    val pages = rememberPagerState(initialPage = initialTab.coerceIn(0, 2)) { 3 }
    val scope = rememberCoroutineScope()
    val scrollBehaviors = listOf(
        MiuixScrollBehavior(rememberTopAppBarState()),
        MiuixScrollBehavior(rememberTopAppBarState()),
        MiuixScrollBehavior(rememberTopAppBarState()),
    )
    val compatibility = rememberMaterialHyperLightCompatibility()
    val activeScroll = scrollBehaviors[pages.currentPage.coerceIn(scrollBehaviors.indices)]
    var menuExpanded by remember { mutableStateOf(false) }
    val menuAnchor = rememberGlassPopupAnchor()
    var resetOpen by remember { mutableStateOf(false) }
    val menuEntry = DropdownEntry(
        items = listOf(
            DropdownItem(
                text = stringResource(R.string.settings_card_reset),
                onClick = {
                    menuExpanded = false
                    resetOpen = true
                },
            ),
        ),
    )
    BarBlurHost(preserveWallpaperAtEdges = true) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    PageTopAppBar(
                        title = stringResource(R.string.settings_card_background),
                        scrollBehavior = activeScroll,
                        navigationIcon = {
                            PageTopBarIconButton(onClick = onBack) {
                                Icon(MiuixIcons.Symbol.Back.imageVector, contentDescription = stringResource(R.string.back))
                            }
                        },
                        actions = {
                            PageTopBarIconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.glassPopupAnchor(
                                    anchor = menuAnchor,
                                    cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                                ),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.More.imageVector,
                                    contentDescription = stringResource(R.string.list_actions),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.glassPopupAnchorContent(menuAnchor),
                                )
                            }
                        },
                        bottomContent = {
                            PageTabRow(
                                tabs = listOf(
                                    stringResource(R.string.material_theme_light),
                                    stringResource(R.string.material_theme_dark),
                                    stringResource(R.string.material_scope_tab),
                                ),
                                selectedIndex = pages.currentPage,
                                onSelect = { page -> scope.launch { pages.animateScrollToPage(page) } },
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            )
                        },
                    )
                },
            ) { padding ->
                BarBackdropContent(Modifier.fillMaxSize(), showWallpaper = false) {
                    HorizontalPager(state = pages, modifier = Modifier.fillMaxSize()) { page ->
                        val scrollModifier = Modifier.nestedScroll(scrollBehaviors[page].nestedScrollConnection)
                        if (page == 2) {
                            ComponentScopePage(activity, modifier = scrollModifier, padding = padding)
                        } else {
                            MaterialThemeTab(activity, dark = page == 1, modifier = scrollModifier,
                                padding = padding, compatibility = compatibility)
                        }
                    }
                }
            }
            GlassIconDropdownMenu(
                show = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                anchor = menuAnchor,
                anchorContent = {
                    Icon(
                        MiuixIcons.Symbol.More.imageVector,
                        contentDescription = stringResource(R.string.list_actions),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                },
                entries = listOf(menuEntry),
                backdrop = uiGlassBackdrop(),
                visuals = uiGlassPopupVisuals(),
            )
        }
    }
    MaterialResetDialog(activity, show = resetOpen, onDismiss = { resetOpen = false })
}

/** Transfer is available even when "follow system" is selected, e.g. for a first-time import. */
@Composable
internal fun MaterialTransferCard(activity: MainActivity) {
    val clipboard = remember { activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    var resetOpen by remember { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth()) {
        SettingsAction(stringResource(R.string.settings_card_export), icon = featureIcon(R.string.settings_card_export)) { activity.exportCardConfig(clipboard) }
        SettingsAction(stringResource(R.string.settings_card_import), icon = featureIcon(R.string.settings_card_import)) { activity.importCardConfig(clipboard) }
        SettingsAction(stringResource(R.string.settings_card_reset), icon = featureIcon(R.string.settings_card_reset)) { resetOpen = true }
    }
    MaterialResetDialog(activity, show = resetOpen, onDismiss = { resetOpen = false })
}

@Composable
private fun MaterialResetDialog(activity: MainActivity, show: Boolean, onDismiss: () -> Unit) {
    AppDialog(
        title = stringResource(R.string.settings_card_reset),
        summary = stringResource(R.string.settings_card_reset_confirm),
        show = show,
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppActionTextButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            AppActionTextButton(
                text = stringResource(R.string.confirm),
                onClick = {
                    activity.updateAppearance { CardConfigCodec.reset(it) }
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}
