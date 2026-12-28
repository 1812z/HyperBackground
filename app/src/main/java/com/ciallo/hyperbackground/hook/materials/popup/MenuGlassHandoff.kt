package com.ciallo.hyperbackground.hook.materials.popup

import android.content.res.Configuration
import android.view.View
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.materials.render.glassRadii
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** MIUIX obtains its transient surface tokens from both ITransformableView endpoints.
 * The container, list and animated dim remain OEM-owned. No timers or frame watchers. */
internal object MenuGlassHandoff {
    private val endpoints = WeakHashMap<View, WeakReference<View>>()
    private val nativeRoles = WeakHashMap<View, WeakReference<Any>>()
    fun nativeRole(panel: View): Any? = nativeRoles[panel]?.get()
    private val observed = HashSet<Method>()
    private val resolved = HashSet<Class<*>>()
    private val delegates = HashMap<Class<*>, List<Field>>()
    fun clear() { endpoints.clear(); nativeRoles.clear(); observed.clear(); resolved.clear(); delegates.clear() }

    fun bind(module: XposedModule, popup: Any, anchor: View, panel: View) {
        if (!PopupLayoutBridge.verifiedMenu(panel) || !anchor.isAttachedToWindow) return
        if (!runCatching {
            anchor.javaClass.getMethod("getContainerView").invoke(anchor) === anchor &&
                anchor.javaClass.getMethod("getContentView").invoke(anchor) is View
        }.getOrDefault(false)) return
        endpoints[anchor] = WeakReference(panel)
        endpoints[panel] = WeakReference(panel)
        inspect(module, anchor.javaClass)
        // The popup endpoint is an anonymous implementing object: getDeclaredClasses()
        // alone does not enumerate it. Select by the public MIUIX contract and actual host.
        val fields = delegates.getOrPut(popup.javaClass) {
            generateSequence<Class<*>>(popup.javaClass) { it.superclass }
                .takeWhile { !it.name.startsWith("android.") }.flatMap { it.declaredFields.asSequence() }
                .filter { !Modifier.isStatic(it.modifiers) && it.type.isInterface && runCatching {
                    it.type.getMethod("getGlassShaderParams").returnType == FloatArray::class.java &&
                        it.type.getMethod("getGlassBlurRadius").returnType == IntArray::class.java
                }.getOrDefault(false) }.onEach { it.isAccessible = true }.toList()
        }
        for (field in fields) runCatching {
            val role = field.get(popup) ?: return@runCatching
            val view = field.type.getMethod("getContainerView").invoke(role)
            if (view === panel) {
                nativeRoles[panel] = WeakReference(role)
                inspect(module, role.javaClass)
            }
        }
    }

    private fun inspect(module: XposedModule, type: Class<*>) {
        if (!resolved.add(type)) return
        val container = runCatching { type.getMethod("getContainerView") }.getOrNull() ?: return
        if (!View::class.java.isAssignableFrom(container.returnType)) return
        for ((name, expected) in listOf("getGlassShaderParams" to FloatArray::class.java,
                "getGlassBlurRadius" to IntArray::class.java)) {
            val method = runCatching { type.getMethod(name) }.getOrNull() ?: continue
            if (method.returnType != expected || Modifier.isAbstract(method.modifiers) ||
                Modifier.isStatic(method.modifiers) || !observed.add(method)) continue
            runCatching {
                MaterialHookDomains.card.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val original = chain.proceed()
                        if (original == null) return@intercept original // native capability/floating gate
                        val endpoint = chain.thisObject ?: return@intercept original
                        // Shared default interface methods may be invoked on unrelated endpoints.
                        val host = if (endpoint is View) endpoint else runCatching {
                            endpoint.javaClass.getMethod("getContainerView").apply { isAccessible = true }.invoke(endpoint) as? View
                        }.getOrNull() ?: return@intercept original
                        val panel = endpoints[host]?.get() ?: return@intercept original
                        if (host.rootView !== panel.rootView || !PopupLayoutBridge.sameActivityMenu(panel))
                            return@intercept original
                        val cfg = DynamicPopupMaterialHook.menuPalette(panel)
                        if (cfg.mode != CARD_BACKGROUND_SOFT_GLASS ||
                            !cfg.enabledFor(HookRuntime.targetPackage, ComponentKeys.POPUP) ||
                            !cfg.enabledFor(HookRuntime.targetPackage, ComponentKeys.TOP_BAR_BUTTON) ||
                            !BionicsGlassMaterial.isBionicsActive(panel.context)) return@intercept original
                        val night = !cfg.darkFollowsLight && panel.resources.configuration.uiMode and
                            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                        val config = if (night) cfg.darkGlass else cfg.lightGlass
                        val external = HyperLightSource.current(config)
                        if (expected === FloatArray::class.java) {
                            if (original is FloatArray && original.size != 42) return@intercept original
                            BionicsGlassMaterial.tintedParams(BionicsGlassMaterial.baseParams(), config,
                                if (night) cfg.darkFrost else cfg.lightFrost, external)
                        } else {
                            if (original is IntArray && original.size != 2) return@intercept original
                            val radius = glassRadii(config, panel.resources.displayMetrics.density, external)
                            intArrayOf(radius.small, radius.large)
                        }
                    }
            }.onFailure { observed.remove(method) }
        }
    }
}
