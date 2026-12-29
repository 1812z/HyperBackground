package com.ciallo.hyperbackground.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import com.ciallo.hyperbackground.ui.components.BarBackdropContent
import com.ciallo.hyperbackground.ui.components.BarBlurHost
import com.ciallo.hyperbackground.ui.components.WallpaperCardHost
import com.ciallo.hyperbackground.ui.features.FeatureDetail
import com.ciallo.hyperbackground.ui.features.apps.*
import com.ciallo.hyperbackground.ui.pages.ChangelogPage
import com.ciallo.hyperbackground.ui.pages.DonatePage
import com.ciallo.hyperbackground.ui.pages.GlassSettingsPage
import com.ciallo.hyperbackground.ui.pages.SettingsPage
import com.ciallo.hyperbackground.ui.theme.*
import com.ciallo.hyperbackground.ui.theme.AppWallpaper
import com.ciallo.hyperbackground.ui.theme.LocalAppWallpaper
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppShell(activity: MainActivity) {
    var stack by rememberSaveable(stateSaver = RouteStackSaver) { mutableStateOf(RouteStack()) }
    val open: (Long?, String) -> Unit = { owner, route -> stack = stack.push(owner, route) }
    val back: (Long) -> Unit = { owner -> stack = stack.pop(owner) }
    val pager = rememberPagerState(pageCount = { 4 })
    val wallpaperFileExists = remember(activity.revision) { activity.config.currentUiBackgroundFile().isFile }
    val uiUsesRandom = remember(activity.revision) {
        activity.config.backgroundSource(BackgroundContract.RANDOM_SLOT_UI) == BackgroundSourceMode.RANDOM
    }
    val hasWallpaper = wallpaperFileExists && !(activity.waitingForInitialWallpaper && uiUsesRandom)
    activity.HyperBackgroundTheme { theme ->
        val wallpaper = rememberGraphicsLayer()
        val canvasColor = MiuixTheme.colorScheme.surface
        CompositionLocalProvider(LocalScopeApps provides rememberScopeApps(), LocalAppWallpaper provides AppWallpaper(true).takeIf { hasWallpaper }) {
            WallpaperCardHost(
                modifier = Modifier.fillMaxSize(),
                shareWithChildPages = true,
                wallpaperContent = {
                    Box(Modifier.fillMaxSize().drawWithContent {
                        wallpaper.record { this@drawWithContent.drawContent() }
                        drawLayer(wallpaper)
                    }) {
                        if (hasWallpaper) activity.ModuleBackground(activity.revision)
                    }
                },
            ) {
                // One wallpaper renderer and one decoded image, even when two page layers coexist.
                val surface = Modifier.fillMaxSize().drawBehind {
                    drawRect(canvasColor)
                    if (hasWallpaper) drawLayer(wallpaper)
                }
                RouteLayer(activity, stack.entries, 0, null, theme, surface, open, back, pager)
            }
        }
    }
}

private val RouteStackSaver = listSaver<RouteStack, String>(
    save = { stack -> stack.entries.map { it.route } },
    restore = { routes -> RouteStack.restore(routes) },
)

// Keep the outgoing destination until the overlay actually leaves composition. Just like
// HyperIsland, gesture back owns the exit once; ordinary toolbar/key back uses layer visibility.
@Composable
private fun RouteLayer(
    activity: MainActivity, path: List<RouteEntry>, depth: Int, current: RouteEntry?,
    theme: ThemeOptions, surface: Modifier, open: (Long?, String) -> Unit, back: (Long) -> Unit, pager: PagerState,
) {
    val next = path.getOrNull(depth)
    var last by remember { mutableStateOf(next) }
    SideEffect { if (next != null) last = next }
    val child = next ?: last
    // Keep the outgoing visit during its exit, but never inherit its slide or back callback
    // when a fresh visit arrives before that exit has produced its last frame.
    val state = key(child?.id) { rememberPredictiveNavigationLayerState(initiallyVisible = child?.restored == true) }
    val openFromPage: (String) -> Unit = { route -> open(current?.id, route) }
    var bottomBarHeight by remember { mutableIntStateOf(0) }
    val root = current == null
    val captureBar = root && isGlassEnabled(LocalNavigationBarGlassSettings.current)
    val visible = next != null
    key(state) {
        PredictiveNavigationBackHandler(visible, path.size == depth + 1, state, 50L, { next?.let { back(it.id) } })
    }
    BarBlurHost(captureForEffects = captureBar || state.requiresBackdropCapture(visible), preserveWallpaperAtEdges = true) {
        BarBackdropContent(Modifier.fillMaxSize(), showWallpaper = false) {
            Box(Modifier.fillMaxSize().predictiveNavigationBackground(state).then(surface)) {
                if (current == null) {
                    val inset = with(LocalDensity.current) { bottomBarHeight.toDp() }
                    CompositionLocalProvider(LocalRootBottomBarPadding provides inset) {
                        activity.RootPages(openFromPage, pager)
                    }
                }
                else ShellDetail(activity, current.route, theme, openFromPage) { back(current.id) }
            }
        }
        PredictiveNavigationBackdrop(state, Modifier.fillMaxSize())
        key(state) {
            PredictiveNavigationLayer(visible, state) {
                if (child != null) RouteLayer(
                    activity, path, depth + 1, child, theme, surface,
                    open = { owner, route -> if (!state.isBackActive) open(owner, route) },
                    back = { owner -> if (!state.isBackActive) back(owner) },
                    pager = pager,
                )
            }
        }
        if (root) {
            val composed by remember(state, visible) {
                derivedStateOf { !visible || state.backgroundDepth.value < 0.999f }
            }
            if (composed) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.onSizeChanged { bottomBarHeight = it.height }.graphicsLayer {
                    val hidden = state.backgroundDepth.value
                    translationY = size.height * hidden
                    alpha = 1f - hidden
                }) { activity.RootBottomBar(pager, enabled = path.isEmpty()) }
            }
        }
    }
}

internal object ShellRoutes {
    const val ABOUT = "settings/about"
    const val LANGUAGE = "settings/language"
    const val THEME = "settings/theme"
    const val GLASS = "settings/theme/glass"
    const val MISC = "settings/misc"
    const val BACKUP = "settings/backup"
    const val QUOTE = "settings/quote"
    const val CHANGELOG = "about/changelog"
    const val DONATE = "about/donate"
}

@Composable
private fun ShellDetail(
    activity: MainActivity, route: String, theme: ThemeOptions,
    open: (String) -> Unit, back: () -> Unit,
) {
    val title = when (route) {
        ShellRoutes.ABOUT -> R.string.nav_about
        ShellRoutes.LANGUAGE -> R.string.language
        ShellRoutes.THEME -> R.string.theme_title
        ShellRoutes.GLASS -> R.string.blur_effect_settings
        ShellRoutes.MISC -> R.string.misc_title
        ShellRoutes.BACKUP -> R.string.backup_restore
        ShellRoutes.QUOTE -> R.string.saying_settings
        ShellRoutes.CHANGELOG -> R.string.changelog
        ShellRoutes.DONATE -> R.string.donate
        else -> null
    }
    if (title == null) {
        FeatureDetail(activity, route, open, back)
        return
    }
    PageScaffold(stringResource(title), back) { padding, scrolling ->
        when (route) {
            ShellRoutes.ABOUT -> com.ciallo.hyperbackground.ui.pages.AboutPage(activity, scrolling, padding, active = true) { open(ShellRoutes.CHANGELOG) }
            ShellRoutes.GLASS -> GlassSettingsPage(activity, scrolling, padding)
            ShellRoutes.CHANGELOG -> ChangelogPage(activity, scrolling, padding)
            ShellRoutes.DONATE -> DonatePage(activity, scrolling, padding)
            else -> SettingsPage(activity, scrolling, padding, theme, route) { open(ShellRoutes.GLASS) }
        }
    }
}
