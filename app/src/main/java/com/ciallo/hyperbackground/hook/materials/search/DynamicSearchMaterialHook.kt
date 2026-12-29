package com.ciallo.hyperbackground.hook.materials.search

import com.ciallo.hyperbackground.hook.targets.settings.SettingsHomeSearchLiquid
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PorterDuff
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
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
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_SEARCH
import com.ciallo.hyperbackground.appearance.KEY_CUSTOM_CARD_ENABLED
import com.ciallo.hyperbackground.appearance.KEY_DARK_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_COLOR
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_SOFT_GLASS
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import java.util.Collections
import java.util.WeakHashMap

/** Own MIUIX search surfaces independently of rounded standalone cards. */
internal object DynamicSearchMaterialHook {
    private val liquid = ScopedLiquidSurfaces(MaterialHookDomains.card)
    private const val TAG = "HyperBackgroundSearch"
    private const val STUB = "miuix.appcompat.app.SearchModeStubView"
    private const val ACTION = "miuix.appcompat.internal.app.widget.SearchActionModeView"
    private const val MATERIAL = "miuix.appcompat.app.SearchViewMaterialImpl"

    private data class Surface(val original: Drawable, var replacement: Drawable? = null, var mode: Int = -1)
    private val tracked = Collections.synchronizedMap(WeakHashMap<View, Surface>())
    private val owners = Collections.synchronizedMap(WeakHashMap<View, View.OnAttachStateChangeListener>())
    private val pending = WeakHashMap<View, Pair<ViewTreeObserver, ViewTreeObserver.OnPreDrawListener>>()
    private val nativeMaterials = Collections.synchronizedMap(WeakHashMap<View, Pair<WeakReference<Any>, WeakReference<View>>>())
    private val observedLegacyApply=WeakHashMap<View,Method>()
    private val nativeEffects = WeakHashMap<View, Unit>()
    private val restoringNative = ThreadLocal<Boolean>()
    private val clearingForLens = ThreadLocal<Boolean>()
    private val held = WeakHashMap<View, WeakReference<Any>>()
    private var takeSettingsLens: ((View, View, DynamicMaterialPalette) -> Boolean)? = null
    private var resumeSettingsNative: ((View, Any) -> Unit)? = null

    private fun releaseSettings(view: View, resume: Boolean) {
        val instance = held.remove(view)?.get()
        SettingsHomeSearchLiquid.release(view)
        if (resume && view.isAttachedToWindow && instance != null) {
            runCatching { resumeSettingsNative?.invoke(view, instance) }
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var palette = DynamicMaterialPalette()
    private var preferences: SharedPreferences? = null
    private val keys = setOf(
        KEY_CUSTOM_CARD_ENABLED, KEY_CARD_BACKGROUND_MODE, KEY_DARK_CARD_BACKGROUND_MODE, KEY_COMPONENT_SEARCH,
        KEY_CARD_DARK_FOLLOWS_LIGHT, KEY_LIGHT_FROST_COLOR, KEY_DARK_FROST_COLOR,
        KEY_LIGHT_CARD_COLOR, KEY_DARK_CARD_COLOR, KEY_LIGHT_CARD_BLUR, KEY_DARK_CARD_BLUR,
        KEY_LIGHT_SOFT_GLASS, KEY_DARK_SOFT_GLASS, KEY_LIGHT_LIQUID, KEY_DARK_LIQUID,
        KEY_APP_SCOPE_DISABLED, KEY_APP_COMPONENT_DISABLED,
    )
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (MaterialHookDomains.card.isActive && (key == null || key in keys)) {
            val token = MaterialHookDomains.card.generation
            handler.post {
                if (!MaterialHookDomains.card.isCurrent(token)) return@post
                palette = DynamicMaterialPalette.read(prefs)
                synchronized(owners) { owners.keys.toList() }.forEach { owner ->
                    if (owner.isAttachedToWindow) applyChildren(owner)
                }
            }
        }
    }

    fun install(module: XposedModule, loader: ClassLoader, prefs: SharedPreferences) {
        // Owners and their palette have independent lifecycles. A minor MIUIX private
        // symbol change must not leave installed owner hooks using the empty palette.
        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = prefs
        palette = DynamicMaterialPalette.read(prefs)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        val stub = Class.forName(STUB, false, loader)
        val action = Class.forName(ACTION, false, loader)
        val attach = ViewGroup::class.java.declaredMethods.first {
            it.name == "dispatchAttachedToWindow" && it.parameterCount == 2
        }.apply { isAccessible = true }
        MaterialHookDomains.card.hook(module, attach).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-search:owner-attached").intercept { chain ->
                val result = chain.proceed()
                val owner = chain.thisObject as? View
                if (owner != null && (stub.isInstance(owner) || action.isInstance(owner))) watch(owner)
                result
            }

        // MIUIX overwrites the shader during floating/collapsed transitions. Run after its
        // per-view material setter, still before the frame is drawn.
        val material = runCatching { Class.forName(MATERIAL,false,loader) }.getOrNull() ?: return
        val domain = MaterialHookDomains.card
        val epoch = domain.generation
        VerifiedMethodCache.resolveNames("search-native-material-v1", { domain.isCurrent(epoch) },
            { names -> restoreSearchMembers(material, names) },
            { discoverSearchMembers(material, loader) }) { api ->
            installNativeMaterial(module, stub, action, api)
            handler.post {
                if (domain.isCurrent(epoch)) synchronized(owners) { owners.keys.toList() }
                    .filter { it.isAttachedToWindow }.forEach(::applyChildren)
            }
        }
    }

    private data class NativeMaterialApi(
        val apply: java.lang.reflect.Method,
        val clear: java.lang.reflect.Method,
        val enabled: java.lang.reflect.Method,
    )

    private fun restoreSearchMembers(type: Class<*>, names: List<String>): NativeMaterialApi? = runCatching {
        if (names.size != 3 || names.distinct().size != 3) return null
        if (type.declaredFields.count { !Modifier.isStatic(it.modifiers) &&
                ViewGroup::class.java.isAssignableFrom(it.type) } != 1) return null
        val apply = type.getDeclaredMethod(names[0], View::class.java)
        val clear = type.getDeclaredMethod(names[1], View::class.java)
        val enabled = type.getDeclaredMethod(names[2])
        if (listOf(apply, clear, enabled).any { Modifier.isStatic(it.modifiers) } ||
            apply.returnType != Void.TYPE || clear.returnType != Void.TYPE ||
            enabled.returnType != Boolean::class.javaPrimitiveType) return null
        listOf(apply, clear, enabled).forEach { it.isAccessible = true }
        NativeMaterialApi(apply, clear, enabled)
    }.getOrNull()

    /** Both MIUIX releases route apply and clear through separate per-child loops.
     * Only the apply callback reads display metrics for physical blur radii.
     * The enabled getter reads the same Boolean written by the two-Boolean
     * transition; no member-name or first-match assumptions are necessary.
     */
    private fun discoverSearchMembers(type: Class<*>, loader: ClassLoader): List<String>? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            fun perView(method: org.luckypray.dexkit.result.MethodData) =
                method.returnTypeName == "void" && method.paramTypeNames == listOf("android.view.View")
            val loops = owner.methods.filter { method ->
                method.returnTypeName == "void" && method.paramTypeNames.isEmpty() &&
                    method.invokes.any { it.name == "getChildAt" && it.returnTypeName == "android.view.View" } &&
                    method.invokes.any { it.name == "getVisibility" && it.returnTypeName == "int" } &&
                    method.invokes.count { it.className == type.name && perView(it) } == 1
            }
            val pair = loops.flatMap { loop -> loop.invokes.filter { it.className == type.name && perView(it) } }
                .distinctBy { it.descriptor }
            val apply = pair.singleOrNull { method ->
                method.invokes.any { it.className == "android.content.res.Resources" && it.name == "getDisplayMetrics" }
            } ?: return null
            val clear = pair.singleOrNull { it.descriptor != apply.descriptor } ?: return null
            val transition = owner.methods.singleOrNull { method ->
                method.returnTypeName == "void" && method.paramTypeNames == listOf("boolean", "boolean") &&
                    method.usingFields.any { use -> use.field.className == type.name &&
                        use.field.typeName == "boolean" &&
                        use.field.writers.any { it.descriptor == method.descriptor } }
            } ?: return null
            val state = transition.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                it.className == type.name && it.typeName == "boolean" &&
                    it.writers.any { writer -> writer.descriptor == transition.descriptor }
            } ?: return null
            val getter = owner.methods.singleOrNull { method ->
                method.returnTypeName == "boolean" && method.paramTypeNames.isEmpty() &&
                    method.usingFields.map { it.field }.distinctBy { it.descriptor }.let {
                        it.size == 1 && it.single().descriptor == state.descriptor
                    }
            } ?: return null
            return listOf(apply.name, clear.name, getter.name)
        }
    }

    private fun installNativeMaterial(module: XposedModule, stub: Class<*>, action: Class<*>, api: NativeMaterialApi) {
        val applyNative = api.apply
        val clearNative = api.clear
        val nativeEnabled = api.enabled
        // Late installation is common on a cold DexKit cache. Obtain the current controller
        // from the verified stub by its uniquely typed field, not an obfuscated member name.
        val controller = stub.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == applyNative.declaringClass
        }?.apply { isAccessible = true }
        if (controller != null) {
            resumeSettingsNative = { target, instance ->
                if (nativeEnabled.invoke(instance) == true) {
                    restoringNative.set(true)
                    try { applyNative.invoke(instance, target) } finally { restoringNative.remove() }
                }
            }
            takeSettingsLens = take@{ target, owner, cfg ->
                if (!stub.isInstance(owner)) return@take false
                val instance = controller.get(owner)
                val active = instance != null && nativeEnabled.invoke(instance) == true
                if (!SettingsHomeSearchLiquid.apply(target, cfg)) return@take false
                if (active && instance != null && held[target]?.get() !== instance) {
                    clearingForLens.set(true)
                    try {
                        clearNative.invoke(instance, target)
                        held[target] = WeakReference(instance)
                    } catch (_: ReflectiveOperationException) {
                        releaseSettings(target, false)
                        return@take false
                    } finally { clearingForLens.remove() }
                }
                true
            }
        }
        MaterialHookDomains.card.hook(module, applyNative).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-search:native-material").intercept { chain ->
                val result = chain.proceed()
                val view = chain.getArg(0) as? View ?: return@intercept result
                val owner = findOwner(view, stub, action)
                if (owner != null) {
                    if (restoringNative.get() != true) held.remove(view)
                    watch(owner)
                    val nativeOwnsShader = runCatching { nativeEnabled.invoke(chain.thisObject) == true }
                        .getOrDefault(true)
                    ownedChildren(owner).forEach { surface ->
                        if (nativeOwnsShader) nativeEffects[surface] = Unit else nativeEffects.remove(surface)
                        chain.thisObject?.let {
                            nativeMaterials[surface] = WeakReference(it) to WeakReference(view)
                        }
                    }
                    if (restoringNative.get() != true) applyChildren(owner)
                }
                result
            }
        MaterialHookDomains.card.hook(module, clearNative).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-search:native-clear").intercept { chain ->
                if (clearingForLens.get() == true) return@intercept chain.proceed()
                val view = chain.getArg(0) as? View
                val owner = view?.let { findOwner(it, stub, action) }
                if (owner != null) ownedChildren(owner).forEach {
                    nativeEffects.remove(it)
                    held.remove(it)
                    if (SettingsHomeSearchLiquid.owns(it)) return@forEach
                    liquid.release(it)
                    restore(it, false)
                }
                chain.proceed()
            }
        reapplyNative = refresh@{ surface ->
            val (materialRef, targetRef) = nativeMaterials[surface] ?: return@refresh
            val instance = materialRef.get() ?: return@refresh
            val target = targetRef.get() ?: return@refresh
            if (nativeEnabled.invoke(instance) == true) {
                restoringNative.set(true)
                try {
                    applyNative.invoke(instance, target)
                } finally {
                    restoringNative.remove()
                }
            }
        }
    }

    private fun applyChildren(owner: View) {
        ownedChildren(owner).forEach { apply(it, owner) }
    }

    private var reapplyNative: ((View) -> Unit)? = null

    private fun scheduleApply(owner: View, token: Long) {
        if (!MaterialHookDomains.card.isCurrent(token)) return
        removePending(owner)
        val observer = owner.viewTreeObserver
        if (!observer.isAlive) return
        val callback = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                removePending(owner)
                if (MaterialHookDomains.card.isCurrent(token)) applyChildren(owner)
                return true
            }
        }
        pending[owner] = observer to callback
        observer.addOnPreDrawListener(callback)
    }

    private fun removePending(owner: View) {
        val (observer, callback) = pending.remove(owner) ?: return
        if (observer.isAlive) observer.removeOnPreDrawListener(callback)
    }

    fun applyExistingOwner(view: View) {
        if (preferences != null && (view.javaClass.name == STUB || view.javaClass.name == ACTION)) watch(view)
    }

    private fun watch(owner: View) {
        if (!MaterialHookDomains.card.isActive || owners.containsKey(owner)) return
        val token = MaterialHookDomains.card.generation
        val attach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                scheduleApply(v, token)
            }
            override fun onViewDetachedFromWindow(v: View) {
                removePending(v)
                if (!MaterialHookDomains.card.isCurrent(token)) return
                ownedChildren(v).forEach { child ->
                    nativeEffects.remove(child)
                    releaseSettings(child, false)
                    nativeMaterials.remove(child)
                    observedLegacyApply.remove(child)
                    restore(child, false)
                }
            }
        }
        owners[owner] = attach
        owner.addOnAttachStateChangeListener(attach)
        scheduleApply(owner, token)
    }

    fun clearForDisable() {
        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = null
        handler.removeCallbacksAndMessages(null)
        palette = DynamicMaterialPalette()
        liquid.clear()
        synchronized(owners) { owners.keys.toList() }.forEach { owner ->
            ownedChildren(owner).forEach { releaseSettings(it, true) }
        }
        held.clear()
        takeSettingsLens = null
        resumeSettingsNative = null
        synchronized(owners) { owners.entries.map { it.key to it.value } }.forEach { (owner, attach) ->
            owner.removeOnAttachStateChangeListener(attach)
            removePending(owner)
        }
        pending.keys.toList().forEach(::removePending)
        owners.clear()
        synchronized(tracked) { tracked.keys.toList() }.forEach { view ->
            runCatching { restore(view) }
        }
        tracked.clear()
        nativeEffects.clear()
        nativeMaterials.clear()
        observedLegacyApply.clear()
        reapplyNative = null
        restoringNative.remove()
    }

    private fun ownedChildren(owner: View): List<View> {
        owner as? ViewGroup ?: return emptyList()
        // Both SearchModeStubView and SearchActionModeView expose their material parent as a
        // direct child. The painted surface can be that child or one level below it.
        val parent = runCatching {
            owner.javaClass.getMethod("getMaterialTargetParent").invoke(owner) as? ViewGroup
        }.getOrNull() ?: return emptyList()
        val result = ArrayList<View>(1)
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (isSearchSurface(child)) result.add(child)
        }
        if (result.isEmpty() && isSearchSurface(parent)) result.add(parent)
        return result
    }

    private fun isSearchSurface(view: View): Boolean =
        view is ViewGroup && view.background != null &&
            view.findViewById<View>(android.R.id.input) != null

    private fun findOwner(view: View, stub: Class<*>, action: Class<*>): View? {
        var current: View? = view
        repeat(4) {
            val candidate = current ?: return null
            if (stub.isInstance(candidate) || action.isInstance(candidate)) return candidate
            current = candidate.parent as? View
        }
        return null
    }

    private fun apply(view: View, owner: View) {
        val config = palette.forContext(view.context)
        if (config.mode == CARD_BACKGROUND_LIQUID && config.enabledFor(HookRuntime.targetPackage, ComponentKeys.SEARCH)) {
            if (tracked.containsKey(view)) restore(view)
            if (SettingsHomeSearchLiquid.matches(view, owner)) {
                liquid.release(view)
                takeSettingsLens?.invoke(view, owner, config)
                return // unverified/native owner: never replace a half-known selector
            }
            // An active MIUIX search shader is not reconstructible; keep its native surface
            // rather than layering an opaque/blurred RenderNode under the liquid lens.
            if (nativeEffects.containsKey(view)) liquid.release(view) else liquid.apply(view, config)
            return
        }
        releaseSettings(view, true)
        liquid.release(view)
        if (!config.enabledFor(HookRuntime.targetPackage, ComponentKeys.SEARCH)) {
            restore(view)
            return
        }
        if (!view.isAttachedToWindow) return
        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val dark = night && !config.darkFollowsLight
        val current = view.background ?: return
        val previous = tracked[view]
        val state = if (previous == null || current !== previous.replacement && current !== previous.original) {
            if (previous != null) clearEffects(view, previous.mode)
            Surface(current).also { tracked[view] = it }
        } else previous
        if (state.mode != config.mode) {
            clearEffects(view, state.mode)
            if (state.mode == CARD_BACKGROUND_SOFT_GLASS) state.original.setTintList(null)
        }
        val color = if (dark) config.darkFrost else config.lightFrost
        val density = view.resources.displayMetrics.density
        when (config.mode) {
            CARD_BACKGROUND_SOFT_GLASS -> {
                if (view.background === state.replacement) view.background = state.original
                state.replacement = null
                if (view.isHardwareAccelerated && DynamicSoftGlassDrawable.applyToView(
                        view, color, if (dark) config.darkGlass else config.lightGlass, density,
                    )
                ) state.mode = config.mode else {
                    DynamicSoftGlassDrawable.clearFromView(view)
                    state.mode = -1
                }
            }
            CARD_BACKGROUND_FROST, CARD_BACKGROUND_COLOR -> {
                val fill = if (config.mode == CARD_BACKGROUND_COLOR) {
                    if (dark) config.dark else config.light
                } else color
                val replacement = tintedBackground(state.original, view, fill)
                view.background = replacement
                state.replacement = replacement
                state.mode = config.mode
                if (config.mode == CARD_BACKGROUND_FROST &&
                    (!view.isHardwareAccelerated || !DynamicFrostDrawable.applyToView(
                        view, if (dark) config.darkBlur else config.lightBlur, density,
                    ))
                ) DynamicFrostDrawable.clearFromView(view)
            }
        }
    }

    private fun tintedBackground(original: Drawable, view: View, color: Int): Drawable {
        val copy = runCatching {
            original.constantState?.newDrawable(view.resources, view.context.theme)?.mutate()
        }.getOrNull() ?: return ColorDrawable(color)
        val childSet = runCatching {
            if (copy.javaClass.name != "miuix.smooth.SmoothContainerDrawable2") return@runCatching false
            copy.javaClass.getMethod("setChildDrawable", Drawable::class.java)
                .invoke(copy, ColorDrawable(color))
            true
        }.getOrDefault(false)
        if (!childSet) copy.setColorFilter(color, PorterDuff.Mode.SRC_IN)
        return copy
    }

    private fun clearEffects(view: View, mode: Int) {
        when (mode) {
            CARD_BACKGROUND_SOFT_GLASS -> DynamicSoftGlassDrawable.clearFromView(view)
            CARD_BACKGROUND_FROST -> DynamicFrostDrawable.clearFromView(view)
        }
    }

    private fun restore(view: View, restoreNative: Boolean = true) {
        val state = tracked.remove(view) ?: return
        clearEffects(view, state.mode)
        if (view.background === state.replacement) view.background = state.original
        if (state.mode == CARD_BACKGROUND_SOFT_GLASS) state.original.setTintList(null)
        if (restoreNative && view.isAttachedToWindow) {
            runCatching { reapplyNative?.invoke(view) }
        }
    }
}
