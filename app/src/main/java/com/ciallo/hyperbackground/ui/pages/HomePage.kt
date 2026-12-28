package com.ciallo.hyperbackground.ui.pages

import com.ciallo.hyperbackground.ui.components.materialTypeLabel
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.HyperBackgroundApp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.UiCard
import com.ciallo.hyperbackground.ui.features.FeatureRoutes
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.theme.LocalCardGlassSettings
import top.yukonga.miuix.kmp.basic.BasicComponent
import com.ciallo.hyperbackground.ui.components.SettingsItemMargin
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun HomePage(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    revision: Int,
    onOpenBackground: (String) -> Unit,
) {
    val activity = LocalContext.current as MainActivity
    val sayingEnabled = remember(revision) {
        activity.config.getBoolean(BackgroundContract.UI_SAYING_ENABLED, true)
    }
    val debugEnabled = remember(revision) { activity.config.getBoolean(BackgroundContract.DEBUG, false) }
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
        if (debugEnabled) {
            item(key = "debug-warning") {
                DebugWarningCard {
                    activity.config.edit().putBoolean(BackgroundContract.DEBUG, false).apply()
                    activity.refreshUi()
                }
            }
        }
        item(key = "module-summary") {
            ModuleStatusCard(activity, onOpenBackground)
            PreferenceVisibility(sayingEnabled) {
                Spacer(Modifier.height(12.dp))
                QuoteCard(activity)
            }
        }
        item {
            SectionTitle(stringResource(R.string.apps_heading))
            AppEntries(activity, onOpenBackground)
        }
    }
}

@Composable
private fun DebugWarningCard(onClick: () -> Unit) {
    val light = MiuixTheme.colorScheme.background.luminance() > 0.5f
    val background = if (light) Color(0xFFFFF3D6) else Color(0xFF3A2D12)
    val content = if (light) Color(0xFF704D00) else Color(0xFFFFD978)
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = background, contentColor = content),
        showIndication = true,
        onClick = onClick,
        glassOnCustomSurface = true,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(MiuixIcons.Symbol.Error1.imageVector, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.debug_mode),
                    color = content,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.home_debug_enabled),
                    color = content.copy(alpha = 0.82f),
                    style = MiuixTheme.textStyles.body2,
                )
            }
        }
    }
}

@Composable
private fun AppEntries(activity: MainActivity, open: (String) -> Unit) {
    UiCard(activity, Modifier.fillMaxWidth()) {
        listOf(
            Triple(BackgroundContract.PACKAGE_SETTINGS, R.string.nav_settings, FeatureRoutes.SETTINGS_APP),
            Triple(BackgroundContract.PACKAGE_CONTACTS, R.string.background_contacts, FeatureRoutes.CONTACTS_APP),
            Triple(BackgroundContract.PACKAGE_MMS, R.string.background_mms, FeatureRoutes.SMS_APP),
            Triple(BackgroundContract.PACKAGE_CALENDAR, R.string.background_calendar, FeatureRoutes.CALENDAR_APP)
        ).forEach { (pkg, label, route) ->
            val icon = remember(pkg) {
                runCatching { activity.packageManager.getApplicationIcon(pkg).toBitmap(112, 112).asImageBitmap() }.getOrNull()
            }
            BasicComponent(title = stringResource(label), insideMargin = SettingsItemMargin, startAction = {
                val modifier = Modifier.padding(end = 14.dp).size(36.dp)
                if (icon != null) Image(icon, null, modifier)
                else Icon(MiuixIcons.Symbol.GridView.imageVector, null, modifier)
            }, endActions = { Icon(MiuixIcons.Symbol.Next.imageVector, null, Modifier.size(width = 10.dp, height = 16.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions) },
                onClick = { open(route) })
        }
    }
}

@Composable
private fun ModuleStatusCard(activity: MainActivity, open: (String) -> Unit) {
    // 监听 XposedService 绑定状态，绑定时自动刷新，解决启动时 service 未就绪显示"未激活"的问题
    var active by remember { mutableStateOf(HyperBackgroundApp.isModuleActive()) }
    DisposableEffect(Unit) {
        val listener: (io.github.libxposed.service.XposedService?) -> Unit = {
            active = it != null
        }
        HyperBackgroundApp.addServiceListener(listener)
        onDispose { HyperBackgroundApp.removeServiceListener(listener) }
    }
    val apiVersion = HyperBackgroundApp.xposedService?.apiVersion ?: 0
    val lsposedVersion = remember { getLsposedVersion(activity) }

    var scopes by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(active, activity.revision) { scopes = readScopePackages().filterNot { it == activity.packageName } }
    val style = activity.appearance
    val material = materialTypeLabel(style.cardMaterialType(isSystemInDarkTheme()))
    val count = scopes.count { it !in style.disabledAppScopes }
    val scopeTitle = stringResource(R.string.scope_count)
    val materialTitle = stringResource(R.string.material_label)
    val materialValue = stringResource(material)
    val version = listOfNotNull(lsposedVersion?.let { "LSPosed $it" }, "API $apiVersion".takeIf { active })
        .joinToString("  ")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                StatusCard(active, version, Modifier.weight(1f).then(if (wide) Modifier.height(112.dp) else Modifier.aspectRatio(1f)))
                if (wide) {
                    StatCard(scopeTitle, "$count/${scopes.size}", Modifier.weight(1f).height(112.dp))
                    StatCard(materialTitle, materialValue, Modifier.weight(1f).height(112.dp)) { open(FeatureRoutes.CARD_MATERIAL) }
                } else {
                    Column(Modifier.weight(1f).aspectRatio(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(scopeTitle, "$count/${scopes.size}", Modifier.weight(1f))
                        StatCard(materialTitle, materialValue, Modifier.weight(1f)) { open(FeatureRoutes.CARD_MATERIAL) }
                    }
                }
            }
        }

    }
}

@Composable
private fun StatusCard(active: Boolean, version: String, modifier: Modifier = Modifier) {
    val statusColor = if (active) Color(0xFF36D167) else Color(0xFFFF5A52)
    val transparent = LocalCardGlassSettings.current.enabled
    val fill = when {
        transparent -> Color.Transparent
        active -> Color(0xFFDFFAE4)
        else -> Color(0xFFFFE5E3)
    }
    val titleColor = if (transparent) MiuixTheme.colorScheme.onSurface else Color(0xFF101010)
    AppCard(modifier, colors = CardDefaults.defaultColors(color = fill), glassOnCustomSurface = true) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().offset(27.dp, 31.dp), contentAlignment = Alignment.BottomEnd) {
                Icon(painterResource(R.drawable.ic_check_circle_outline), null, Modifier.size(110.dp),
                    tint = statusColor.copy(alpha = .78f))
            }
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text(stringResource(if (active) R.string.module_active else R.string.module_inactive),
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = titleColor)
                if (version.isNotEmpty()) Text(version, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    color = if (active) titleColor else statusColor, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    AppCard(
        modifier = modifier.fillMaxWidth(),
        pressFeedbackType = if (onClick == null) PressFeedbackType.None else PressFeedbackType.Tilt,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = value,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

private fun getLsposedVersion(context: android.content.Context): String? = try {
    context.packageManager.getPackageInfo("org.lsposed.manager", 0).versionName
} catch (_: Exception) {
    null
}
