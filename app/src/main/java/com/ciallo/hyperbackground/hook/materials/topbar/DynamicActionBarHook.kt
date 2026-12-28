package com.ciallo.hyperbackground.hook.materials.topbar

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import android.util.Log
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.KEY_DARK_LIQUID
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_LIQUID
import com.ciallo.hyperbackground.hook.materials.render.ScopedLiquidSurfaces
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.KEY_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BACKGROUND_MODE
import com.ciallo.hyperbackground.appearance.KEY_CARD_DARK_FOLLOWS_LIGHT
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_TOP_BAR_BUTTON
import com.ciallo.hyperbackground.appearance.KEY_CUSTOM_CARD_ENABLED
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_DARK_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_DARK_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_BLUR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_CARD_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_FROST_COLOR
import com.ciallo.hyperbackground.appearance.KEY_LIGHT_SOFT_GLASS
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.min

/** MIUIX ActionBarContainer only. Its R8-obfuscated mask painter and animation field are resolved from dex. */
internal object DynamicActionBarHook {
    private val liquid = ScopedLiquidSurfaces(MaterialHookDomains.top)
    private const val TAG = "HyperBackgroundTopBar"
    private const val BAR = "miuix.appcompat.internal.app.widget.ActionBarContainer"

    // 顶栏按钮「浮动态」控制位。MIUIX 里它是 ActionBarView.mFloatingMode 的公开写入口：
    // 1 = 按钮常显胶囊底（原厂只在列表下拉、遮罩出现时才置 1），-1 = 交还给原厂自动判定。
    // 该方法是 MIUIX 公开 API，短信 / 设置两个 APK 都保留了名字，不需要 dex 反混淆。
    private const val FLOATING_ON = 1
    private val domain = MaterialHookDomains.top

    private val owned = Collections.synchronizedMap(WeakHashMap<ViewGroup, WeakReference<State>>())
    private data class State(val blur: View, var original: Drawable? = null, var cleared: Boolean = false,
                             val scroll: TopBarScroll = TopBarScroll(), var replacesMask: Boolean = false,
                             var lastRadius: Float = -1f, var lastHeight: Int = -1, var lastAlpha: Float = 0f)

    /** 每个 ActionBarContainer 的按钮浮动钉住状态；failed 后不再重试，避免每帧刷日志。 */
    private class FloatingPin { val native = NativeFloatingOverride(); var internalWrite = false; var failed = false }
    private val floatingPins = Collections.synchronizedMap(WeakHashMap<ViewGroup, FloatingPin>())
    private data class ButtonSurface(
        val original: Drawable, val replacement: Drawable, val signature: Int, val mode: Int,
        var materialApplied: Boolean = false,
    )
    private val buttons = Collections.synchronizedMap(WeakHashMap<View, ButtonSurface>())
    private val menuSurfaces = AnimatedMenuSurfaces { layer ->
        liquid.release(layer)
        buttons[layer]?.let { restoreButton(layer, it) }
    }
    private val nativeMaterialModes = setOf(CARD_BACKGROUND_SOFT_GLASS, CARD_BACKGROUND_FROST)
    private val bars = Collections.synchronizedMap(WeakHashMap<ViewGroup, Unit>())
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var palette = DynamicMaterialPalette()
    private val materialKeys = setOf(
        KEY_CUSTOM_CARD_ENABLED, KEY_COMPONENT_TOP_BAR_BUTTON, KEY_CARD_BACKGROUND_MODE, KEY_DARK_CARD_BACKGROUND_MODE,
        KEY_CARD_DARK_FOLLOWS_LIGHT, KEY_LIGHT_CARD_COLOR, KEY_DARK_CARD_COLOR,
        KEY_LIGHT_FROST_COLOR, KEY_DARK_FROST_COLOR, KEY_LIGHT_CARD_BLUR, KEY_DARK_CARD_BLUR,
        KEY_LIGHT_SOFT_GLASS, KEY_DARK_SOFT_GLASS, KEY_LIGHT_LIQUID, KEY_DARK_LIQUID, KEY_APP_SCOPE_DISABLED, KEY_APP_COMPONENT_DISABLED,
    )
    private var materialListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val callbacks = Any()
    private var installedGeneration: Long? = null
    private var floatingStateField: Field? = null

    private fun bindMaterialListener(prefs: SharedPreferences, token: Long, initialPalette: DynamicMaterialPalette?) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { source, key ->
            if (domain.isCurrent(token) && (key == null || key in materialKeys)) {
                postCurrent(token) {
                    palette = DynamicMaterialPalette.read(source)
                    synchronized(bars) { bars.keys.toList() }.forEach { bar ->
                        syncButtonBackground(bar)
                        syncButtons(bar)
                    }
                }
            }
        }
        materialListener = listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
        palette = initialPalette ?: DynamicMaterialPalette.read(prefs)
    }

    private fun postCurrent(token: Long, action: () -> Unit) {
        main.postAtTime({ if (domain.isCurrent(token)) action() }, callbacks, android.os.SystemClock.uptimeMillis())
    }

    private lateinit var module: XposedModule
    private var maskAlpha: Field? = null
    private var setType: Method? = null
    private var setMode: Method? = null
    private var setViewMode: Method? = null
    private var setGradient: Method? = null
    private var setPrimary: Method? = null
    private var getPrimary: Method? = null
    private var setButtonFloating: Method? = null
    private var scope: SharedPreferences? = null

    fun install(value: XposedModule, loader: ClassLoader, initialPalette: DynamicMaterialPalette? = null) {
        val type = runCatching { loader.loadClass(BAR) }.getOrNull() ?: return
        val token = domain.generation
        if (!domain.isCurrent(token) || installedGeneration == token) return
        installedGeneration = token
        module = value
        setType = View::class.java.getMethod("setMiBackgroundBlurType", Int::class.javaPrimitiveType)
        setMode = View::class.java.getMethod("setMiBackgroundBlurMode", Int::class.javaPrimitiveType)
        setViewMode = View::class.java.getMethod("setMiViewBlurMode", Int::class.javaPrimitiveType)
        setGradient = View::class.java.getMethod("setBackgroundGradientBlurParams", FloatArray::class.java, Int::class.javaPrimitiveType)
        getPrimary = type.getMethod("getPrimaryBackground")
        setPrimary = type.getMethod("setPrimaryBackground", Drawable::class.java)
        scope = HookRuntime.remotePreferences(SETTINGS_APPEARANCE_PREFERENCES)
        scope?.let { bindMaterialListener(it, token, initialPalette) }
        VerifiedMethodCache.resolve("top-button-state-v1", type, loader,
            VerifiedMethodShape(type, Void.TYPE, arrayOf(Int::class.javaPrimitiveType!!),
                Int::class.javaPrimitiveType), { domain.isCurrent(token) },
            { discoverButtonState(type, loader) }) { members ->
                floatingStateField = members.field
                setButtonFloating = members.method
                hookButtonFloating()
                attachExisting(type)
            }
        hookLifecycle(type)

        // Scan only the class we will hook. Both the painter and the alpha field are discovered
        // through framework calls; do not rely on JADX's R8-renamed method/field identifiers.
        VerifiedMethodCache.resolve(when (HookRuntime.targetPackage) {
            BackgroundContract.PACKAGE_SECURITY_CENTER -> "top-mask-security-v2"
            com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.PACKAGE -> "top-mask-phone-v2"
            else -> "top-mask-v1"
        }, type, loader,
            VerifiedMethodShape(type, Void.TYPE, arrayOf(Canvas::class.java), Float::class.javaPrimitiveType),
            { domain.isCurrent(token) }, { discoverMask(type, loader) }) { members ->
            maskAlpha = members.field
            installPainter(type, token, members.method)
            runCatching { hookScroll(type) }
            attachExisting(type)
        }
        if (maskAlpha == null) attachExisting(type) // existing button-only hosts, native mask until verified
    }

    private fun installPainter(type: Class<*>, token: Long, painter: Method) {

        val painterIsOnDraw = painter.name == "onDraw" && painter.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        type.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.let { method ->
            domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-topbar:draw").intercept { chain ->
                    val bar = chain.thisObject as? ViewGroup
                    // A hot-enabled domain can encounter a bar whose inflate/layout already ran.
                    // Attach outside drawing; never alter the child list in onDraw.
                    if (bar != null && !bars.containsKey(bar)) {
                        bars[bar] = Unit
                        postCurrent(token) { attachBar(bar) }
                    }
                    bar?.takeIf { owned.containsKey(it) }?.let(::update)
                    // Some MIUIX builds inline the mask painter into onDraw. Keep the rest of
                    // their drawing intact and suppress only the mask's animated alpha here.
                    if (painterIsOnDraw && bar != null && suppressNativeMask(bar)) {
                        val alpha = maskAlpha!!
                        val original = alpha.getFloat(bar)
                        try {
                            alpha.setFloat(bar, 0f)
                            chain.proceed()
                        } finally {
                            alpha.setFloat(bar, original)
                        }
                    } else {
                        chain.proceed()
                    }
                }
        }
        if (!painterIsOnDraw) {
            domain.hook(module, painter).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-topbar:mask").intercept { chain ->
                    val bar = chain.thisObject as? ViewGroup
                    if (bar != null && suppressNativeMask(bar)) null else chain.proceed()
                }
        }
    }

    private fun suppressNativeMask(bar: ViewGroup) = owned[bar]?.get()?.replacesMask == true

    // R8 renames the nested pre/post scroll callbacks. Match only unique signatures
    // on the verified MIUIX container so each bar tracks its own scrolling child.
    private fun hookScroll(type: Class<*>) {
        val i = Integer.TYPE
        val a = IntArray::class.java
        for (signature in listOf(arrayOf(View::class.java, i, i, a, i, a),
            arrayOf(View::class.java, i, i, i, i, i, a, a))) {
            val method = type.declaredMethods.singleOrNull {
                it.returnType == Void.TYPE && it.parameterTypes.contentEquals(signature)
            } ?: continue
            domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-topbar:scroll-" + signature.size).intercept { chain ->
                    val result = chain.proceed()
                    val bar = chain.thisObject as? ViewGroup
                    val target = chain.getArg(0) as? View
                    if (bar != null && target != null) owned[bar]?.get()?.let { state ->
                        state.scroll.bind(target)
                        state.scroll.observe(bar)
                        bar.invalidate()
                    }
                    result
                }
        }
    }

    private fun attachExisting(type: Class<*>) {
        fun visit(view: View) {
            if (view !is ViewGroup) return
            if (type.isInstance(view)) {
                attachBar(view)
                return
            }
            for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        FrameworkLifecycleHooks.activeDecorViews().forEach(::visit)
    }

    /**
     * 顶栏按钮背景常驻。原厂只有列表下拉、顶栏遮罩出现时才会把按钮切到浮动（胶囊材质底），
     * 这里把 ActionBarContainer 的按钮浮动状态钉死为 1：
     * - 拦截 `setActionButtonFloatingState(int)` 本身，应用后续任何一次写状态都被改写成 1；
     * - 钉住后原厂内部 `mActionButtonFloatingState != -1` 的分支会自动跳过自动判定，
     *   所以滚动状态变化不会再把它改回 0。
     */
    private fun hookButtonFloating() {
        val method = setButtonFloating
        if (method == null) {
            module.log(Log.WARN, TAG, "ActionButtonFloatingState unavailable; keeping native button state")
            return
        }
        domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-topbar:button-floating").intercept { chain ->
                val host = chain.thisObject as? ViewGroup
                val pin = host?.let(::pinFor)
                val requested = chain.getArg(0) as? Int
                val result = if (pin != null && requested != null && !pin.internalWrite && host != null && buttonBackgroundEnabled(host.context)) {
                    pin.native.rememberRequest(requested)
                    // 参数是 int，必须按 Array<Any?> 装箱传入，直接用 arrayOf(1) 会因数组不变型编译失败。
                    chain.proceed(arrayOf<Any?>(FLOATING_ON))
                } else {
                    if (pin != null && !pin.internalWrite) pin.native.restoreValue()
                    chain.proceed()
                }
                (chain.thisObject as? ViewGroup)?.let(::syncButtons)
                result
            }
    }

    private fun hookLifecycle(type: Class<*>) {
        type.getDeclaredMethod("onFinishInflate").apply { isAccessible = true }.let { method ->
            domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-topbar:inflate").intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? ViewGroup)?.let { bar ->
                        attachBar(bar)
                    }
                    result
                }
        }
        type.getDeclaredMethod("onLayout", Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).apply { isAccessible = true }
            .let { method ->
                domain.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("dynamic-topbar:layout").intercept { chain ->
                        val result = chain.proceed()
                        (chain.thisObject as? ViewGroup)?.let { bar ->
                            if (!bars.containsKey(bar)) {
                                bars[bar] = Unit
                                postCurrent(domain.generation) { attachBar(bar) }
                            }
                            owned[bar]?.get()?.blur?.layout(0, 0, bar.width, bar.height)
                            syncButtonBackground(bar)
                            syncButtons(bar)
                        }
                        result
                    }
            }
    }

    /**
     * 按当前开关把按钮浮动状态推到 [bar]。开关切换后下一帧布局即生效：开启 → 钉 1，
     * 关闭 → 交还 -1 让原厂重新接管（原厂会在下次展开/滚动事件里把按钮收回非浮动）。
     */
    private fun syncButtonBackground(bar: ViewGroup) {
        val method = setButtonFloating ?: return
        val pin = pinFor(bar)
        if (pin.failed || pin.internalWrite) return
        val wanted = buttonBackgroundEnabled(bar.context)
        val requested = if (wanted) {
            if (pin.native.hasOverride) return
            // On unknown OEM versions do not overwrite an unreadable native value. An actual
            // call to the native setter (hook above) still gives us a reliable restore point.
            val original = runCatching { floatingStateField?.getInt(bar) }.getOrNull() ?: return
            pin.native.rememberRequest(original)
            FLOATING_ON
        } else pin.native.restoreValue() ?: return
        try {
            pin.internalWrite = true
            method.invoke(bar, requested)
        } catch (error: Throwable) {
            pin.failed = true
            module.log(Log.WARN, TAG, "Button floating state unavailable on ${bar.javaClass.name}", error)
        } finally {
            pin.internalWrite = false
        }
    }

    private fun pinFor(bar: ViewGroup): FloatingPin = synchronized(floatingPins) {
        floatingPins.getOrPut(bar) { FloatingPin() }
    }

    private fun attachBar(bar: ViewGroup) {
        bars[bar] = Unit
        val split = runCatching {
            bar.resources.getResourceEntryName(bar.id) == "split_action_bar"
        }.getOrDefault(false)
        if (maskAlpha != null && !split) {
            ensure(bar)
            bar.invalidate()
        }
        syncButtonBackground(bar)
        syncButtons(bar)
    }

    internal fun clearForDisable() {
        materialListener?.let { listener -> runCatching { scope?.unregisterOnSharedPreferenceChangeListener(listener) } }
        materialListener = null
        main.removeCallbacksAndMessages(callbacks)
        menuSurfaces.clear()
        liquid.clear()
        val rebound = HashSet<ViewGroup>()
        synchronized(buttons) { buttons.map { it.key to it.value } }.forEach { (view, surface) ->
            if (surface.materialApplied && surface.mode in nativeMaterialModes) {
                generateSequence(view.parent) { it.parent }.filterIsInstance<ViewGroup>()
                    .firstOrNull { bars.containsKey(it) }?.let(rebound::add)
            }
            runCatching { restoreButton(view, surface) }
        }
        synchronized(floatingPins) { floatingPins.map { it.key to it.value } }.forEach { (bar, pin) ->
            pin.native.restoreValue()?.let { native ->
                rebound.remove(bar)
                runCatching { setButtonFloating?.invoke(bar, native) }
            }
        }
        rebound.forEach { bar ->
            // The vendor shader setters have no complete getters. Rebind through MIUIX with
            // its actual floating mode instead of inventing native shader parameters.
            runCatching { floatingStateField?.getInt(bar)?.let { setButtonFloating?.invoke(bar, it) } }
            bar.requestLayout()
            bar.invalidate()
        }
        synchronized(owned) { owned.mapNotNull { (bar, ref) -> ref.get()?.let { bar to it } } }.forEach { (bar, state) ->
            runCatching {
                if (state.cleared && getPrimary?.invoke(bar) == null) setPrimary?.invoke(bar, state.original)
            }
            state.scroll.dispose(bar)
            runCatching { hide(state) }
            if (state.blur.parent === bar) runCatching { bar.removeView(state.blur) }
            bar.invalidate()
        }
        bars.clear()
        buttons.clear()
        owned.clear()
        floatingPins.clear()
        maskAlpha = null
        floatingStateField = null
        scope = null
        palette = DynamicMaterialPalette()
        floatingStateField = null
        setButtonFloating = null
        installedGeneration = null
    }

    /**
     * MIUIX integer floating-state setter sends the derived Boolean to both menu
     * hosts. The stored Int it writes is the exact value needed for restoration.
     */
    private fun discoverButtonState(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            val setter = owner.methods.singleOrNull { method ->
                method.returnTypeName == "void" && method.paramTypeNames == listOf("int") &&
                    method.invokes.any { it.name == "getVisibility" && it.returnTypeName == "int" } &&
                    method.invokes.filter { it.name == "updateActionButtonFloatingState" &&
                        it.paramTypeNames == listOf("boolean") }.map { it.className }.distinct().size == 2
            } ?: return null
            val field = setter.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                it.className == type.name && it.typeName == "int" &&
                    it.writers.any { writer -> writer.descriptor == setter.descriptor }
            } ?: return null
            return VerifiedMembers(setter.getMethodInstance(loader), field.getFieldInstance(loader))
        }
    }
    private fun discoverMask(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val data = bridge.getClassData(type) ?: return null
            val painters = data.methods.filter { method ->
                method.returnTypeName == "void" && method.paramTypeNames == listOf("android.graphics.Canvas") &&
                    method.invokes.any { it.className == "android.graphics.Canvas" && it.name == "drawPath" } &&
                    (method.invokes.any { it.className == type.name && it.name == "getCollapsedHeight" } ||
                        // TeleService and SecurityCenter use getHeight + maskExtraHeight,
                        // not getCollapsedHeight. Do not match arbitrary Canvas painters.
                        (HookRuntime.targetPackage == com.ciallo.hyperbackground.hook.targets.phone.SimTileMaterials.PACKAGE ||
                            HookRuntime.targetPackage == BackgroundContract.PACKAGE_SECURITY_CENTER) &&
                        method.invokes.any { it.className == "android.graphics.LinearGradient" && it.name == "<init>" } &&
                        method.invokes.any { it.className == "android.graphics.Paint" && it.name == "setAlpha" } &&
                        method.invokes.any { it.className == "android.graphics.Path" && it.name == "addRect" })
            }
            if (painters.size != 1) return null
            val painter = painters.single()
            val fields = painter.usingFields.map { it.field }.filter { field ->
                field.className == type.name && field.typeName == "float" &&
                    field.writers.any { writer ->
                        writer.invokes.any {
                            it.className == "android.animation.ValueAnimator" && it.name == "getAnimatedValue"
                        }
                    }
            }.distinctBy { it.descriptor }
            if (fields.size != 1) return null
            return VerifiedMembers(painter.getMethodInstance(loader), fields.single().getFieldInstance(loader))
        }
    }

    /** 软件作用域：被用户排除的包不接管（与其它动态通道一致）。 */
    private fun scoped(): Boolean {
        val disabled = scope?.getStringSet(KEY_APP_SCOPE_DISABLED, emptySet())
        return HookRuntime.targetPackage !in (disabled ?: emptySet())
    }

    private fun enabled(): Boolean =
        scoped() && (HookRuntime.preferences().getBoolean(BackgroundContract.UI_TOP_CLEAR_ENABLED, false) ||
            HookRuntime.preferences().getBoolean(BackgroundContract.UI_TOP_BLUR_ENABLED, true) &&
            !bottomGradientEnabled())

    private fun bottomGradientEnabled(): Boolean =
        HookRuntime.preferences().getBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, false) &&
            !HookRuntime.preferences().getBoolean(BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, false)

    /** 顶栏按钮背景常驻只在顶栏按钮组件启用时生效（含软件作用域的整包/按组件开关）。 */
    private fun buttonBackgroundEnabled(context: android.content.Context): Boolean =
        palette.forContext(context).enabledFor(HookRuntime.targetPackage, ComponentKeys.TOP_BAR_BUTTON) &&
            HookRuntime.preferences()
                .getBoolean(BackgroundContract.UI_TOP_BUTTON_BACKGROUND_ENABLED, false)

    /** Only MIUIX's floating button surfaces inside this ActionBarContainer are replaced. */
    private fun syncButtons(bar: ViewGroup) {
        val config = palette.forContext(bar.context)
        val active = config.enabledFor(HookRuntime.targetPackage, ComponentKeys.TOP_BAR_BUTTON)
        fun visit(view: View) {
            if (view is android.widget.LinearLayout &&
                menuSurfaces.sync(view, active, config, module) { applyButton(it, config, true) }) return
            if (view !== bar && isTopBarButton(view)) {
                applyButton(view, config, active)
                return
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
        }
        visit(bar)
    }

    private fun isTopBarButton(view: View): Boolean {
        // MIUIX draws floating backgrounds on the icon ImageViews in the action bar's
        // HomeView / ActionBarView / ActionBarContextView, but not on unrelated nested icons.
        if (view !is android.widget.ImageView) return false
        // ActionBarViewFactory wraps the title's Up image in a FrameLayout with R.id.up;
        // FloatingEffectHelper is invoked on getChildAt(0), not the wrapper.
        val wrapper = view.parent as? android.widget.FrameLayout
        if (wrapper != null && wrapper.javaClass == android.widget.FrameLayout::class.java &&
            wrapper.childCount == 1 && wrapper.getChildAt(0) === view &&
            runCatching { wrapper.resources.getResourceEntryName(wrapper.id) == "up" }.getOrDefault(false) &&
            wrapper.parent?.javaClass?.name == "miuix.appcompat.internal.app.widget.ActionBarView") return true
        return (view.parent as? View)?.javaClass?.name in setOf(
            "miuix.appcompat.internal.app.widget.ActionBarView\$HomeView",
            "miuix.appcompat.internal.app.widget.ActionBarView",
            "miuix.appcompat.internal.app.widget.ActionBarContextView",
        )
    }

    private fun applyButton(view: View, config: DynamicMaterialPalette, active: Boolean) {
        val previous = buttons[view]
        if (active && config.mode == CARD_BACKGROUND_LIQUID) {
            previous?.let { restoreButton(view, it) }
            liquid.apply(view, config, allowHostOverlay = menuSurfaces.isOwnedLayer(view) || isTopBarButton(view))
            return
        }
        liquid.release(view)
        val current = view.background
        if (!active || current == null) {
            if (previous != null) restoreButton(view, previous)
            return
        }
        val signature = 31 * config.hashCode() +
            (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        if (previous != null && current === previous.replacement && previous.signature == signature) {
            if (!previous.materialApplied && view.isAttachedToWindow) {
                previous.materialApplied = applyButtonMaterial(view, config)
            }
            return
        }
        if (previous != null) restoreButton(view, previous)
        val original = if (current === previous?.replacement) previous.original else current
        val dark = !config.darkFollowsLight && view.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val tint = when (config.mode) {
            CARD_BACKGROUND_FROST, CARD_BACKGROUND_SOFT_GLASS ->
                if (dark) config.darkFrost else config.lightFrost
            else -> if (dark) config.dark else config.light
        }
        val replacement = runCatching {
            if (original.javaClass.name == "miuix.appcompat.internal.graphics.drawable.RoundStateDrawable") {
                val radius = original.javaClass.getMethod("getCornerRadius").invoke(original) as Float
                original.javaClass.getConstructor(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType).newInstance(tint, dark, radius) as Drawable
            } else original.constantState?.newDrawable(view.resources, view.context.theme)?.mutate()
        }.getOrNull() ?: return
        val prepared = runCatching { if (config.mode == CARD_BACKGROUND_SOFT_GLASS) {
            // The shader owns both refraction and transparency; keep the native rounded outline.
            if (replacement.javaClass.name == "miuix.smooth.SmoothContainerDrawable2") {
                replacement.javaClass.getMethod("setChildDrawable", Drawable::class.java)
                    .invoke(replacement, android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            } else if (replacement.javaClass.name == "miuix.appcompat.internal.graphics.drawable.RoundStateDrawable") {
                replacement.javaClass.getMethod("setColor", Int::class.javaPrimitiveType)
                    .invoke(replacement, Color.TRANSPARENT)
            } else replacement.setColorFilter(Color.TRANSPARENT, PorterDuff.Mode.SRC_IN)
        } else if (replacement.javaClass.name == "miuix.appcompat.internal.graphics.drawable.RoundStateDrawable") {
            replacement.javaClass.getMethod("setColor", Int::class.javaPrimitiveType).invoke(replacement, tint)
        } else replacement.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        }.isSuccess
        if (!prepared) return
        view.background = replacement
        val surface = ButtonSurface(original, replacement, signature, config.mode)
        buttons[view] = surface
        surface.materialApplied = applyButtonMaterial(view, config)
    }

    private fun applyButtonMaterial(view: View, config: DynamicMaterialPalette): Boolean {
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return false
        val dark = !config.darkFollowsLight && view.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val density = view.resources.displayMetrics.density
        return when (config.mode) {
            CARD_BACKGROUND_SOFT_GLASS -> DynamicSoftGlassDrawable.applyToView(
                view, if (dark) config.darkFrost else config.lightFrost,
                if (dark) config.darkGlass else config.lightGlass, density,
            )
            CARD_BACKGROUND_FROST -> DynamicFrostDrawable.applyToView(
                view, if (dark) config.darkBlur else config.lightBlur, density,
            )
            else -> true
        }
    }

    private fun restoreButton(view: View, surface: ButtonSurface) {
        when (surface.mode) {
            CARD_BACKGROUND_SOFT_GLASS -> DynamicSoftGlassDrawable.clearFromView(view)
            CARD_BACKGROUND_FROST -> DynamicFrostDrawable.clearFromView(view)
        }
        if (view.background === surface.replacement) view.background = surface.original
        buttons.remove(view)
    }

    private fun ensure(bar: ViewGroup): State {
        owned[bar]?.get()?.let { return it }
        val child = View(bar.context).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.INVISIBLE
        }
        // MIUIX split bars measure their height from the tallest child. Never attach
        // this overlay to a known split bar; on builds without mIsSplit, use a
        // zero-size measured child and size it to the real bar in onLayout instead.
        val size = 0
        bar.addView(child, 0, ViewGroup.LayoutParams(size, size))
        return State(child).also {
            // Only our private child retains this state. A map value retaining its parent via
            // the child would keep every destroyed activity alive until the feature was disabled.
            child.tag = it
            owned[bar] = WeakReference(it)
        }
    }

    private fun update(bar: ViewGroup) {
        val state = ensure(bar)
        state.replacesMask = false
        val sheets = com.ciallo.hyperbackground.hook.materials.dialog.SheetMaterialOwner
        val sheet = sheets.owns(bar)
        val active = if (sheet) sheets.owns(bar, requireApplied = true) else enabled()
        if (!active) {
            if (state.cleared) {
                if (getPrimary?.invoke(bar) == null) setPrimary?.invoke(bar, state.original)
                state.cleared = false
                state.original = null
            }
            hide(state)
            return
        }
        val clear = !sheet && HookRuntime.preferences().getBoolean(BackgroundContract.UI_TOP_CLEAR_ENABLED, false)
        // Do not remove the native fill unless its mask painter has been identified too.
        if (maskAlpha == null) return
        val native = getPrimary?.invoke(bar) as? Drawable
        if (!state.cleared || native != null) {
            // Respect a new non-null background installed by the host while the bar is owned.
            state.original = native
            state.cleared = true
        }
        if (native != null) setPrimary?.invoke(bar, null)

        val strength = HookRuntime.preferences().getInt(BackgroundContract.UI_TOP_BLUR_STRENGTH, 10).coerceIn(0, 100)
        val opacity = HookRuntime.preferences().getInt(BackgroundContract.UI_TOP_BLUR_OPACITY, 100).coerceIn(0, 100)
        val fraction = state.scroll.fraction(bar) ?: (maskAlpha?.getFloat(bar) ?: 0f).coerceIn(0f, 1f)
        val radius = if (clear) 0f else min(strength * bar.resources.displayMetrics.density, bar.height * .5f)
        val alpha = if (clear) 0f else fraction * opacity / 100f
        state.replacesMask = true
        if (radius <= 0f || bar.height <= 0) {
            hide(state)
            return
        }
        if (alpha <= 0f) {
            // Scrolling frequently drives the mask alpha through zero. Tearing down
            // the gradient render node at that boundary can race the bottom gradient
            // on RenderThread; keep its blur configuration and only fade it out.
            if (state.lastAlpha != 0f) {
                state.blur.alpha = 0f
                state.lastAlpha = 0f
            }
            return
        }
        if (state.lastRadius != radius || state.lastHeight != bar.height) {
            setMode?.invoke(state.blur, 1)
            setViewMode?.invoke(state.blur, 1)
            setType?.invoke(state.blur, 2)
            setGradient?.invoke(state.blur, floatArrayOf(0f, 0f, radius, 0f, bar.height.toFloat(), 0f), 1)
            state.lastRadius = radius
            state.lastHeight = bar.height
        }
        if (state.lastAlpha != alpha) {
            state.blur.alpha = alpha
            state.lastAlpha = alpha
        }
        if (state.blur.visibility != View.VISIBLE) state.blur.visibility = View.VISIBLE
    }

    private fun hide(state: State) {
        if (state.lastRadius >= 0f) {
            setType?.invoke(state.blur, 0)
            setViewMode?.invoke(state.blur, 0)
            setMode?.invoke(state.blur, 0)
            state.lastRadius = -1f
            state.lastHeight = -1
        }
        state.lastAlpha = 0f
        if (state.blur.visibility != View.INVISIBLE) state.blur.visibility = View.INVISIBLE
    }
}
