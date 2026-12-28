package com.ciallo.hyperbackground.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.theme.LocalAppWallpaper
import com.ciallo.hyperbackground.ui.theme.LocalTopBarGlassEnabled
import com.ciallo.hyperbackground.ui.theme.LocalUiGlassSettings
import com.ciallo.hyperbackground.ui.theme.UiGlassSettings
import com.ciallo.hyperbackground.ui.theme.uiGlassMaterial
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRowDefaults
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
internal fun PageTopAppBar(
    title: String,
    largeTitle: String = title,
    subtitle: String = "",
    scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    contentModifier: Modifier = Modifier,
    contentUnderBar: Boolean? = null,
) {
    // 顶栏通透模糊可单独关闭（主题 → 模糊效果调节 → 顶栏），关闭后回退为顶层色带，不采样页面内容。
    val backdrop = if (LocalTopBarGlassEnabled.current) uiGlassBackdrop() else null
    val scrolled = remember(scrollBehavior) {
        derivedStateOf { (scrollBehavior?.state?.contentOffset ?: 0f) < 0f }
    }
    // Miuix 可折叠顶栏的渐进模糊只看 collapsedFraction，isContentScrolled 只影响按钮。
    // 列表重排在未折叠时产生遮挡：同一背景只采样一次，不修改标题高度或列表锚点。
    val fullyCollapsed = remember(scrollBehavior) {
        derivedStateOf { (scrollBehavior?.state?.collapsedFraction ?: 1f) >= 1f }
    }
    val layoutBlur = backdrop != null && contentUnderBar == true && !fullyCollapsed.value
    val surface = MiuixTheme.colorScheme.surface
    val barModifier = when {
        backdrop == null -> Modifier.background(GlassTopAppBarDefaults.bandBrush(surface))
        layoutBlur -> Modifier.progressiveTextureBlur(
            backdrop = backdrop,
            shape = RectangleShape,
            gradient = ProgressiveBlur.Top.copy(startFraction = 0.5f, curve = 0.6f),
            blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value,
        ).background(GlassTopAppBarDefaults.bandBrush(surface.copy(alpha = 0.6f)))
        else -> Modifier
    }
    GlassTopAppBar(
        title = title,
        contentModifier = contentModifier,
        largeTitle = largeTitle,
        subtitle = subtitle,
        isContentScrolled = contentUnderBar ?: scrolled.value,
        modifier = barModifier,
        progressiveBlur = backdrop != null && !layoutBlur,
        backdrop = backdrop,
        bandBrush = SolidColor(Color.Transparent),
        bandOverhang = 0.dp,
        scrollBehavior = scrollBehavior,
        navigationIcon = navigationIcon,
        actions = actions,
        bottomContent = bottomContent,
    )
}

@Composable
internal fun PageTopBarIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (enabled) {
        GlassIconButton(onClick = onClick, modifier = modifier, content = content)
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier.size(GlassTopAppBarDefaults.ButtonSize),
            enabled = false,
        ) {
            content()
        }
    }
}

/** Place in a top-bar slot outside the recorded page content. */
@Composable
internal fun PageTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalUiGlassSettings.current
    // 顶栏内控件跟随顶栏开关，与 PageTopAppBar 保持一致。
    val backdrop = if (LocalTopBarGlassEnabled.current) uiGlassBackdrop() else null
    val tint = MiuixTheme.colorScheme.surface
    val fallbackBackdrop = remember(tint) { TintBackdrop(tint) }
    // The native tab track inherits a fixed action-bar underlay. Draw our material separately.
    val trackModifier = modifier.pageControlSurface(
        backdrop = backdrop,
        shape = GlassSegmentedTabRowDefaults.shape(),
        material = uiGlassMaterial(GlassSegmentedTabRowDefaults.material(), glass),
        stroke = GlassSegmentedTabRowDefaults.stroke(),
    )
    GlassSegmentedTabRow(
        tabs = tabs,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        backdrop = fallbackBackdrop,
        surfaceAlpha = 0f,
        shadow = null,
        trackColor = if (backdrop != null) Color.Transparent else GlassSegmentedTabRowDefaults.restingTrackColor(),
        modifier = trackModifier,
    )
}

/**
 * 纯色 [Backdrop]：只提供一层稳定底色，不录制页面内容，因此不会被采样环牵连。
 *
 * 声明 `isCoordinatesDependent = false`：它的输出与绘制位置无关，不需要任何布局坐标。
 */
private class TintBackdrop(private val color: Color) : Backdrop {

    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        drawRect(color)
    }
}

/**
 * 顶栏内胶囊控件的玻璃底（搜索框等）。
 *
 * 与顶栏分段条同款材质：`puredThinGlass` + 主题描边，`shading = false`（主体由材质层提供）。
 * 调用方需把控件自身背景设为 [Color.Transparent]，否则会盖住这层玻璃。
 *
 * 只能在 [BarBackdropContent] 之外使用（顶栏或固定头部），在录制子树内会形成采样环。
 */
@Composable
internal fun Modifier.glassPill(
    backdrop: Backdrop?,
    cornerRadius: Dp = 999.dp,
    settings: UiGlassSettings = LocalUiGlassSettings.current,
): Modifier {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val shape = remember(cornerRadius) { GlassShape(cornerRadius, smoothing = 0f) }
    return pageControlSurface(
        backdrop = backdrop,
        shape = shape,
        material = uiGlassMaterial(GlassMaterials.puredThinGlass(isDark), settings),
        stroke = GlassEdgeStrokes.forTheme(isDark),
        fallback = Modifier.clip(shape).background(MiuixTheme.colorScheme.surfaceContainerHigh),
    )
}

@Composable
private fun Modifier.pageControlSurface(
    backdrop: Backdrop?,
    shape: GlassShape,
    material: GlassMaterial,
    stroke: EdgeStroke,
    fallback: Modifier = Modifier,
): Modifier = glassPanel(
    backdrop = backdrop,
    shape = shape,
    material = material,
    stroke = stroke.takeIf { backdrop != null },
    shadow = GlassShadows.Float.takeIf { LocalAppWallpaper.current?.image == null },
    shading = false,
    fallback = fallback,
)

@Composable
internal fun SectionTitle(title: String) {
    SmallTitle(
        text = title,
        modifier = Modifier.padding(top = 4.dp),
        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
internal fun SettingsAction(
    title: String,
    icon: ImageVector? = null,
    summary: String? = null,
    endIcon: ImageVector? = null,
    endIconSize: Dp = 20.dp,
    endContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = icon?.let { image -> { SettingsIcon(image) } },
        endActions = {
            if (endContent != null) {
                endContent()
            } else if (endIcon != null) {
                Icon(
                    imageVector = endIcon,
                    contentDescription = null,
                    modifier = Modifier.size(endIconSize),
                    tint = if (enabled) {
                        MiuixTheme.colorScheme.onSurfaceVariantActions
                    } else {
                        MiuixTheme.colorScheme.disabledOnSurface
                    },
                )
            }
        },
        insideMargin = SettingsItemMargin,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun SettingsActionWithArrow(
    title: String,
    icon: ImageVector? = null,
    summary: String? = null,
    enabled: Boolean = true,
    titleBadge: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val startAction: (@Composable () -> Unit)? = icon?.let { image -> { SettingsIcon(image) } }
    val endActions: @Composable RowScope.() -> Unit = {
        Icon(
            imageVector = MiuixIcons.Symbol.Next.imageVector,
            contentDescription = null,
            modifier = Modifier.size(width = 10.dp, height = 16.dp),
            tint = if (enabled) {
                MiuixTheme.colorScheme.onSurfaceVariantActions
            } else {
                MiuixTheme.colorScheme.disabledOnSurface
            },
        )
    }
    if (titleBadge == null) {
        BasicComponent(
            title = title,
            summary = summary,
            startAction = startAction,
            endActions = endActions,
            insideMargin = SettingsItemMargin,
            enabled = enabled,
            onClick = onClick,
        )
    } else {
        BasicComponent(
            startAction = startAction,
            endActions = endActions,
            insideMargin = SettingsItemMargin,
            enabled = enabled,
            onClick = onClick,
        ) {
            PreferenceTitleWithBadge(title, summary, enabled, titleBadge)
        }
    }
}

@Composable
internal fun SettingsIcon(imageVector: ImageVector) {
    Icon(
        // 固定 24dp 方框：部分图标（如电池类）自带更大的画布，不锁尺寸会把整行文字顶偏。
        modifier = Modifier
            .padding(end = 16.dp)
            .size(24.dp),
        imageVector = imageVector,
        contentDescription = null,
        tint = MiuixTheme.colorScheme.onBackground,
    )
}

internal val SettingsItemMargin = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
