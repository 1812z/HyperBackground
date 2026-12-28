package com.ciallo.hyperbackground.hook.materials.bar

import android.content.SharedPreferences
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object DynamicBottomGradientHook {
    private const val BAR = "miuix.appcompat.internal.app.widget.ActionBarContainer"
    private const val NAVIGATOR = "miuix.bottomnavigation.BottomNavigator"
    private val domain get() = MaterialHookDomains.bottom
    private val main = Handler(Looper.getMainLooper())
    private val bars = WeakHashMap<ViewGroup, BottomGradientLayer>()
    private var subscription: Pair<SharedPreferences, SharedPreferences.OnSharedPreferenceChangeListener>? = null
    private var pending: Runnable? = null
    private val layoutParameters = arrayOf(
        Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
    )

    fun install(module: XposedModule, loader: ClassLoader) {
        if (!domain.isActive) return
        val epoch = domain.generation
        val prefs = HookRuntime.preferences()
        val api = BottomBlurApi.resolve()
        fun clear() = prefs.getBoolean(BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, false)
        fun gradient() = prefs.getBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, false) && !clear()
        fun suppress(layer: BottomGradientLayer) =
            BottomGradientPolicy.hideNative(clear(), gradient(), layer.showing())

        fun refresh(host: ViewGroup, navigator: Boolean) {
            if (!domain.isCurrent(epoch)) return
            val layer = bars.getOrPut(host) { BottomGradientLayer(navigator) }
            runCatching {
                layer.update(host, api, gradient(),
                    prefs.getInt(BackgroundContract.UI_BOTTOM_GRADIENT_STRENGTH, 10),
                    prefs.getInt(BackgroundContract.UI_BOTTOM_GRADIENT_OPACITY, 100),
                )
            }.onFailure { module.log(Log.WARN, "HyperBackgroundBars", "Bottom gradient unavailable", it) }
            if (navigator) BottomGradientLayer.mask(host, suppress(layer))
        }

        // Native host flags and latest requested gradient remain untouched. Only suppress its
        // drawable and draw our gradient behind its children; cold-start and hot-enable agree.
        val nav = runCatching { loader.loadClass(NAVIGATOR) }.getOrNull()
        if (nav != null && ViewGroup::class.java.isAssignableFrom(nav)) {
            val layout = runCatching { nav.getDeclaredMethod("onLayout", *layoutParameters) }.getOrNull()
            if (layout != null) {
                fun observe(method: Method?, id: String, after: (ViewGroup) -> Unit) {
                    if (method == null) return
                    domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE).setId(id).intercept { chain ->
                        val result = chain.proceed()
                        if (domain.isCurrent(epoch)) (chain.thisObject as? ViewGroup)?.let(after)
                        result
                    }
                }
                fun onBackgroundChanged(host: ViewGroup) {
                    val layer = bars.getOrPut(host) { BottomGradientLayer(true) }
                    BottomGradientLayer.mask(host, suppress(layer))
                }
                observe(runCatching { nav.getMethod("setGradientBackground", Boolean::class.javaPrimitiveType) }.getOrNull(),
                    "dynamic-bottom-gradient:navigator-background", ::onBackgroundChanged)
                observe(runCatching { nav.getDeclaredMethod("m25227T") }.getOrNull(),
                    "dynamic-bottom-gradient:navigator-refresh", ::onBackgroundChanged)
                observe(layout, "dynamic-bottom-gradient:navigator-layout") { refresh(it, true) }
            }
        }

        val type = runCatching { loader.loadClass(BAR) }.getOrNull()
        if (type != null) {
            val splitPainter = runCatching {
                type.getDeclaredField("mIsSplit").apply { isAccessible = true } to
                    type.getDeclaredMethod("drawSplitScrim", Canvas::class.java)
            }.getOrNull() ?: runCatching { discoverSplit(type, loader) }.getOrNull()
            val layout = runCatching { type.getDeclaredMethod("onLayout", *layoutParameters) }.getOrNull()
            if (splitPainter != null && layout != null) {
                val (split, scrim) = splitPainter
                fun isSplit(host: ViewGroup) = runCatching { split.getBoolean(host) }.getOrDefault(false)
                domain.hook(module, layout).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("dynamic-bottom-gradient:layout").intercept { chain ->
                        val result = chain.proceed()
                        if (domain.isCurrent(epoch)) (chain.thisObject as? ViewGroup)?.takeIf(::isSplit)?.let { refresh(it, false) }
                        result
                    }
                domain.hook(module, scrim).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("dynamic-bottom-gradient:scrim").intercept { chain ->
                        val host = chain.thisObject as? ViewGroup
                        if (host != null && isSplit(host) &&
                            BottomGradientPolicy.hideNative(clear(), gradient(), bars[host]?.showing() == true)
                        ) null else chain.proceed()
                    }
            }
        }
        // Domain reconciliation owns scope and on/off preferences. Only slider changes need an
        // extra refresh here. Keep a strong listener reference and unregister the exact instance.
        val update = Runnable {
            if (domain.isCurrent(epoch)) bars.keys.toList().forEach { it.requestLayout(); it.invalidate() }
        }
        pending = update
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (domain.isCurrent(epoch) && (key == null ||
                    key == BackgroundContract.UI_BOTTOM_GRADIENT_STRENGTH ||
                    key == BackgroundContract.UI_BOTTOM_GRADIENT_OPACITY ||
                    key == BackgroundContract.UI_BOTTOM_CLEAR_ENABLED ||
                    key == BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED)) {
                main.removeCallbacks(update)
                main.post(update)
            }
        }
        subscription = prefs to listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
        // Do not wait for the next activity recreation when a preference enabled an existing bar.
        if (nav != null || type != null) {
            fun visit(view: View) {
                if (view !is ViewGroup) return
                if (nav?.isInstance(view) == true || type?.isInstance(view) == true) {
                    view.requestLayout()
                    view.invalidate()
                }
                for (i in 0 until view.childCount) visit(view.getChildAt(i))
            }
            FrameworkLifecycleHooks.activeDecorViews().forEach(::visit)
        }
    }

    /** Called on main after invalidating this generation and before activating the next one. */
    internal fun clearForDisable() {
        subscription?.let { (prefs, listener) -> runCatching { prefs.unregisterOnSharedPreferenceChangeListener(listener) } }
        subscription = null
        pending?.let { main.removeCallbacks(it) }
        pending = null
        val live = bars.entries.map { it.key to it.value }
        bars.clear()
        live.forEach { (host, layer) ->
            runCatching { layer.remove(host) }
            if (layer.navigator) runCatching { BottomGradientLayer.mask(host, false) }
            host.requestLayout()
            host.invalidate()
        }
    }

    private fun discoverSplit(type: Class<*>, loader: ClassLoader): Pair<Field, Method>? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val data = bridge.getClassData(type) ?: return null
            val painter = data.methods.filter { method ->
                method.returnTypeName == "void" && method.paramTypeNames == listOf("android.graphics.Canvas") &&
                    method.invokes.any { it.className == "android.graphics.Canvas" && it.name == "drawRect" } &&
                    method.invokes.any { it.className == "android.view.View" && it.name == "getTop" }
            }.singleOrNull() ?: return null
            val onDraw = data.methods.singleOrNull { it.name == "onDraw" &&
                it.paramTypeNames == listOf("android.graphics.Canvas") } ?: return null
            val splitField = onDraw.usingFields.map { it.field }
                .filter { it.className == BAR && it.typeName == "boolean" }
                .distinctBy { it.descriptor }.singleOrNull() ?: return null
            return splitField.getFieldInstance(loader).apply { isAccessible = true } to
                painter.getMethodInstance(loader).apply { isAccessible = true }
        }
    }
}
