package com.ciallo.hyperbackground.hook.materials

import com.ciallo.hyperbackground.hook.targets.calendar.CalendarHooks
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.KEY_CUSTOM_CARD_ENABLED
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_CARD_DARK_FOLLOWS_LIGHT
import com.ciallo.hyperbackground.appearance.KEY_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_BOTTOM_SHEET
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_TOP_BAR_BUTTON
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.materials.bar.DynamicBottomGradientHook
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.topbar.DynamicActionBarHook
import com.ciallo.hyperbackground.hook.runtime.HookRuntime

/** Core configuration stays resident; install only selected high-frequency material families. */
internal class MaterialHookInstaller {
    private val composeCards = MaterialHookDomain()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun install(classLoader: ClassLoader, allowMiuixCompose: Boolean) {
        if (listener != null) return
        val prefs = HookRuntime.preferences()
        val appearance = HookRuntime.remotePreferences(SETTINGS_APPEARANCE_PREFERENCES) ?: prefs
        val reconcile = Runnable {
            val palette = DynamicMaterialPalette.read(appearance)
            val packageName = HookRuntime.targetPackage
            val scoped = packageName == null || packageName !in palette.disabledPackages
            val bottomClear = prefs.getBoolean(BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, false)
            val bottomGradient = prefs.getBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, false)
            val topClear = prefs.getBoolean(BackgroundContract.UI_TOP_CLEAR_ENABLED, false)
            val topBlur = prefs.getBoolean(BackgroundContract.UI_TOP_BLUR_ENABLED, true)
            val policy = MaterialHookPolicy.resolve(
                scoped = scoped,
                customCard = palette.anyEnabledFor(packageName),
                topButtonMaterial = palette.anyEnabledFor(packageName, ComponentKeys.TOP_BAR_BUTTON),
                topClear = topClear,
                topBlur = topBlur,
                bottomClear = bottomClear,
                bottomGradient = bottomGradient,
                sheetMaterial = palette.anyEnabledFor(packageName, ComponentKeys.BOTTOM_SHEET),
            )
            val calendar = packageName == "com.android.calendar"
            reconcileDomain(MaterialHookDomains.card, policy.card, {
                // Calendar owns its collapsed month, week time grid and year surfaces.
                // Do not let generic structural decoration hooks repaint those same views.
                DynamicCardBackgroundHook.install(HookRuntime.module(), classLoader, appearance,
                    standalone = !calendar, groupHooks = !calendar, initialPalette = palette)
                if (packageName == com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.PACKAGE)
                    com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.install(classLoader)
                if (packageName == com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.install()
                if (packageName == com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.install(classLoader)
                if (packageName == com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.install(classLoader)
                if (packageName == com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.install(classLoader)
                if (packageName == com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.PACKAGE) com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.install(classLoader)
                if (packageName == com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.PACKAGE)
                    com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.install(classLoader)
                if (packageName == BackgroundContract.PACKAGE_SECURITY_CENTER)
                    com.ciallo.hyperbackground.hook.targets.securitycenter.appmanager.SecurityManagerHeader.install(classLoader)
                if (calendar) {
                    // Calendar owns page cards, not overflow menus or bottom-sheet windows.
                    runCatching { com.ciallo.hyperbackground.hook.materials.popup.DynamicPopupMaterialHook
                        .install(HookRuntime.module(), classLoader, appearance) }
                        .onFailure { HookRuntime.log("[HyperBackground] Calendar popup owners unavailable: $it") }
                    CalendarHooks.enableMaterials(classLoader)
                }
            }, {
                try {
                    if (packageName == com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.PACKAGE)
                        com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.disable()
                    if (calendar) CalendarHooks.disableMaterials()
                    if (packageName == com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.disable()
                    if (packageName == com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.disable()
                    if (packageName == com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.disable()
                    if (packageName == com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.PACKAGE) com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.disable()
                    if (packageName == com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.PACKAGE) com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.disable()
                    if (packageName == com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.PACKAGE)
                        com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.disable()
                    if (packageName == BackgroundContract.PACKAGE_SECURITY_CENTER)
                        com.ciallo.hyperbackground.hook.targets.securitycenter.appmanager.SecurityManagerHeader.disable()
                }
                finally { DynamicCardBackgroundHook.clearForDisable() }
            })
            val compose = com.ciallo.hyperbackground.hook.materials.compose.MiuixComposeCards
            reconcileDomain(composeCards, allowMiuixCompose && policy.card && compose.enabled(palette, packageName), {
                compose.install(classLoader, composeCards, packageName)
            }, compose::release)
            reconcileDomain(MaterialHookDomains.top, policy.top,
                { DynamicActionBarHook.install(HookRuntime.module(), classLoader, palette) },
                DynamicActionBarHook::clearForDisable)
            reconcileDomain(MaterialHookDomains.bottom, policy.bottom,
                { DynamicBottomGradientHook.install(HookRuntime.module(), classLoader) },
                DynamicBottomGradientHook::clearForDisable)
        }
        val gatingKeys = setOf(
            com.ciallo.hyperbackground.appearance.KEY_COMPONENT_MIUIX_COMPOSE,
            KEY_CUSTOM_CARD_ENABLED, KEY_CARD_BACKGROUND_MODE, KEY_DARK_CARD_BACKGROUND_MODE, KEY_CARD_DARK_FOLLOWS_LIGHT, KEY_COMPONENT_TOP_BAR_BUTTON, KEY_COMPONENT_BOTTOM_SHEET,
            KEY_APP_SCOPE_DISABLED, KEY_APP_COMPONENT_DISABLED,
            BackgroundContract.UI_TOP_CLEAR_ENABLED, BackgroundContract.UI_TOP_BLUR_ENABLED,
            BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED,
        )
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in gatingKeys) {
                main.removeCallbacks(reconcile)
                main.post(reconcile)
            }
        }.also { observer ->
            prefs.registerOnSharedPreferenceChangeListener(observer)
            if (appearance !== prefs) appearance.registerOnSharedPreferenceChangeListener(observer)
        }
        // Initial injection already occurs on the package initialization thread, before layout.
        // Subsequent transitions are always posted, not executed inside preference callbacks.
        if (Looper.myLooper() == Looper.getMainLooper()) reconcile.run() else main.post(reconcile)
    }

    private fun reconcileDomain(
        domain: MaterialHookDomain,
        enabled: Boolean,
        install: () -> Unit,
        cleanup: () -> Unit,
    ) {
        if (enabled && !domain.isActive) {
            runCatching { domain.enable(install) }.onFailure { error ->
                HookRuntime.log("[HyperBackground] Material install unavailable: $error")
                runCatching { domain.disable(cleanup) }
            }
        } else if (!enabled && domain.isActive) {
            runCatching { domain.disable(cleanup) }
                .onFailure { HookRuntime.log("[HyperBackground] Material restore failed: $it") }
        }
    }
}