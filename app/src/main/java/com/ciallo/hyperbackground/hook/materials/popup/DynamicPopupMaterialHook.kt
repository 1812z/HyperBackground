package com.ciallo.hyperbackground.hook.materials.popup

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.dialog.SheetMaterialOwner
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.appearance.KEY_DARK_LIQUID
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_LIQUID
import com.ciallo.hyperbackground.appearance.KEY_PRESERVE_CARD_ACCENT

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ListView
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_CARD_DARK_FOLLOWS_LIGHT
import com.ciallo.hyperbackground.appearance.KEY_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_POPUP
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_BOTTOM_SHEET
import com.ciallo.hyperbackground.appearance.KEY_CUSTOM_CARD_ENABLED
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_DARK_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import com.ciallo.hyperbackground.hook.materials.dialog.DynamicActionSheetMaterial
import com.ciallo.hyperbackground.hook.materials.dialog.DynamicDialogPanelMaterial
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Modifier
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
import java.util.WeakHashMap

/** Apply popup color to the rounded outer surface, not the list inside it. */
internal object DynamicPopupMaterialHook {
    private const val TAG = "HyperBackgroundCards"
    private const val POPUP_VIEW = "miuix.popupwidget.widget.PopupView"
    private const val LIST_POPUP = "miuix.popupwidget.widget.PopupWindow"
    private const val HYPER_POPUP = "miuix.appcompat.widget.HyperPopupWindow"
    private const val DIALOG_PANEL = "miuix.appcompat.internal.widget.DialogParentPanel2"
    private const val SMOOTH_FRAME = "miuix.smooth.SmoothFrameLayout2"
    private const val SPRING_BACK = "miuix.springback.view.SpringBackLayout"

    private lateinit var module: XposedModule
    @Volatile private var palette = DynamicMaterialPalette()
    private val main = Handler(Looper.getMainLooper())
    private var preferences: SharedPreferences? = null
    private val reportedRoutes=WeakHashMap<View,String>()
    private val nativeLiquidPopups = WeakHashMap<View, Unit>()
    private val nativeMenuLiquid = com.ciallo.hyperbackground.hook.materials.topbar.NativeMenuGlass(MaterialHookDomains.card)
    internal fun awaitVerifiedLiquid(view: View): Boolean {
        if (!PopupLayoutBridge.sameActivityMenu(view)) return false
        val cfg = menuPalette(view)
        return cfg.mode == CARD_BACKGROUND_LIQUID &&
            cfg.enabledFor(HookRuntime.targetPackage, ComponentKeys.POPUP) &&
            replacements[view] !is LiquidCardDrawable
    }
    private val originals = WeakHashMap<View, Drawable?>()
    private val replacements = WeakHashMap<View, Drawable>()
    private val appliedPalettes = WeakHashMap<View, DynamicMaterialPalette>()
    private val glass = WeakHashMap<View, Boolean>()
    private val frost = WeakHashMap<View, Boolean>()
    private val outlines = WeakHashMap<View, ViewOutlineProvider?>()
    private val originalClipping = WeakHashMap<View, Boolean>()
    private val outlineListeners = WeakHashMap<View, View.OnLayoutChangeListener>()
    private val deniedWindowBlur = WeakHashMap<View, Boolean>()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (MaterialHookDomains.card.isActive && (key == null || key in setOf(
                KEY_CUSTOM_CARD_ENABLED, KEY_COMPONENT_POPUP, KEY_COMPONENT_BOTTOM_SHEET, KEY_LIGHT_CARD_COLOR,
                KEY_DARK_CARD_COLOR, KEY_CARD_DARK_FOLLOWS_LIGHT, KEY_CARD_BACKGROUND_MODE, KEY_DARK_CARD_BACKGROUND_MODE,
                KEY_LIGHT_FROST_COLOR, KEY_DARK_FROST_COLOR,
                KEY_LIGHT_CARD_BLUR, KEY_DARK_CARD_BLUR,
                KEY_LIGHT_SOFT_GLASS, KEY_DARK_SOFT_GLASS, KEY_LIGHT_LIQUID, KEY_DARK_LIQUID, KEY_PRESERVE_CARD_ACCENT,
                KEY_APP_SCOPE_DISABLED, KEY_APP_COMPONENT_DISABLED,
            )
        )) {
            val token = MaterialHookDomains.card.generation
            main.post {
                if (!MaterialHookDomains.card.isCurrent(token)) return@post
                palette = DynamicMaterialPalette.read(prefs)
                (originals.keys + nativeLiquidPopups.keys).toSet().forEach { applyBackground(it, true) }
                DynamicDialogPanelMaterial.refresh(palette)
                DynamicActionSheetMaterial.refresh(palette)
                SheetMaterialOwner.refresh(palette)
            }
        }
    }

    internal fun menuPalette(view: View) = palette.forContext(view.context)

    fun clearForDisable() {
        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = null
        main.removeCallbacksAndMessages(null)
        palette = DynamicMaterialPalette()
        nativeMenuLiquid.clear()
        MenuGlassHandoff.clear()
        PopupLayoutBridge.clear()
        runCatching { DynamicDialogPanelMaterial.clearForDisable() }
        runCatching { DynamicActionSheetMaterial.clearForDisable() }
        val views = (originals.keys + replacements.keys + glass.keys + frost.keys + outlines.keys).toSet()
        views.forEach { view -> runCatching { restoreBackground(view) } }
        nativeLiquidPopups.clear()
        reportedRoutes.clear()
        originals.clear()
        replacements.clear()
        appliedPalettes.clear()
        glass.clear()
        frost.clear()
        outlines.clear()
        originalClipping.clear()
        outlineListeners.clear()
        deniedWindowBlur.clear()
    }

    fun install(value: XposedModule, loader: ClassLoader, prefs: SharedPreferences) {
        module = value
        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = prefs
        palette = DynamicMaterialPalette.read(prefs)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        SheetMaterialOwner.refresh(palette)
        runCatching { SheetMaterialOwner.installNativeOwners(module, loader) }
            .onFailure { module.log(Log.WARN, TAG, "Native MIUIX sheet owner unavailable", it) }
        runCatching { PopupLayoutBridge.install(module,
            { palette.anyEnabledFor(HookRuntime.targetPackage, ComponentKeys.POPUP) || palette.anyEnabledFor(HookRuntime.targetPackage, ComponentKeys.BOTTOM_SHEET) },
            { applyBackground(it, true) }) }
            .onFailure { module.log(Log.WARN, TAG, "Popup XML owner discovery unavailable", it) }
        runCatching { installPopupViewHook(loader) }
            .onFailure { module.log(Log.WARN, TAG, "PopupView hook unavailable", it) }
        if (!PopupLayoutPolicy.leaveIndependentMenusNative(HookRuntime.targetPackage)) {
            runCatching { installDropDownPopupHook(loader) }
                .onFailure { module.log(Log.WARN, TAG, "MIUIX drop-down popup hook unavailable", it) }
            runCatching { installHyperPopupHook(loader) }
                .onFailure { module.log(Log.WARN, TAG, "HyperPopupWindow hook unavailable", it) }
        }
        runCatching { installDialogPanelHook(loader) }
            .onFailure { module.log(Log.WARN, TAG, "DialogParentPanel2 hook unavailable", it) }
        runCatching { installListSurfaceHook(loader) }
            .onFailure { module.log(Log.WARN, TAG, "MIUIX list popup hook unavailable", it) }
    }

    private fun installPopupViewHook(loader: ClassLoader) {
        val type = Class.forName(POPUP_VIEW, false, loader)
        // PopupView exposes the actual popup content through a stable public View
        // getter in both kept-name and obfuscated MIUIX releases.
        val contentGetter = type.getMethod("getContentView")
        check(View::class.java.isAssignableFrom(contentGetter.returnType))
        fun content(popup: View): View? = runCatching {
            contentGetter.invoke(popup) as? View
        }.getOrNull()
        type.declaredConstructors.forEachIndexed { index, ctor ->
            ctor.isAccessible = true
            MaterialHookDomains.card.hook(module, ctor).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:popupview-ctor-$index").intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? View)?.let { popup ->
                        content(popup)?.let { applyBackground(it, true) }
                    }
                    result
                }
        }
        // Keep MIUIX's pass-window blur setup on the menu layer. Our glass replaces its
        // surface after prepareShow, but cannot sample the backdrop if setup is skipped.
        val domain = MaterialHookDomains.card
        val token = domain.generation
        VerifiedMethodCache.resolve("popupview-prepare-show-v1", type, loader,
            VerifiedMethodShape(type, Boolean::class.javaPrimitiveType!!, arrayOf(View::class.java)),
            { domain.isCurrent(token) }, { discoverPrepareShow(type, loader) }) { members ->
            domain.hook(module, members.method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:popupview-show").intercept { chain ->
                    val result = chain.proceed()
                    if (result == true) (chain.thisObject as? View)?.let { popup ->
                        content(popup)?.let { applyBackground(it) }
                    }
                    result
                }
        }
    }

    private fun discoverPrepareShow(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            val method = owner.methods.singleOrNull { candidate ->
                candidate.returnTypeName == "boolean" && candidate.paramTypeNames == listOf("android.view.View") &&
                    candidate.invokes.any { it.className == "android.view.View" && it.name == "getLocalVisibleRect" } &&
                    candidate.invokes.any { it.className == "android.view.View" && it.name == "getWindowToken" } &&
                    candidate.invokes.any { it.className == "java.lang.ref.WeakReference" && it.name == "<init>" }
            } ?: return null
            return VerifiedMembers(method.getMethodInstance(loader))
        }
    }
    private fun installDialogPanelHook(loader: ClassLoader) {
        DynamicDialogPanelMaterial.install(module)
        val type = Class.forName(DIALOG_PANEL, false, loader)
        val draw = type.getDeclaredMethod("draw", Canvas::class.java).apply { isAccessible = true }
        MaterialHookDomains.card.hook(module, draw).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:dialogpanel-draw").intercept { chain ->
                (chain.thisObject as? View)?.let { panel ->
                    DynamicDialogPanelMaterial.update(panel, palette)
                }
                chain.proceed()
            }
    }

    private fun installDropDownPopupHook(loader: ClassLoader) {
        val type = Class.forName(LIST_POPUP, false, loader)
        val domain = MaterialHookDomains.card
        val token = domain.generation
        VerifiedMethodCache.resolve("dropdown-native-material-v1", type, loader,
            VerifiedMethodShape(type, Boolean::class.javaPrimitiveType!!, emptyArray(), View::class.java),
            { domain.isCurrent(token) }, { discoverDropDownMaterial(type, loader) }) { members ->
            val content = members.field ?: return@resolve
            domain.hook(module, members.method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:dropdown-native-material").intercept { chain ->
                    val result = chain.proceed()
                    val surface = runCatching { content.get(chain.thisObject) as? View }.getOrNull()
                    val config = surface?.let { palette.forContext(it.context) } ?: palette
                    if (surface != null && isListPopup(surface) &&
                        !shouldIgnore(surface) &&
                        config.enabledFor(HookRuntime.targetPackage, ComponentKeys.POPUP) &&
                        config.mode == CARD_BACKGROUND_SOFT_GLASS
                    ) true else result
                }
        }
    }

    // Both MIUIX variants gate the material using the popup's actual content View
    // and package name; the older variant renames the method and helper.
    private fun discoverDropDownMaterial(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            val method = owner.methods.singleOrNull { candidate ->
                candidate.returnTypeName == "boolean" && candidate.paramTypeNames.isEmpty() &&
                    candidate.invokes.any { it.className == "android.content.Context" && it.name == "getPackageName" } &&
                    candidate.invokes.any {
                        it.returnTypeName == "boolean" && (it.paramTypeNames ==
                            listOf("android.view.View", "java.lang.String") || it.paramTypeNames ==
                            listOf("android.view.View", "java.lang.String", "int"))
                    }
            } ?: return null
            val field = method.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                it.className == type.name && it.typeName == "android.view.View"
            } ?: return null
            return VerifiedMembers(method.getMethodInstance(loader), field.getFieldInstance(loader))
        }
    }
    private fun installHyperPopupHook(loader: ClassLoader) {
        val type = Class.forName(HYPER_POPUP, false, loader)
        val container = type.getMethod("getContainerView")
        // HyperPopupWindow also sets up the backdrop in applyMaterial. Let it run before
        // replacing the surface, rather than suppressing its blur and leaving a flat fill.
        type.getMethod("show", View::class.java).let { method ->
            MaterialHookDomains.card.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:hyperpopup-show").intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? android.widget.PopupWindow)?.let { popup ->
                        (container.invoke(popup) as? View)?.let { applyBackground(it, true) }
                    }
                    result
                }
        }
    }

    private fun installListSurfaceHook(loader: ClassLoader) {
        val frame = Class.forName(SMOOTH_FRAME, false, loader)
        val draw = frame.getDeclaredMethod("draw", Canvas::class.java).apply { isAccessible = true }
        MaterialHookDomains.card.hook(module, draw).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:popup-list-draw").intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null) {
                    if (DynamicActionSheetMaterial.isSurface(view)) {
                        DynamicActionSheetMaterial.update(view, palette)
                    } else if (isListPopup(view)) applyBackground(view)
                }
                chain.proceed()
            }
    }

    private fun isListPopup(frame: View): Boolean {
        val group = frame as? ViewGroup ?: return false
        for (i in 0 until group.childCount) {
            val spring = group.getChildAt(i) as? ViewGroup ?: continue
            val knownSpring = spring.javaClass.name == SPRING_BACK ||
                runCatching { spring.resources.getResourceEntryName(spring.id) }.getOrNull() == "miuix_popupwidget_popup_anim_container"
            if (!knownSpring) continue
            for (j in 0 until spring.childCount) {
                if (spring.getChildAt(j) is ListView) return true
            }
        }
        return false
    }

    /** Leave native surfaces untouched when the system denies backdrop sampling for this app. */
    private fun shouldIgnore(view: View): Boolean {
        if (PopupLayoutBridge.sameActivityMenu(view)) return false
        if (view.javaClass.name != DIALOG_PANEL && !isListPopup(view)) return false
        deniedWindowBlur[view]?.let { return it }
        val whitelisted = runCatching {
            View::class.java.getMethod("isPassWindowBlurWhitelisted", String::class.java)
                .invoke(view, view.context.packageName) as? Boolean
        }.getOrNull() ?: return false
        deniedWindowBlur[view] = !whitelisted
        return !whitelisted
    }

    internal fun owns(view: View): Boolean {
        if(SheetMaterialOwner.owns(view)) return true
        var node: View? = view
        repeat(8) {
            val current = node ?: return false
            if (current.javaClass.name == POPUP_VIEW || current.javaClass.name == DIALOG_PANEL ||
                current.javaClass.name == SMOOTH_FRAME &&
                    (isListPopup(current) || DynamicActionSheetMaterial.isSurface(current))
            ) return true
            node = current.parent as? View
        }
        return false
    }

    private fun reportRoute(view: View, mode: Int, route: String) {
        if(!view.isAttachedToWindow || !PopupLayoutBridge.verifiedMenu(view)) return
        val detail="$mode/$route"
        if(reportedRoutes.put(view,detail)!=detail)
            module.log(Log.DEBUG,TAG,"Popup material owner verified: mode=$mode route=$route")
    }
    internal fun releaseVerifiedMenu(view:View) { restoreBackground(view); reportedRoutes.remove(view); deniedWindowBlur.remove(view); nativeLiquidPopups.remove(view) }
    private fun applyBackground(view: View, refresh: Boolean = false) {
        // Independent MMS/Contacts menus are intentionally outside material adaptation.
        // The OS rejected native backdrop access; same-Activity menu routes stay enabled.
        if (PopupLayoutPolicy.leaveIndependentMenusNative(view.context.packageName) &&
            view.rootView.javaClass.simpleName == "PopupDecorView") return
        val config = palette.forContext(view.context)
        val sameWindow=PopupLayoutBridge.sameActivityMenu(view)
        val needsWindowBlur = config.mode == CARD_BACKGROUND_FROST || config.mode == CARD_BACKGROUND_SOFT_GLASS
        val popupEnabled=config.enabledFor(HookRuntime.targetPackage,ComponentKeys.POPUP)
        if(!popupEnabled) { reportRoute(view,config.mode,"scope-disabled"); restoreBackground(view);return }
        if(PopupLayoutBridge.verifiedMenu(view) && !view.isAttachedToWindow)return
        if (needsWindowBlur && shouldIgnore(view)) {
            reportRoute(view,config.mode,"native-window-blur-denied")
            if (replacements.containsKey(view) || glass.containsKey(view) || frost.containsKey(view) ||
                outlines.containsKey(view)) restoreBackground(view)
            return
        }
        val current = view.background
        val previous = replacements[view]
        if (current !== previous && (!originals.containsKey(view) || current != null)) {
            originals[view] = current
        }
        if (!originals.containsKey(view)) originals[view] = null
        val original = originals[view]
        if (popupEnabled && config.mode == CARD_BACKGROUND_LIQUID) nativeLiquidPopups[view] = Unit
        else nativeLiquidPopups.remove(view)
        val wantsGlass = popupEnabled && config.mode == CARD_BACKGROUND_SOFT_GLASS
        if (!popupEnabled ||
            config.mode == CARD_BACKGROUND_LIQUID && (!view.isAttachedToWindow || !view.isHardwareAccelerated ||
                LiquidBackdrops.source(view,allowHostOverlay=sameWindow) == null)) {
            reportRoute(view,config.mode,if(!popupEnabled) "scope-disabled" else
                if(config.mode==CARD_BACKGROUND_LIQUID) "native-no-approved-backdrop" else "native-fallback")
            restoreBackground(view)
            return
        }
        if (config.mode == CARD_BACKGROUND_LIQUID) {
            if (current is LiquidCardDrawable && current === previous && appliedPalettes[view] == config) return
            restoreBackground(view)
            val native = view.background
            val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val params = if (night && !config.darkFollowsLight) config.darkLiquidGlass else config.lightLiquidGlass
            val radius = DynamicPopupBackground.cornerRadius(native) ?: runCatching {
                (view.javaClass.getMethod("getCornerRadius").invoke(view) as Number).toFloat()
            }.getOrDefault(0f)
            if (radius <= 0f && !view.clipToOutline) return // unknown shape: keep the OEM corner mask
            val liquid = LiquidCardDrawable(view, params, radius,allowHostOverlay=sameWindow)
            originals[view] = native
            replacements[view] = liquid
            appliedPalettes[view] = config
            view.background = liquid
            if (sameWindow) MenuGlassHandoff.nativeRole(view)?.let { role ->
                nativeMenuLiquid.sync(view,config,true,0,module,role,liquidReady=true)
            }
            reportRoute(view,config.mode,if(sameWindow) "same-activity-liquid" else "local-liquid")
            return
        }
        (previous as? LiquidCardDrawable)?.dispose()
        if (current === previous && previous != null && !refresh && appliedPalettes[view] == config) {
            // MIUIX owns transient appearance/alpha during an anchor transfer.
            if (glass[view] == true) return
            if (frost[view] == true) return
            if (!wantsGlass && config.mode != CARD_BACKGROUND_FROST) return
            if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return
        }
        if (glass.remove(view) != null) DynamicSoftGlassDrawable.clearFromView(view)
        if (frost.remove(view) != null) DynamicFrostDrawable.clearFromView(view)
        if (outlines.containsKey(view)) {
            outlineListeners.remove(view)?.let(view::removeOnLayoutChangeListener)
            view.outlineProvider = outlines.remove(view)
            originalClipping.remove(view)?.let { view.clipToOutline = it }
            view.invalidateOutline()
        }
        val replacement = DynamicPopupBackground.create(original, view.context, config) ?: run {
            module.log(Log.WARN, TAG, "Popup background unavailable: ${original?.javaClass?.name}")
            return
        }
        replacements[view] = replacement
        appliedPalettes[view] = config
        view.background = replacement
        if(config.mode==CARD_BACKGROUND_COLOR) reportRoute(view,config.mode,"solid")
        if (config.mode == CARD_BACKGROUND_FROST && view.isAttachedToWindow && view.isHardwareAccelerated) {
            val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            val dark = night && !config.darkFollowsLight
            if (DynamicFrostDrawable.applyToView(
                    view, if (dark) config.darkBlur else config.lightBlur,
                    view.resources.displayMetrics.density,
                )
            ) {
                frost[view] = true
                reportRoute(view,config.mode,if(sameWindow) "same-activity-frost" else "window-frost")
                return
            }
            DynamicFrostDrawable.clearFromView(view)
        }
        if (wantsGlass) {
            if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return
            val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            val dark = night && !config.darkFollowsLight
            val color = if (dark) config.darkFrost else config.lightFrost
            val params = if (dark) config.darkGlass else config.lightGlass
            if (DynamicSoftGlassDrawable.applyToView(
                    view, color, params, view.resources.displayMetrics.density,
                )
            ) {
                if (view.javaClass.name == SMOOTH_FRAME && isListPopup(view) &&
                    view.rootView.javaClass.simpleName == "PopupDecorView"
                ) {
                    val radius = DynamicPopupBackground.cornerRadius(original) ?: runCatching {
                        (view.javaClass.getMethod("getCornerRadius").invoke(view) as Number).toFloat()
                    }.getOrDefault(0f)
                    if (radius > 0f) {
                        outlines[view] = view.outlineProvider
                        originalClipping[view] = view.clipToOutline
                        view.outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(v: View, outline: Outline) {
                                val currentRadius = DynamicPopupBackground.cornerRadius(v.background) ?: radius
                                outline.setRoundRect(0, 0, v.width, v.height, currentRadius)
                            }
                        }
                        view.clipToOutline = true
                        val updateOutline: (View) -> Unit = { v ->
                            v.invalidateOutline()
                            runCatching {
                                val currentRadius = DynamicPopupBackground.cornerRadius(v.background) ?: radius
                                val node = View::class.java.getDeclaredField("mRenderNode")
                                    .apply { isAccessible = true }.get(v) as RenderNode
                                node.setOutline(Outline().apply {
                                    setRoundRect(0, 0, v.width, v.height, currentRadius)
                                    alpha = 1f
                                })
                                node.setClipToOutline(true)
                                node.setClipToBounds(true)
                            }.onFailure {
                                module.log(Log.WARN, TAG, "Drop-down glass outline unavailable", it)
                            }
                        }
                        val listener = object : View.OnLayoutChangeListener {
                            override fun onLayoutChange(
                                v: View, left: Int, top: Int, right: Int, bottom: Int,
                                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                            ) {
                                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                                    updateOutline(v)
                                }
                            }
                        }
                        outlineListeners[view] = listener
                        view.addOnLayoutChangeListener(listener)
                        if (view.width > 0 && view.height > 0) updateOutline(view)
                    }
                }
                // SmoothContainerDrawable2 paints its child directly; tinting the wrapper
                // transparent does not remove that opaque fill on MIUIX builds.
                DynamicPopupBackground.clearFill(replacement)
                glass[view] = true
                reportRoute(view,config.mode,if(sameWindow) "same-activity-glass" else "window-glass")
                return
            }
            DynamicSoftGlassDrawable.clearFromView(view)
            replacement.setTintList(null)
            glass[view] = false
            reportRoute(view,config.mode,"native-glass-unavailable")
        }
    }

    private fun restoreBackground(view: View) {
        nativeMenuLiquid.release(view)
        appliedPalettes.remove(view)
        if (glass.remove(view) != null) DynamicSoftGlassDrawable.clearFromView(view)
        if (frost.remove(view) != null) DynamicFrostDrawable.clearFromView(view)
        if (outlines.containsKey(view)) {
            outlineListeners.remove(view)?.let(view::removeOnLayoutChangeListener)
            view.outlineProvider = outlines.remove(view)
            originalClipping.remove(view)?.let { view.clipToOutline = it }
            view.invalidateOutline()
        }
        val replacement = replacements.remove(view)
        (replacement as? LiquidCardDrawable)?.dispose()
        if (replacement != null && view.background === replacement && originals.containsKey(view)) {
            view.background = originals[view]
        }
        originals.remove(view)
    }
}
