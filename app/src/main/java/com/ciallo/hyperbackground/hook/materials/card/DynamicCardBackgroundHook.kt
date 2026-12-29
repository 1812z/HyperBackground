package com.ciallo.hyperbackground.hook.materials.card

import com.ciallo.hyperbackground.hook.materials.glow.CardTouchGlow

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_CARD_DARK_FOLLOWS_LIGHT
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_GROUP_CARD
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_POPUP
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_BOTTOM_SHEET
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_FLOATING_NAV_BAR
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_STANDALONE_CARD
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_MIUIX_COMPOSE
import com.ciallo.hyperbackground.appearance.KEY_CUSTOM_CARD_ENABLED
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_SOFT_GLASS
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import io.github.libxposed.api.XposedModule

/**
 * Settings 17 draws whole preference groups through MIUIX ItemDecorations.
 * Replace only their fill; MIUIX still computes the group bounds, corners and touch feedback.
 * Read remote preferences on change, never through a ContentProvider from a drawing callback.
 */
internal object DynamicCardBackgroundHook {
    internal const val TAG = "HyperBackgroundCards"
    @Volatile internal var palette = DynamicMaterialPalette()
        private set
    private val preferenceKeys = setOf(
        KEY_CUSTOM_CARD_ENABLED, KEY_LIGHT_CARD_COLOR, KEY_DARK_CARD_COLOR, KEY_CARD_BACKGROUND_MODE, KEY_DARK_CARD_BACKGROUND_MODE,
        KEY_LIGHT_FROST_COLOR, KEY_DARK_FROST_COLOR, KEY_LIGHT_CARD_BLUR, KEY_DARK_CARD_BLUR,
        com.ciallo.hyperbackground.appearance.KEY_CARD_CORNER_ENABLED, com.ciallo.hyperbackground.appearance.KEY_CARD_CORNER_RADIUS_DP,
        com.ciallo.hyperbackground.appearance.KEY_LIGHT_LIQUID, com.ciallo.hyperbackground.appearance.KEY_DARK_LIQUID,
        KEY_LIGHT_SOFT_GLASS, KEY_DARK_SOFT_GLASS, KEY_CARD_DARK_FOLLOWS_LIGHT,
        com.ciallo.hyperbackground.appearance.KEY_PRESERVE_CARD_ACCENT,
        KEY_COMPONENT_GROUP_CARD, KEY_COMPONENT_STANDALONE_CARD, KEY_COMPONENT_MIUIX_COMPOSE, KEY_COMPONENT_POPUP, KEY_COMPONENT_BOTTOM_SHEET, KEY_COMPONENT_FLOATING_NAV_BAR,
        KEY_APP_SCOPE_DISABLED, KEY_APP_COMPONENT_DISABLED,
    )
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var preferences: SharedPreferences? = null
    internal lateinit var module: XposedModule
        private set
    val routingAvailable: Boolean get() = GroupCardHooks.routingAvailable

    private val refresh = Runnable {
        com.ciallo.hyperbackground.hook.materials.compose.ComposeLiquidWindow.invalidateAppearance()
        if (!MaterialHookDomains.card.isActive) return@Runnable
        com.ciallo.hyperbackground.hook.materials.bar.FloatingNavMaterial.refresh()
        GroupCardHooks.refresh()
        StandaloneCardHooks.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.PACKAGE) com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.refresh()
        if (HookRuntime.targetPackage == "com.android.contacts") com.ciallo.hyperbackground.hook.targets.contacts.BusinessHallTabs.refresh()
        CustomCardMaterials.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.PACKAGE)
            com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.PACKAGE)
            com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.refresh()
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.background.config.BackgroundContract.PACKAGE_SECURITY_CENTER)
            com.ciallo.hyperbackground.hook.targets.securitycenter.appmanager.SecurityManagerHeader.refresh()
        if (HookRuntime.targetPackage == "com.android.calendar")
            com.ciallo.hyperbackground.hook.targets.calendar.CalendarHooks.refreshMaterials()
    }

    // Keep a strong reference: SharedPreferences holds its listeners weakly.
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (MaterialHookDomains.card.isActive && (key == null || key in preferenceKeys)) {
            val token = MaterialHookDomains.card.generation
            handler.post {
                if (!MaterialHookDomains.card.isCurrent(token)) return@post
                val updated = DynamicMaterialPalette.read(prefs)
                if (updated != palette) {
                    palette = updated
                    handler.removeCallbacks(refresh)
                    handler.post(refresh)
                }
            }
        }
    }

    fun install(
        value: XposedModule,
        classLoader: ClassLoader,
        prefs: SharedPreferences,
        standalone: Boolean = true,
        groupHooks: Boolean = true,
        initialPalette: DynamicMaterialPalette? = null,
    ) {
        module = value
        preferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        preferences = prefs
        palette = initialPalette ?: DynamicMaterialPalette.read(prefs)
        if (HookRuntime.targetPackage == "com.android.contacts") com.ciallo.hyperbackground.hook.targets.contacts.BusinessHallTabs.refresh()
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        CustomCardMaterials.refresh()
        if (!groupHooks) {
            // 只做自绘卡片（applyCustomCardMaterial）的进程：调色板 + 刷新监听足够。
            // 分组 hook 是每帧绘制路径，接管范围之外的进程一律不装，避免拖慢整页加载。
            return
        }
        // 纯动态路由：所有按字面类名 / 资源名认目标的 hook 都不装。分组装饰器由
        // DynamicCardMaterialHook 从 RecyclerView.addItemDecoration 现场发现；
        // 独立卡片由 CardSurfaceDetector 按「这一行自己画了什么面」判定。
        if (standalone) {
            if (HookRuntime.targetPackage == "com.miui.securitycenter") {
                runCatching { com.ciallo.hyperbackground.hook.targets.securitycenter.home.SecurityHomeCardHook.install(classLoader) }
                    .onFailure { module.log(Log.WARN, TAG, "Security home cards unavailable", it) }
            }
            runCatching { StandaloneCardHooks.installStandaloneCards(classLoader) }
                .onFailure { module.log(Log.WARN, TAG, "Standalone Settings card hook unavailable", it) }
            if (HookRuntime.targetPackage == "com.android.settings") {
                runCatching { StandaloneCardHooks.installSettingsRecommendationCard(classLoader) }
                    .onFailure { module.log(Log.WARN, TAG, "Settings recommendation card hook unavailable", it) }
            }
        }
        // 动态路由的两个入口 hook（View.onSizeChanged 补判独立卡 + RecyclerView.addItemDecoration
        // 现场发现分组装饰器）随卡片材质一起装，保证任何装卡片材质的进程（含安全中心）都带上。
        runCatching { DynamicCardMaterialHook.install(module, classLoader, prefs) }
            .onFailure { module.log(Log.WARN, TAG, "Dynamic card routing unavailable", it) }
    }
    /** Disable state first (via the domain); restore native surfaces before unhooking. */
    fun clearForDisable() {
        preferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        preferences = null
        handler.removeCallbacksAndMessages(null)
        palette = DynamicMaterialPalette()
        if (HookRuntime.targetPackage == "com.android.contacts") com.ciallo.hyperbackground.hook.targets.contacts.BusinessHallTabs.disable()
        listOf<() -> Unit>(
            CardTouchGlow::clear,
            com.ciallo.hyperbackground.hook.materials.liquid.LiquidTouchObserver::clear,
            GroupCardHooks::clearForDisable,
            com.ciallo.hyperbackground.hook.targets.securitycenter.home.SecurityHomeCardHook::clear,
            StandaloneCardHooks::clearForDisable,
            CustomCardMaterials::clearForDisable,
            DynamicCardMaterialHook::clearForDisable,
        ).forEach { cleanup ->
            runCatching(cleanup).onFailure {
                module.log(Log.WARN, TAG, "Could not restore a material surface", it)
            }
        }
    }

    fun applyCustomCardMaterial(view: View, cornerRadiusPx: Float, rippleColor: Int? = null) =
        CustomCardMaterials.applyCustomCardMaterial(view, cornerRadiusPx, rippleColor)

    fun clearCustomCardMaterial(view: View) = CustomCardMaterials.clearCustomCardMaterial(view)

    internal fun onViewLaidOut(view: View) = StandaloneCardHooks.onViewLaidOut(view)

    internal fun isGroupDecoration(type: Class<*>) = GroupCardHooks.isGroupDecoration(type)

    internal fun installDynamicDecoration(type: Class<*>) = GroupCardHooks.installDynamicDecoration(type)
}
