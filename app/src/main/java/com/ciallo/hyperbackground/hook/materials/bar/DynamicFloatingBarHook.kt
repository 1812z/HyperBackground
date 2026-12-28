package com.ciallo.hyperbackground.hook.materials.bar

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains

import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
import android.os.Handler
import android.os.Looper
import android.view.View
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.KEY_DARK_LIQUID
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_LIQUID
import com.ciallo.hyperbackground.hook.materials.render.ScopedLiquidSurfaces
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_CARD_DARK_FOLLOWS_LIGHT
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_FLOATING_BAR
import com.ciallo.hyperbackground.appearance.KEY_CUSTOM_CARD_ENABLED
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_FROST_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_SOFT_GLASS
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.util.Collections
import java.util.WeakHashMap

/** Only suspended MIUIX action menus; docked bottom bars keep their native material. */
internal object DynamicFloatingBarHook {
    private val liquid = ScopedLiquidSurfaces(MaterialHookDomains.card)
    private const val TAG = "HyperBackgroundBars"
    private const val VIEW_CLASS = "miuix.appcompat.internal.view.menu.action.ResponsiveActionMenuView"

    private val views = Collections.synchronizedMap(WeakHashMap<View, Unit>())
    private val materialSignatures = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val handler = Handler(Looper.getMainLooper())
    private var preferences: SharedPreferences? = null
    @Volatile private var palette = DynamicMaterialPalette()
    private var refresh: (() -> Unit)? = null
    private val keys = setOf(
        KEY_CUSTOM_CARD_ENABLED, KEY_COMPONENT_FLOATING_BAR, KEY_CARD_BACKGROUND_MODE, KEY_DARK_CARD_BACKGROUND_MODE,
        KEY_CARD_DARK_FOLLOWS_LIGHT, KEY_LIGHT_CARD_COLOR, KEY_DARK_CARD_COLOR,
        KEY_LIGHT_FROST_COLOR, KEY_DARK_FROST_COLOR, KEY_LIGHT_CARD_BLUR, KEY_DARK_CARD_BLUR,
        KEY_LIGHT_SOFT_GLASS, KEY_DARK_SOFT_GLASS, KEY_LIGHT_LIQUID, KEY_DARK_LIQUID,
        KEY_APP_SCOPE_DISABLED, KEY_APP_COMPONENT_DISABLED,
    )
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (MaterialHookDomains.card.isActive && (key == null || key in keys)) {
            val token = MaterialHookDomains.card.generation
            handler.post {
                if (!MaterialHookDomains.card.isCurrent(token)) return@post
                palette = DynamicMaterialPalette.read(prefs)
                refresh?.invoke()
            }
        }
    }

    fun applyExistingOwner(view: View) {
        if (preferences != null && view.javaClass.name == VIEW_CLASS && view.isAttachedToWindow) {
            views[view] = Unit
            runCatching { refresh?.invoke() }
        }
    }

    fun clearForDisable() {
        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = null
        handler.removeCallbacksAndMessages(null)
        palette = DynamicMaterialPalette()
        liquid.clear()
        val materialViews = synchronized(materialSignatures) { materialSignatures.keys.toList() }
        materialViews.forEach { view -> runCatching { FloatingBarMaterial.clear(view) } }
        materialSignatures.clear()
        // With the domain inactive, native updateBackground proceeds unchanged.
        runCatching { refresh?.invoke() }
        refresh = null
        views.clear()
    }

    fun install(module: XposedModule, loader: ClassLoader, prefs: SharedPreferences) {
        val type = runCatching { Class.forName(VIEW_CLASS, false, loader) }.getOrNull() ?: return
        val domain = MaterialHookDomains.card
        val epoch = domain.generation
        VerifiedMethodCache.resolve("floating-action-menu-writer-v1", type, loader,
            VerifiedMethodShape(type, Void.TYPE, emptyArray()), { domain.isCurrent(epoch) },
            { discoverWriter(type, loader) }) { members ->
                installResolved(module, type, prefs, members.method)
            }
    }

    private fun discoverWriter(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            val writer = owner.methods.singleOrNull { method ->
                method.returnTypeName == "void" && method.paramTypeNames.isEmpty() &&
                    method.invokes.any { it.name == "setOutlineProvider" &&
                        it.paramTypeNames == listOf("android.view.ViewOutlineProvider") } &&
                    method.invokes.any { it.name == "setBackground" &&
                        it.paramTypeNames == listOf("android.graphics.drawable.Drawable") } &&
                    method.usingFields.map { it.field }.distinctBy { it.descriptor }
                        .count { it.className == type.name && it.typeName == "android.graphics.drawable.Drawable" } >= 3
            } ?: return null
            return VerifiedMembers(writer.getMethodInstance(loader))
        }
    }

    private fun installResolved(module: XposedModule, type: Class<*>, prefs: SharedPreferences, update: Method) {
        val suspend = type.getMethod("isSuspend")
        val blur = type.getMethod("isApplyBlur")
        // The native writer already selected the correct suspended background. Retain
        // a detached template from its unblurred branch only; never guess which of
        // the several equally typed private Drawable fields contains the source.
        val nativeBackgrounds = WeakHashMap<View, Drawable.ConstantState>()

        fun routeLiquid(view: View, active: DynamicMaterialPalette): Boolean {
            if (active.mode != CARD_BACKGROUND_LIQUID || suspend.invoke(view) != true ||
                !active.enabledFor(HookRuntime.targetPackage, ComponentKeys.FLOATING_BAR)
            ) {
                liquid.release(view)
                return false
            }
            views[view] = Unit
            if (materialSignatures.remove(view) != null) FloatingBarMaterial.clear(view)
            // The native blurred bar owns its RenderNode; replacing only the drawable would
            // double-material it. Let MIUIX keep that branch and its original background.
            if (blur.invoke(view) != true) liquid.apply(view, active) else liquid.release(view)
            return true
        }

        MaterialHookDomains.card.hook(module, update).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-bars:suspended-background").intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View ?: return@intercept result
                val active = palette.forContext(view.context)
                if (routeLiquid(view, active)) return@intercept result
                if (suspend.invoke(view) == true) {
                    views[view] = Unit
                    // Keep the native blur unless the user explicitly selected a solid color.
                    if (blur.invoke(view) != true || active.mode == CARD_BACKGROUND_COLOR &&
                        active.enabledFor(HookRuntime.targetPackage, ComponentKeys.FLOATING_BAR)
                    ) {
                        if (blur.invoke(view) != true) view.background?.constantState?.let {
                            nativeBackgrounds[view] = it
                        }
                        val original = if (blur.invoke(view) != true) view.background else
                            nativeBackgrounds[view]?.newDrawable(view.resources, view.context.theme)
                        FloatingBarMaterial.background(original, view.context, palette)
                            ?.let { view.background = it }
                    }
                }
                result
            }

        val layout = type.getDeclaredMethod(
            "onLayout", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        MaterialHookDomains.card.hook(module, layout).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-bars:material-layout").intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View ?: return@intercept result
                val active = palette.forContext(view.context)
                if (routeLiquid(view, active)) return@intercept result
                val signature = if (suspend.invoke(view) == true && blur.invoke(view) != true &&
                    view.isAttachedToWindow
                ) FloatingBarMaterial.signature(view, palette) else 0
                val previous = materialSignatures[view]
                if (previous != null && previous != signature) {
                    FloatingBarMaterial.clear(view)
                    materialSignatures.remove(view)
                }
                if (signature != 0 && materialSignatures[view] != signature &&
                    FloatingBarMaterial.apply(view, palette)
                ) materialSignatures[view] = signature
                result
            }

        val detach = type.getDeclaredMethod("onDetachedFromWindow").apply { isAccessible = true }
        MaterialHookDomains.card.hook(module, detach).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-bars:material-detach").intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && materialSignatures.remove(view) != null) {
                    FloatingBarMaterial.clear(view)
                }
                chain.proceed()
            }

        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = prefs
        palette = DynamicMaterialPalette.read(prefs)
        refresh = {
            val active = synchronized(views) { views.keys.toList() }
            active.forEach { view ->
                if (view.isAttachedToWindow) runCatching {
                    update.invoke(view)
                    view.requestLayout()
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }
}
