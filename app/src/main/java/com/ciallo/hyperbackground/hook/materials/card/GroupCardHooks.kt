package com.ciallo.hyperbackground.hook.materials.card

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.TAG
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.module
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.palette
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicGroupMaterial
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

internal object GroupCardHooks {
    private var groupClipAvailable = false
    /** 分组路由是否在该进程成功接管（Miuix 分组工厂 hook 至少一个成功）。 */
    var routingAvailable: Boolean = false
        private set
    private val states = WeakHashMap<Any, State>()
    /**
     * 动态发现的分组装饰器类（来自 `RecyclerView.addItemDecoration`）。
     * 与字面名路径汇总去重，[installDynamicDecoration] 用它保证同一个类只挂一次。
     */
    private val decorationClasses = Collections.synchronizedSet(LinkedHashSet<Class<*>>())
    /** 已挂过 hook 的分组裁剪方法，避免两条路径重复挂载同一个方法。 */
    private val hookedClipMethods = Collections.synchronizedSet(HashSet<String>())
    /** 动态路径 hook id 的序号，保证同一进程内每次挂载都拿到唯一 id。 */
    private var dynamicHookSeq = 0

    private class Access(
        val drawable: Field,
        val paint: Field?,
        /** 原生 drawable 的工厂方法；结构发现路径可能找不到，因此可空。 */
        val factory: Method?,
        /** 装饰器自带 `Context` 字段时的兜底（绘制方法的 View 参数取不到 context 时用）。 */
        val contextField: Field? = null,
    ) {
        var failureLogged = false
        var frostFailureLogged = false
        var glassFailureLogged = false
    }

    private class State(val access: Access) {
        var context: WeakReference<Context>? = null
        var host: WeakReference<View>? = null
        var original: Drawable? = null
        var originalPaintColor: Int? = null
        var fill: ColorDrawable? = null
        var frost: DynamicFrostDrawable? = null
        var liquid: LiquidCardDrawable? = null
        var glass: DynamicSoftGlassDrawable? = null
        var replacement: Drawable? = null
        var applied = false
        var failed = false
    }

    fun clearForDisable() {
        val tracked = synchronized(states) {
            states.entries.map { it.key to it.value }.also { states.clear() }
        }
        tracked.forEach { (owner, state) ->
            runCatching {
                val access = state.access
                val current = access.drawable.get(owner)
                if (state.applied && current === state.replacement) {
                    access.drawable.set(owner, state.original)
                    state.originalPaintColor?.let { (access.paint?.get(owner) as? Paint)?.color = it }
                }
                state.host?.get()?.invalidate()
            }
            runCatching { state.liquid?.dispose() }
            runCatching { state.frost?.dispose() }
            runCatching { state.glass?.dispose() }
        }
        decorationClasses.clear()
        hookedClipMethods.clear()
        groupClipAvailable = false
        routingAvailable = false
        dynamicHookSeq = 0
    }

    fun refresh() {
        val tracked = synchronized(states) { states.entries.map { it.key to it.value } }
        for ((owner, state) in tracked) {
            val context = state.context?.get() ?: continue
            update(owner, state, context)
            state.host?.get()?.invalidate()
        }
    }

    /**
     * 动态路径用的分组绘制方法定位：**不看方法名**（R8 会改），只看签名——
     * 非抽象、非静态，首参是 `Canvas`、次参是某个 `View` 子类（即 `RecyclerView`），
     * 最后一个参数是该 RecyclerView 的 Adapter。MIUIX 有 (Canvas, RecyclerView,
     * State, Adapter) 和 (Canvas, RecyclerView, Adapter) 两种绘制入口；按 getAdapter()
     * 的返回类型识别 Adapter，而不是依赖被 R8 压缩的内部类名。
     *
     * 这个形状把同一层里的 `onDraw(Canvas)` / `dispatchDraw(Canvas)` 这类无关重载排除在外，
     * 同时不依赖 `calculateGroupRectAndDraw` 这种会被压缩掉的名字。
     */
    private fun installDrawHooksBySignature(type: Class<*>, access: Access, id: String) {
        val methods = generateSequence<Class<*>>(type) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .filter { method ->
                !Modifier.isAbstract(method.modifiers) &&
                    !Modifier.isStatic(method.modifiers) &&
                    (method.parameterCount == 3 || method.parameterCount == 4) &&
                    method.parameterTypes[0] == Canvas::class.java &&
                    View::class.java.isAssignableFrom(method.parameterTypes[1]) &&
                    method.parameterTypes[1].methods.any { getter ->
                        getter.name == "getAdapter" && getter.parameterCount == 0 &&
                            getter.returnType.isAssignableFrom(method.parameterTypes.last())
                    }
            }
            .distinctBy { it.parameterTypes.toList() }
            .toList()
        check(methods.isNotEmpty()) { "No group draw method on ${type.name}" }
        hookGroupDrawMethods(methods, type, access, id)
    }

    /**
     * 分组卡的每帧绘制入口。MIUIX 在 `Canvas.saveLayerAlpha` 里画分组卡，
     * 所以这里绕不开两件事：把宿主 View 交给材质（采背景要用它）、
     * 用 `beginFrame` / `endFrame` 框住这一帧的多张卡（模糊只做一次）。
     */
    private fun hookGroupDrawMethods(methods: List<Method>, type: Class<*>, access: Access, id: String) {
        for ((index, method) in methods.withIndex()) {
            val hostIndex = method.parameterTypes.indexOfFirst { View::class.java.isAssignableFrom(it) }
            method.isAccessible = true
            MaterialHookDomains.card.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:$id-draw-$index").intercept { chain ->
                    val owner = chain.thisObject
                    var liquid: LiquidCardDrawable? = null
                    var frost: DynamicFrostDrawable? = null
                    var glass: DynamicSoftGlassDrawable? = null
                    if (owner != null && type.isInstance(owner)) {
                        val state = state(owner, access)
                        val host = if (hostIndex >= 0) chain.getArg(hostIndex) as? View else null
                        if (host != null && state.host?.get() !== host) state.host = WeakReference(host)
                        val context = host?.context ?: state.context?.get() ?: ownerContext(owner, access)
                        if (context != null) update(owner, state, context)
                        liquid = state.liquid
                        liquid?.bindHost(host)
                        liquid?.bindDecoration(owner)
                        liquid?.beginFrame()
                        frost = state.frost
                        glass = state.glass
                        frost?.bindHost(host)
                        frost?.bindDecoration(owner)
                        glass?.bindHost(host)
                        glass?.bindDecoration(owner)
                        frost?.beginFrame()
                        glass?.beginFrame()
                    }
                    try { chain.proceed() } finally {
                        liquid?.endFrame()
                        frost?.endFrame()
                        glass?.endFrame()
                    }
                }
        }
    }

    private fun state(owner: Any, access: Access): State = synchronized(states) {
        states.getOrPut(owner) { State(access) }
    }

    private fun update(owner: Any, state: State, context: Context, nativeResolved: Boolean = false) {
        val access = state.access
        if (state.failed) return
        try {
            if (state.context?.get() !== context) state.context = WeakReference(context)
            val current = access.drawable.get(owner) as? Drawable
            val paint = access.paint?.get(owner) as? Paint
            if (nativeResolved || !state.applied || current !== state.replacement) {
                // Never save our own replacement as the system's original.
                if (current !== state.replacement || current == null) {
                    state.original = current
                    state.originalPaintColor = paint?.color
                }
            }
            val colors = palette.forContext(context)
            if (!colors.enabledFor(HookRuntime.targetPackage, ComponentKeys.GROUP_CARD) ||
                state.host?.get()?.let { com.ciallo.hyperbackground.hook.materials.dialog.SheetMaterialOwner.owns(it) ||
                    com.ciallo.hyperbackground.hook.materials.bar.FloatingNavMaterial.owns(it) }==true) {
                if (state.applied) {
                    state.applied = false
                    state.liquid?.dispose(); state.liquid = null
                    state.frost?.dispose()
                    state.frost = null
                    state.glass?.dispose()
                    state.glass = null
                    if (current === state.replacement) {
                        access.drawable.set(owner, state.original)
                        state.originalPaintColor?.let { paint?.color = it }
                        // Re-resolve the current theme instead of restoring hardcoded white/transparent.
                        // Our factory hook now observes enabled=false, so this does not recurse.
                        // 结构发现路径可能压根找不到工厂方法，那就只恢复我们自己保存的那一份。
                        access.factory?.let { factory ->
                            if (factory.parameterCount == 1) factory.invoke(owner, context)
                            else factory.invoke(owner)
                        }
                    }
                    state.replacement = null
                }
                return
            }
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            // 深色跟随浅色：开启后深色主题直接采用浅色侧的颜色/模糊/材质参数。
            val dark = night && !colors.darkFollowsLight
            // 柔光玻璃依赖 OS4 的 Bionics 材质 API 与系统开关（材质风格=柔光玻璃）；不可用时降级为磨砂。
            val useLiquid = colors.mode == CARD_BACKGROUND_LIQUID
            if (!useLiquid) { state.liquid?.dispose(); state.liquid = null }
            val useGlass = colors.mode == CARD_BACKGROUND_SOFT_GLASS
                && groupClipAvailable
                && DynamicSoftGlassDrawable.isBionicsActive(context)
            val useFrost = !useLiquid && !useGlass && colors.mode != CARD_BACKGROUND_COLOR && groupClipAvailable
            val glassy = useGlass || useFrost
            val color = if (useLiquid) android.graphics.Color.TRANSPARENT else if (glassy) {
                if (dark) colors.darkFrost else colors.lightFrost
            } else {
                if (dark) colors.dark else colors.light
            }
            val replacement: Drawable = when {
                useLiquid && state.host?.get() != null && groupClipAvailable -> {
                    val host = requireNotNull(state.host?.get())
                    val config = if (dark) colors.darkLiquidGlass else colors.lightLiquidGlass
                    state.frost?.dispose(); state.frost = null
                    state.glass?.dispose(); state.glass = null
                    val existing = state.liquid
                    if (existing != null && existing.params == config) existing.apply { cardCorners = colors.cardCorners } else {
                        existing?.dispose()
                        LiquidCardDrawable(host, config, 16f * context.resources.displayMetrics.density).also {
                            it.cardCorners = colors.cardCorners
                            it.bindDecoration(owner)
                            state.liquid = it
                        }
                    }
                }
                useGlass -> {
                    val glass = state.glass ?: DynamicSoftGlassDrawable(context) { error ->
                        if (!access.glassFailureLogged) {
                            access.glassFailureLogged = true
                            module.log(Log.WARN, TAG, "Native soft glass unavailable; retaining the selected tint", error)
                        }
                    }.also { state.glass = it }
                    glass.cardCorners = colors.cardCorners
                    glass.configure(
                        color,
                        if (dark) colors.darkGlass else colors.lightGlass,
                        context.resources.displayMetrics.density,
                    )
                    glass.bindHost(state.host?.get())
                    state.frost?.dispose()
                    state.frost = null
                    glass
                }
                useFrost -> {
                    val frost = state.frost ?: DynamicFrostDrawable(context) { error ->
                        if (!access.frostFailureLogged) {
                            access.frostFailureLogged = true
                            module.log(Log.WARN, TAG, "Native group blur unavailable; retaining the selected tint", error)
                        }
                    }.also { state.frost = it }
                    // An unavailable Bionics renderer keeps the chosen card geometry on frost.
                    frost.cardCorners = if (colors.mode == CARD_BACKGROUND_SOFT_GLASS) colors.cardCorners else com.ciallo.hyperbackground.appearance.CardCornerSettings()
                    frost.configure(
                        color,
                        if (dark) colors.darkBlur else colors.lightBlur,
                        context.resources.displayMetrics.density,
                    )
                    frost.bindHost(state.host?.get())
                    state.glass?.dispose()
                    state.glass = null
                    frost
                }
                else -> {
                    state.frost?.dispose()
                    state.frost = null
                    state.glass?.dispose()
                    state.glass = null
                    val fill = state.fill ?: ColorDrawable(color).also { state.fill = it }
                    if (fill.color != color) fill.color = color
                    fill
                }
            }
            state.replacement = replacement
            if (current !== replacement) access.drawable.set(owner, replacement)
            if (paint != null && paint.color != color) paint.color = color
            state.applied = true
        } catch (error: Throwable) {
            // Fail open for this instance, without repeated reflection failures during scrolling.
            state.failed = true
            runCatching {
                val current = access.drawable.get(owner)
                if (current === state.fill || current === state.frost || current === state.glass || current === state.liquid) access.drawable.set(owner, state.original)
                state.originalPaintColor?.let { color -> (access.paint?.get(owner) as? Paint)?.color = color }
            }
            state.frost?.dispose()
            state.frost = null
            state.glass?.dispose()
            state.glass = null
            state.liquid?.dispose(); state.liquid = null
            state.replacement = null
            state.applied = false
            if (!access.failureLogged) {
                access.failureLogged = true
                module.log(Log.WARN, TAG, "Cannot update group card fill; keeping the native background", error)
            }
        }
    }

    /**
     * 分组绘制的 Context 来源：绘制点的 View → 已记录 Context → 装饰器自带 Context 字段。
     * 动态路径没有 `this$0` 可用，用「类型为 Context 的字段」兜底。
     */
    private fun ownerContext(owner: Any, access: Access): Context? =
        access.contextField?.let { runCatching { it.get(owner) as? Context }.getOrNull() }

    // ---------------------------------------------------------------- 动态路由（结构发现）

    internal fun isGroupDecoration(type: Class<*>): Boolean = clipMethodOf(type) != null &&
        generateSequence<Class<*>>(type) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .any { method ->
                !Modifier.isAbstract(method.modifiers) && !Modifier.isStatic(method.modifiers) &&
                    (method.parameterCount == 3 || method.parameterCount == 4) &&
                    method.parameterTypes[0] == Canvas::class.java &&
                    View::class.java.isAssignableFrom(method.parameterTypes[1]) &&
                    method.parameterTypes[1].methods.any { getter ->
                        getter.name == "getAdapter" && getter.parameterCount == 0 &&
                            getter.returnType.isAssignableFrom(method.parameterTypes.last())
                    }
            }

    /**
     * 动态接管一个刚注册到 `RecyclerView` 的分组装饰器
     * （由 [DynamicCardMaterialHook] 在 `RecyclerView.addItemDecoration` 里发现后调用）。
     *
     * 不假定类名、字段名、方法名。第一关是 [clipMethodOf]：只有存在
     * `(Canvas, RectF, Path, Drawable)` 这个裁剪入口的类才可能是分组装饰器——
     * 普通分隔线没有这个签名，会在这一步被排除，不会误伤。
     */
    internal fun installDynamicDecoration(type: Class<*>): Boolean {
        // 不在这里判断 palette.enabledFor(...)：装饰器只在 RecyclerView 初始化时注册一次，
        // 若此刻材质是关的就跳过，用户之后打开开关就再也没有第二次机会。
        // 挂上 hook 的成本是零（[update] 在 enabled=false 时会恢复原生 drawable），
        // 所以一律安装，由绘制时的 update 决定要不要接管。
        synchronized(decorationClasses) { if (!decorationClasses.add(type)) return routingAvailable }
        val clip = clipMethodOf(type) ?: return false
        val access = runCatching { structuralAccess(type) }.getOrNull() ?: return false
        return runCatching {
            installDrawHooksBySignature(type, access, dynamicHookId())
            hookClipMethod(clip)
            groupClipAvailable = true
            routingAvailable = true
            true
        }.getOrElse { error ->
            module.log(Log.WARN, TAG, "Dynamic group decoration failed: ${type.name}", error)
            false
        }
    }

    /**
     * 结构发现：只知道「这是个分组装饰器」，其余全靠形状推断。
     *
     * - drawable 字段：优先取子类持有的分组卡面，避免选到基类的分隔线 Drawable；
     * - paint 字段：优先取裁剪基类持有的分组画笔，跳过子类的选中态遮罩画笔；
     * - 工厂方法：返回同一个 drawable 类型、参数 0 个或 1 个 `Context` 的那个
     *   （关材质或切主题时用它让系统重新解析原生 drawable）；
     * - contextField：类型为 `Context` 的字段，绘制方法取不到宿主 View 时的兜底。
     */
    private fun structuralAccess(type: Class<*>): Access? {
        val hierarchy = generateSequence<Class<*>>(type) { it.superclass }.toList()
        val fields = hierarchy.flatMap { it.declaredFields.toList() }
        val clipDrawableType = clipMethodOf(type)?.parameterTypes?.getOrNull(3)
        val drawableCandidates = fields.filter { Drawable::class.java.isAssignableFrom(it.type) }
        val drawableField =
            (drawableCandidates.firstOrNull { it.declaringClass == type && it.type == clipDrawableType }
                ?: drawableCandidates.firstOrNull { it.declaringClass == type && it.type == Drawable::class.java }
                ?: drawableCandidates.firstOrNull { it.declaringClass == type }
                ?: drawableCandidates.firstOrNull { it.type == clipDrawableType }
                ?: drawableCandidates.firstOrNull())
                ?.apply { isAccessible = true } ?: return null
        // MIUIX PreferenceFragment's decoration has a second Paint in the subclass for
        // checkable-row masks. The group fill for ColorDrawable is painted by the
        // clip/draw base class (drawCardRect), so taking the first Paint from the
        // subclass leaves the actual card at its original translucent color.
        val clipOwner = clipMethodOf(type)?.declaringClass
        val paintField = (clipOwner?.declaredFields?.firstOrNull {
            Paint::class.java.isAssignableFrom(it.type)
        } ?: fields.firstOrNull { Paint::class.java.isAssignableFrom(it.type) })
            ?.apply { isAccessible = true }
        val contextField = fields.firstOrNull { Context::class.java.isAssignableFrom(it.type) }
            ?.apply { isAccessible = true }
        val drawableType = drawableField.type
        val factory = hierarchy.asSequence()
            .flatMap { it.declaredMethods.asSequence() }
            .firstOrNull { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.parameterCount <= 1 &&
                    (method.parameterCount == 0 ||
                        Context::class.java.isAssignableFrom(method.parameterTypes[0])) &&
                    drawableType.isAssignableFrom(method.returnType)
            }
            ?.apply { isAccessible = true }
        return Access(drawableField, paintField, factory, contextField = contextField)
    }

    /**
     * 分组卡的裁剪入口：`void (Canvas, RectF, Path, Drawable)`。
     * 不依赖方法名或是否 static：短信把它放在基类的静态方法中。
     */
    private fun clipMethodOf(type: Class<*>): Method? =
        generateSequence<Class<*>>(type) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .firstOrNull { method ->
                method.returnType == Void.TYPE && method.parameterCount == 4 &&
                    method.parameterTypes[0] == Canvas::class.java &&
                    method.parameterTypes[1] == RectF::class.java &&
                    method.parameterTypes[2] == Path::class.java &&
                    Drawable::class.java.isAssignableFrom(method.parameterTypes[3])
            }
            ?.apply { isAccessible = true }

    /**
     * 挂上裁剪绕行。玻璃 / 磨砂必须走这条路：MIUIX 的 `saveLayerAlpha` 会把卡片与真实背景
     * 隔离成一层，材质拿不到背景就只能是死色。同一个方法只挂一次——动态发现会在多个
     * `RecyclerView` 上反复遇到同一个装饰器类。
     */
    private fun hookClipMethod(method: Method): Boolean {
        val key = "${method.declaringClass.name}#${method.name}#" +
            method.parameterTypes.joinToString { it.name }
        synchronized(hookedClipMethods) {
            if (key in hookedClipMethods) return true
            hookedClipMethods.add(key)
        }
        method.isAccessible = true
        MaterialHookDomains.card.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:clip-${dynamicHookId()}").intercept { chain ->
                val material = chain.getArg(3) as? DynamicGroupMaterial
                if (material == null) {
                    chain.proceed()
                } else {
                    // 只有我们的 drawable 需要绕开那一层，其余情况保持原生分组路径。
                    material.drawGroup(
                        chain.getArg(0) as Canvas,
                        chain.getArg(1) as RectF,
                        chain.getArg(2) as Path,
                    )
                    null
                }
            }
        return true
    }

    private fun dynamicHookId(): String = synchronized(decorationClasses) {
        "dyn${dynamicHookSeq++}"
    }
}
