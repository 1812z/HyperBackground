package com.ciallo.hyperbackground.hook.targets.calendar

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.bar.BottomBlurApi
import com.ciallo.hyperbackground.hook.materials.bar.BottomGradientLayer
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import org.luckypray.dexkit.DexKitBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Calendar ships a relocated/obfuscated MIUIX navigator; its first FrameLayout is the
 * floating backdrop, while the selected overlay and buttons are its descendants. */
internal object CalendarBottomBar {
    private const val TYPE = "com.android.calendar.homepage.CalendarBottomNavigator"
    private val domain get() = MaterialHookDomains.bottom
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val states = WeakHashMap<ViewGroup, State>()
    private class State {
        val gradient = BottomGradientLayer(true)
        var capsule = WeakReference<View>(null)
        var blurMode: Int? = null
        var viewMode: Int? = null
    }

    private var prefs: SharedPreferences? = null
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var pending: Runnable? = null
    private var refreshing = false
    private val blur by lazy { BottomBlurApi.resolve() }
    private data class Mode(val getter: Method, val setter: Method) {
        fun current(v: View): Int? = runCatching { getter.invoke(v) as? Int }.getOrNull()
        fun write(v: View, value: Int) = runCatching { setter.invoke(v, value) }.isSuccess
    }
    private fun mode(name: String): Mode? = runCatching {
        Mode(View::class.java.getMethod("get" + name), View::class.java.getMethod("set" + name, Int::class.javaPrimitiveType))
    }.getOrNull()
    private val backgroundMode by lazy { mode("MiBackgroundBlurMode") }
    private val viewMode by lazy { mode("MiViewBlurMode") }

    fun install(module: XposedModule, loader: ClassLoader) {
        val type = runCatching { loader.loadClass(TYPE) }.getOrNull() ?: return
        val owner = generateSequence<Class<*>>(type.superclass) { it.superclass }.firstOrNull { c ->
            c.name != FrameLayout::class.java.name &&
                runCatching {
                    c.getDeclaredMethod("setGradientBackground", Boolean::class.javaPrimitiveType)
                    c.getDeclaredMethod("onLayout", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                }.isSuccess
        } ?: return
        val token = domain.generation
        val settings = HookRuntime.preferences()
        prefs = settings
        fun observe(method: Method?) {
            if (method == null) return
            domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                val host = chain.thisObject as? ViewGroup
                if (domain.isCurrent(token) && host != null && type.isInstance(host)) refresh(host)
                result
            }
        }
        fun declared(name: String, vararg args: Class<*>?) = runCatching { owner.getDeclaredMethod(name, *args) }.getOrNull()
        val methods = listOf(
            declared("onLayout", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            declared("setGradientBackground", Boolean::class.javaPrimitiveType),
            declared("setGradientColor", Int::class.javaPrimitiveType),
            declared("setBackgroundColor", Int::class.javaPrimitiveType),
            declared("setEnableBlur", Boolean::class.javaPrimitiveType),
            declared("onWindowFocusChanged", Boolean::class.javaPrimitiveType)
        )
        methods.filterNotNull().distinct().forEach(::observe)
        // In the obfuscated base, the refresh routine invokes setBackgroundResource on the
        // capsule and a sibling painter constructs the native gradient. Match only the
        // unique no-arg void writer; do not depend on the current name or numeric suffix.
        runCatching {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val data = bridge.getClassData(owner) ?: return@use
                val writer = data.methods.filter { method ->
                    method.returnTypeName == "void" && method.paramTypeNames.isEmpty() &&
                        method.invokes.any { it.className == "android.graphics.drawable.GradientDrawable" && it.name == "<init>" } &&
                        method.invokes.any { it.name == "setBackground" } &&
                        method.invokes.any { it.name == "setBackgroundColor" }
                }.singleOrNull()
                observe(writer?.getMethodInstance(loader))
            }
        }
        val update = Runnable {
            if (!domain.isCurrent(token)) return@Runnable
            FrameworkLifecycleHooks.activeDecorViews().forEach { decor ->
                val id = decor.resources.getIdentifier("bottom_navigator", "id", BackgroundContract.PACKAGE_CALENDAR)
                val host = if (id != 0) decor.findViewById<View>(id) as? ViewGroup else null
                if (host != null && type.isInstance(host)) refresh(host)
            }
            states.keys.toList().forEach { if (it.isAttachedToWindow) refresh(it) }
        }
        pending = update
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == BackgroundContract.UI_BOTTOM_CLEAR_ENABLED ||
                key == BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED ||
                key == BackgroundContract.UI_BOTTOM_GRADIENT_OPACITY ||
                key == BackgroundContract.UI_BOTTOM_GRADIENT_STRENGTH) {
                main.removeCallbacks(update); main.post(update)
            }
        }.also(settings::registerOnSharedPreferenceChangeListener)
        main.post(update)
    }

    private fun refresh(host: ViewGroup) {
        val config = prefs ?: return
        if (refreshing || !host.isAttachedToWindow) return
        val resourceId = host.resources.getIdentifier("bottom_navigator", "id", BackgroundContract.PACKAGE_CALENDAR)
        if (resourceId == 0 || host.id != resourceId) return
        val capsule = host.getChildAt(0) as? FrameLayout
        if (capsule == null || capsule.childCount == 0 || capsule.parent !== host) return
        refreshing = true
        try {
            val state = states.getOrPut(host) { State().also { HookRuntime.log("[HyperBackground] Calendar navigator matched") } }
            val clear = config.getBoolean(BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, false)
            val gradient = !clear && config.getBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, false)
            if (state.capsule.get() !== capsule) {
                restoreCapsule(state)
                state.capsule = WeakReference(capsule)
            }
            val painted = runCatching {
                state.gradient.update(host, blur, gradient,
                    config.getInt(BackgroundContract.UI_BOTTOM_GRADIENT_STRENGTH, 10),
                    config.getInt(BackgroundContract.UI_BOTTOM_GRADIENT_OPACITY, 100))
            }.getOrDefault(false)
            // The capsule and the gradient are distinct surfaces; only the gradient is owned here.
            BottomGradientLayer.mask(host, clear || painted)
            // Bottom clear affects the host gradient only. The capsule is owned by the
            // independent floating-bar material preference, not erased here.
        } finally { refreshing = false }
    }

    private fun restoreModes(state: State, capsule: View) {
        state.blurMode?.let { if (backgroundMode?.current(capsule) == 0) backgroundMode?.write(capsule, it) }
        state.viewMode?.let { if (viewMode?.current(capsule) == 0) viewMode?.write(capsule, it) }
        state.blurMode = null; state.viewMode = null
    }

    private fun restoreCapsule(state: State) {
        state.capsule.get()?.let { restoreModes(state, it) }
    }

    fun clearForDisable() {
        listener?.let { prefs?.unregisterOnSharedPreferenceChangeListener(it) }
        listener = null; prefs = null
        pending?.let(main::removeCallbacks); pending = null
        states.entries.toList().forEach { (host, state) ->
            runCatching {
                state.gradient.remove(host)
                BottomGradientLayer.mask(host, false)
                restoreCapsule(state)
            }
        }
        states.clear()
    }
}
