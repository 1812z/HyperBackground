package com.ciallo.hyperbackground.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.LocalRootBottomBarPadding
import com.ciallo.hyperbackground.ui.features.FeatureOverview
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.pages.AboutPage
import com.ciallo.hyperbackground.ui.pages.DECLARED_SCOPE_PACKAGES
import com.ciallo.hyperbackground.ui.pages.HomePage
import com.ciallo.hyperbackground.ui.pages.readScopePackages
import com.ciallo.hyperbackground.ui.pages.settings.RestartScopesDialog
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*

@Composable
internal fun MainActivity.RootPages(open: (String) -> Unit, active: Boolean, pagerState: PagerState) {
    val bottomPadding = PaddingValues(bottom = LocalRootBottomBarPadding.current)
    val scope = rememberCoroutineScope()
    var showRestartDialog by remember { mutableStateOf(false) }
    var restartTargets by remember { mutableStateOf(emptyList<String>()) }
    // 「重启」只作用于当前已启用的作用域：LSPosed 的实际作用域扣除「软件作用域」里被关掉的包。
    // 读取要走 binder，所以先把名单算好再弹窗，避免文案先闪一个 0。
    val requestRestart: () -> Unit = {
        scope.launch {
            val packages = readScopePackages().ifEmpty { DECLARED_SCOPE_PACKAGES }
            restartTargets = packages.filterNot { it in appearance.disabledAppScopes }
            showRestartDialog = true
        }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
            ) { page ->
                when (page) {
                    0 -> PageScaffold(
                        title = getString(R.string.nav_home),
                        bottomPadding = bottomPadding,
                        actions = {
                            IconButton(onClick = requestRestart) {
                                Icon(MiuixIcons.Symbol.Refresh.imageVector, contentDescription = getString(R.string.restart_scope))
                            }
                        },
                    ) { padding, scrollModifier ->
                        HomePage(
                            modifier = scrollModifier,
                            padding = padding,
                            revision = revision,
                            onOpenBackground = open,
                        )
                    }
                    1 -> PageScaffold(
                        title = getString(R.string.nav_dynamic),
                        bottomPadding = bottomPadding,
                    ) { padding, scrollModifier ->
                        FeatureOverview(this@RootPages, scrollModifier, padding, open)
                    }
                    2 -> PageScaffold(
                        title = getString(R.string.nav_settings),
                        bottomPadding = bottomPadding,
                        actions = {
                            IconButton(onClick = requestRestart) {
                                Icon(MiuixIcons.Symbol.Refresh.imageVector, contentDescription = getString(R.string.restart_scope))
                            }
                        },
                    ) { padding, scrollModifier ->
                        com.ciallo.hyperbackground.ui.pages.SettingsOverview(
                            this@RootPages, scrollModifier, padding, open)
                    }
                    else -> AboutPage(
                        activity = this@RootPages, padding = bottomPadding,
                        onOpenChangelog = { open(ShellRoutes.CHANGELOG) },
                        onOpenDonate = { open(ShellRoutes.DONATE) },
                        active = active && pagerState.settledPage == page,
                    )
                }
            }
        RestartScopesDialog(
            activity = this@RootPages,
            targets = restartTargets,
            show = showRestartDialog,
            onDismissRequest = { showRestartDialog = false },
        )
    }
}
