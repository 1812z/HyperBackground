package com.ciallo.hyperbackground.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.widthIn
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Text
import com.ciallo.hyperbackground.ui.features.apps.LocalScopeApps
import com.ciallo.hyperbackground.ui.components.LiquidGlassNavigationBar
import com.ciallo.hyperbackground.R
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import com.ciallo.hyperbackground.ui.components.navigationBarBlur
import com.ciallo.hyperbackground.ui.theme.LocalNavigationBarGlassSettings
import com.ciallo.hyperbackground.ui.theme.isGlassEnabled
import com.ciallo.hyperbackground.ui.theme.uiGlassMaterial
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.icon.symbol.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import com.ciallo.hyperbackground.ui.components.barBackdrop
import com.ciallo.hyperbackground.ui.MainActivity

@Composable
internal fun MainActivity.RootBottomBar(pagerState: PagerState, enabled: Boolean) {
    val navigationBarGlass = LocalNavigationBarGlassSettings.current
    val navigationBarGlassEnabled = isGlassEnabled(navigationBarGlass)
    val pagerScope = rememberCoroutineScope()
    val count = LocalScopeApps.current.apps?.count { it.packageName !in appearance.disabledAppScopes }
    val badge: (@Composable () -> Unit)? = if (count == null) null else {
        { Badge { Text(count.toString()) } }
    }
    val destinations = listOf(
        GlassNavigationItem(icon = MiuixIcons.Symbol.HomeScreen.imageVector, label = stringResource(R.string.nav_home)),
        GlassNavigationItem(icon = MiuixIcons.Symbol.ControlCenter.imageVector, label = stringResource(R.string.nav_dynamic)),
        GlassNavigationItem(icon = MiuixIcons.Symbol.GridView.imageVector, label = stringResource(R.string.apps_heading), badge = badge),
        GlassNavigationItem(icon = MiuixIcons.Symbol.Settings.imageVector, label = stringResource(R.string.nav_settings)),
    )
    val backdrop = if (navigationBarGlassEnabled) barBackdrop() else null
    val surface = MiuixTheme.colorScheme.surface
    val surfaceContainer = MiuixTheme.colorScheme.surfaceContainer
    val onSelect: (Int) -> Unit = { index ->
        if (enabled && index in destinations.indices && pagerState.targetPage != index) {
            pagerScope.launch { pagerState.animateScrollToPage(index) }
        }
    }
    when (navigationStyle) {
        0 -> NavigationBar(
            modifier = Modifier.navigationBarBlur(backdrop, surface, navigationBarGlass),
            color = if (backdrop == null) surface else Color.Transparent,
        ) {
            destinations.forEachIndexed { index, destination ->
                NavigationBarItem(
                    selected = pagerState.currentPage == index,
                    onClick = { onSelect(index) },
                    icon = destination.icon,
                    label = destination.label.orEmpty(),
                    badge = destination.badge,
                    enabled = enabled,
                )
            }
        }
        1 -> FloatingNavigationBar(
            modifier = Modifier.navigationBarBlur(
                backdrop,
                surfaceContainer,
                navigationBarGlass,
                shape = RoundedCornerShape(FloatingToolbarDefaults.CornerRadius),
            ),
            color = if (backdrop == null) surfaceContainer else Color.Transparent,
        ) {
            destinations.forEachIndexed { index, destination ->
                FloatingNavigationBarItem(
                    selected = pagerState.currentPage == index,
                    onClick = { onSelect(index) },
                    icon = destination.icon,
                    label = destination.label.orEmpty(),
                    badge = destination.badge,
                    enabled = enabled,
                )
            }
        }
        2 -> GlassNavigationBar(
            selectedIndex = pagerState.currentPage.coerceAtMost(destinations.lastIndex),
            onSelect = onSelect,
            items = destinations,
            backdrop = backdrop,
            material = uiGlassMaterial(GlassNavigationBarDefaults.material(), navigationBarGlass),
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .widthIn(max = 76.dp * destinations.size + GlassNavigationBarDefaults.ContentPaddingHorizontal * 2),
        )
        else -> LiquidGlassNavigationBar(
            selectedIndex = pagerState.settledPage.coerceAtMost(destinations.lastIndex),
            onTabSelected = onSelect,
            items = destinations,
            backdrop = backdrop,
            blurRadius = navigationBarGlass.blurRadiusDp,
            tintStrength = navigationBarGlass.tintStrength,
            enabled = enabled,
        )
    }
}
