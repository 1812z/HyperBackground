package com.ciallo.hyperbackground.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.components.BarBackdropContent
import com.ciallo.hyperbackground.ui.components.BarBlurHost
import com.ciallo.hyperbackground.ui.components.PageTopAppBar
import com.ciallo.hyperbackground.ui.components.PageTopBarIconButton
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*

@Composable
internal fun PageScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    bottomPadding: PaddingValues? = null,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    content: @Composable (PaddingValues, Modifier) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    BarBlurHost(preserveWallpaperAtEdges = true) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                PageTopAppBar(
                    title = title,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        if (onBack != null) PageTopBarIconButton(onClick = onBack) {
                            Icon(MiuixIcons.Symbol.Back.imageVector, contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = actions,
                )
            },
        ) { padding ->
            BarBackdropContent(Modifier.fillMaxSize(), showWallpaper = false) {
                content(
                    bottomPadding?.let {
                        PaddingValues(top = padding.calculateTopPadding(), bottom = it.calculateBottomPadding())
                    } ?: padding,
                    Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                )
            }
        }
    }
}


/** Feature pages receive inset padding; nested-scroll ownership stays with the page host. */
@Composable
internal fun DetailPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = PageScaffold(title, onBack, actions = { actions() }) { padding, scrollModifier ->
    Box(Modifier.fillMaxSize().then(scrollModifier)) { content(padding) }
}
