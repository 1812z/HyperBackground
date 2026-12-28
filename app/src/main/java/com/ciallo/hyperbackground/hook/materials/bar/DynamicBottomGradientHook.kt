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
import com.ciallo.hyperbackground.hook.targets.calendar.CalendarBottomBar
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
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
        if (HookRuntime.targetPackage == BackgroundContract.PACKAGE_CALENDAR) {
            CalendarBottomBar.install(module, loader)
            return
        }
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
                if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.PACKAGE) {
                    com.ciallo.hyperbackground.hook.targets.clock.ClockBottomGradient.install(nav, loader, ::onBackgroundChanged) { host ->
                        clear() || (gradient() && bars[host]?.showing() == true)
                    }
                }
                observe(runCatching { nav.getMethod("setGradientBackground", Boolean::class.javaPrimitiveType) }.getOrNull(),
                    "dynamic-bottom-gradient:navigator-background", ::onBackgroundChanged)
                VerifiedMethodCache.resolve("bottom-nav-gradient-writer-v1", nav, loader,
                    VerifiedMethodShape(nav, Void.TYPE, emptyArray()), { domain.isCurrent(epoch) },
                    { discoverNavigatorGradientWriter(nav, loader) }) { members ->
                        observe(members.method, "dynamic-bottom-gradient:navigator-refresh", ::onBackgroundChanged)
                    }
                observe(layout, "dynamic-bottom-gradient:navigator-layout") { refresh(it, true) }
            }
        }

        val type = runCatching { loader.loadClass(BAR) }.getOrNull()
        if (type != null) {
            val shape = VerifiedMethodShape(type, Void.TYPE, arrayOf(Canvas::class.java), Boolean::class.javaPrimitiveType)
            val layout = runCatching { type.getDeclaredMethod("onLayout", *layoutParameters) }.getOrNull()
            fun bind(splitPainter: VerifiedMembers) {
                if (layout == null) return
                val scrim = splitPainter.method
                val gate = splitPainter.field ?: return
                val inline = scrim.name == "onDraw"
                val splitIds = WeakHashMap<ViewGroup, Pair<Int, Boolean>>()
                fun isSplit(host: ViewGroup): Boolean {
                    if (!inline) return runCatching { gate.getBoolean(host) }.getOrDefault(false)
                    val id = host.id
                    splitIds[host]?.takeIf { it.first == id }?.let { return it.second }
                    // Verified newer MIUIX initializes its split owner from this resource.
                    val match = runCatching { host.resources.getResourceEntryName(id) == "split_action_bar" }
                        .getOrDefault(false)
                    splitIds[host] = id to match
                    return match
                }
                domain.hook(module, layout).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("dynamic-bottom-gradient:layout").intercept { chain ->
                        val result = chain.proceed()
                        if (domain.isCurrent(epoch)) (chain.thisObject as? ViewGroup)?.takeIf(::isSplit)?.let { refresh(it, false) }
                        result
                    }
                domain.hook(module, scrim).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("dynamic-bottom-gradient:scrim").intercept { chain ->
                        val host = chain.thisObject as? ViewGroup
                        if (host == null || !isSplit(host) ||
                            !BottomGradientPolicy.hideNative(clear(), gradient(), bars[host]?.showing() == true)
                        ) return@intercept chain.proceed()
                        if (!inline) return@intercept null
                        // Newer builds inline both top and bottom drawing into onDraw.
                        // Mute only the verified native split-mask flag, then restore it.
                        val original = gate.getBoolean(host)
                        try {
                            gate.setBoolean(host, false)
                            chain.proceed()
                        } finally {
                            gate.setBoolean(host, original)
                        }
                    }
                // A cache miss resolves on a worker; a live split host may have already
                // completed its initial layout. Refresh only the confirmed split owners.
                fun visit(view: View) {
                    if (view !is ViewGroup) return
                    if (type.isInstance(view) && isSplit(view)) {
                        view.requestLayout()
                        view.invalidate()
                    } else for (i in 0 until view.childCount) visit(view.getChildAt(i))
                }
                FrameworkLifecycleHooks.activeDecorViews().forEach(::visit)
            }
            if (layout != null) {
                VerifiedMethodCache.resolve("bottom-split-v3", type, loader,
                    shape, { domain.isCurrent(epoch) }, { discoverSplit(type, loader) }, ::bind, cacheMiss = true)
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
        if (HookRuntime.targetPackage == BackgroundContract.PACKAGE_CALENDAR) {
            CalendarBottomBar.clearForDisable()
            return
        }
        if (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.PACKAGE)
            com.ciallo.hyperbackground.hook.targets.clock.ClockBottomGradient.clear()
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

    // Legacy MIUIX paints the gradient directly using a two-stop gradient and
    // separately clears it. Its actual DEX member differs across package builds.
    private fun discoverNavigatorGradientWriter(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            val writer = owner.methods.singleOrNull { method ->
                method.returnTypeName == "void" && method.paramTypeNames.isEmpty() &&
                    method.invokes.any { it.className == "android.graphics.drawable.GradientDrawable" && it.name == "<init>" } &&
                    method.invokes.any { it.name == "setBackground" && it.paramTypeNames == listOf("android.graphics.drawable.Drawable") } &&
                    method.invokes.any { it.name == "setBackgroundColor" && it.paramTypeNames == listOf("int") }
            } ?: return null
            return VerifiedMembers(writer.getMethodInstance(loader))
        }
    }
    private fun discoverSplit(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val data = bridge.getClassData(type) ?: return null
            val onDraw = data.methods.singleOrNull { it.name == "onDraw" &&
                it.returnTypeName == "void" && it.paramTypeNames == listOf("android.graphics.Canvas") } ?: return null
            // New MIUIX inlines the split scrim into onDraw. Its public named mask setter
            // writes one boolean also read by onDraw; use that field, not the obfuscated split flag.
            // getTop may be invoked through ResponsiveActionMenuView rather than android.view.View.
            val setter = data.methods.singleOrNull {
                it.name == "setSplitActionBarMaskEnabled" && it.returnTypeName == "void" &&
                    it.paramTypeNames == listOf("boolean") && it.invokes.any { call -> call.name == "invalidate" }
            }
            val maskField = setter?.let { verifiedSetter ->
                verifiedSetter.usingFields.map { it.field }.filter { field ->
                    field.className == type.name && field.typeName == "boolean" &&
                        field.writers.any { it.descriptor == verifiedSetter.descriptor } &&
                        onDraw.usingFields.any { it.field.descriptor == field.descriptor }
                }.distinctBy { it.descriptor }.singleOrNull()
            }
            if (maskField != null && onDraw.invokes.any { it.className == "android.graphics.Canvas" && it.name == "drawRect" } &&
                onDraw.invokes.any { it.name == "getTop" && it.returnTypeName == "int" && it.paramTypeNames.isEmpty() } &&
                onDraw.invokes.any { it.className == "android.graphics.Canvas" && it.name == "drawPath" }
            ) {
                return VerifiedMembers(onDraw.getMethodInstance(loader), maskField.getFieldInstance(loader))
            }
            // Older versions expose a standalone scrim painter. Never skip onDraw itself:
            // it may also draw the ordinary action bar and unrelated native decoration.
            val painter = data.methods.filter { method ->
                method.name != "onDraw" && method.returnTypeName == "void" &&
                    method.paramTypeNames == listOf("android.graphics.Canvas") &&
                    method.invokes.any { it.className == "android.graphics.Canvas" && it.name == "drawRect" } &&
                    method.invokes.any { it.className == "android.view.View" && it.name == "getTop" }
            }.singleOrNull() ?: return null
            val splitField = onDraw.usingFields.map { it.field }
                .filter { it.className == type.name && it.typeName == "boolean" }
                .distinctBy { it.descriptor }.singleOrNull() ?: return null
            return VerifiedMembers(painter.getMethodInstance(loader), splitField.getFieldInstance(loader))
        }
    }
}
