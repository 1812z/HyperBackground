package com.ciallo.hyperbackground.hook.targets.health

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.util.Log
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import com.ciallo.hyperbackground.hook.materials.render.GlassNode
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Verified HealthCardGrid (RN Animated.View) only: direct half-grid wrappers under
 * the known scroll content, 16dp uniform corners, 220dp minimum height and 10dp gap.
 * Draw behind native children at the original background drawable's draw call.
 * No React background replacement, arbitrary child searches or theme mutation. */
internal object HealthRnCards {
    private const val RN = "com.facebook.react.views.view.ReactViewGroup"
    private val radius = WeakHashMap<View, Float>()
    private val customCorner = WeakHashMap<View, MutableMap<Int, Float>>()
    private val borders = WeakHashMap<View, MutableMap<Int, Float>>()
    private val nodes = WeakHashMap<View, GlassNode>()
    private val owned = linkedSetOf<View>()
    private val domain = MaterialHookDomain()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val rect = RectF()
    private val path = Path()
    private lateinit var backgroundType: Class<*>
    private lateinit var draw: Method
    private lateinit var getColor: (View) -> Int
    private var installed = false
    private var palette = DynamicMaterialPalette()
    private var content: ViewGroup? = null
    private var logged = false
    private var lastGridSummary: Pair<Int, Int>? = null

    private val updatePalette = Runnable {
        palette = DynamicMaterialPalette.read(HookRuntime.preferences())
        content?.invalidate()
        owned.forEach(View::invalidate)
        if (content?.let(::enabled) != true) clear()
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        main.removeCallbacks(updatePalette)
        main.post(updatePalette)
    }

    fun install(react: Class<*>, loader: ClassLoader, readColor: (View) -> Int, onReady: () -> Unit) {
        try {
            val uniform = react.getDeclaredMethod("setBorderRadius", Float::class.javaPrimitiveType)
            val corner = react.getDeclaredMethod("setBorderRadius", Float::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val border = react.getDeclaredMethod("setBorderWidth", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            hookMethod(uniform) {
                val v = thisObject as? View ?: return@hookMethod
                radius[v] = args[0] as? Float ?: return@hookMethod
            }
            hookMethod(corner) {
                val v = thisObject as? View ?: return@hookMethod
                val i = args[1] as? Int ?: return@hookMethod
                val r = args[0] as? Float ?: return@hookMethod
                customCorner.getOrPut(v) { mutableMapOf() }[i] = r
            }
            hookMethod(border) {
                val v = thisObject as? View ?: return@hookMethod
                val i = args[0] as? Int ?: return@hookMethod
                val width = args[1] as? Float ?: return@hookMethod
                borders.getOrPut(v) { mutableMapOf() }[i] = width
            }
        } catch (_: ReflectiveOperationException) { return }
        getColor = readColor
        palette = DynamicMaterialPalette.read(HookRuntime.preferences())
        HookRuntime.preferences().registerOnSharedPreferenceChangeListener(listener)
        // Keep public RN prop capture synchronous; the renderer may be resolved later.
        // The known version exposes one concrete Drawable subtype (not generic masks).
        val candidate = react.declaredFields.map { it.type }.distinct()
            .filter { it != Drawable::class.java && Drawable::class.java.isAssignableFrom(it) }
            .singleOrNull() ?: return
        val shape = VerifiedMethodShape(react, candidate, emptyArray(), candidate)
        fun activate(type: Class<*>) {
            if (installed) return
            val method = try { type.getDeclaredMethod("draw", Canvas::class.java) }
                catch (_: ReflectiveOperationException) { return }
            if (method.returnType != Void.TYPE) return
            backgroundType = type
            draw = method
            installed = true
            Log.i("HyperBackground", "MiFitness RN grid material adapter ready")
            onReady()
        }
        VerifiedMethodCache.resolve("health-rn-drawable-v1", react, loader, shape, { true }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val owner = bridge.getClassData(react) ?: return@use null
                // Data-flow signature: supported setBackgroundColor(int) calls a no-arg
                // instance getter returning the actual React background subtype.
                val color = owner.methods.singleOrNull {
                    it.name == "setBackgroundColor" && it.paramTypeNames == listOf("int") &&
                        it.returnTypeName == "void"
                } ?: return@use null
                val called = color.invokes.distinctBy { it.descriptor }.singleOrNull {
                    it.className == react.name && it.paramTypeNames.isEmpty() && it.returnTypeName == candidate.name
                } ?: return@use null
                val getter = owner.methods.singleOrNull { it.descriptor == called.descriptor } ?: return@use null
                val field = getter.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                    it.className == react.name && it.typeName == candidate.name
                } ?: return@use null
                VerifiedMembers(getter.getMethodInstance(loader), field.getFieldInstance(loader))
            }
        }) { verified ->
            activate(verified.method.returnType)
            verified.field?.let { HealthRnFillAccess.resolve(react, it, loader, onReady) }
            Log.i("HyperBackground", "MiFitness RN drawable DexKit semantic verified")
        }
        // Immediate known-version fallback: stable getter name + unique concrete field,
        // exact owner/signature and expected return type. Unknown versions wait for DexKit.
        val fallback = react.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == candidate
        }?.let { shape.resolve("getOrCreateReactViewBackground", it.name) }
        if (fallback != null) {
            activate(fallback.method.returnType)
            fallback.field?.let { HealthRnFillAccess.resolve(react, it, loader, onReady) }
        }
    }
    private fun enabled(v: View) = palette.forContext(v.context).let {
        it.enabledFor(HealthHomePolicy.PACKAGE, ComponentKeys.STANDALONE_CARD) &&
            it.mode == CARD_BACKGROUND_SOFT_GLASS
    }

    private fun shape(v: View, density: Float): Boolean {
        if (v.javaClass.name != RN || !v.isClickable || v.background?.javaClass !== backgroundType ||
            !HealthHomePolicy.isGridCardColor(getColor(v))) return false
        val expected = 16f * density
        val r = radius[v]
        val overrides = customCorner[v]?.values?.filter { it.isFinite() }.orEmpty()
        // Require the actual uniform 16dp radius and no differing corner overrides.
        if (r == null || !r.isFinite() || kotlin.math.abs(r - expected) > 1.5f) return false
        if (overrides.any { kotlin.math.abs(it - expected) > 1.5f }) return false
        return borders[v]?.values?.none { it.isFinite() && it > .1f } != false
    }

    fun reconcile(root: View?) {
        val parent = root as? ViewGroup
        if (!installed || parent == null || !parent.isShown || !enabled(parent) ||
            BionicsGlassMaterial.glassApi == null || !DynamicSoftGlassDrawable.isBionicsActive(parent.context)) {
            clear()
            return
        }
        content = parent
        val density = parent.resources.displayMetrics.density
        val cells = mutableListOf<Pair<View, View>>()
        // Runtime layout flattens HealthCardGrid to direct wrappers under the known content View.
        // Each verified wrapper contains exactly one native RN card View. Never descend into it.
        for (i in 0 until parent.childCount) {
            val wrapper = parent.getChildAt(i) as? ViewGroup ?: continue
            if (wrapper.javaClass.name != RN || wrapper.childCount != 1) continue
            val card = wrapper.getChildAt(0)
            if (!HealthHomePolicy.isGridCell(parent.width, density, wrapper.left, wrapper.width,
                    wrapper.height, card.width, card.height) || !shape(card, density)) continue
            cells += wrapper to card
        }
        // Require a genuine two-column row before styling any matching cell, including a final odd cell.
        val grid = cells.any { (a, _) -> cells.any { (b, _) ->
            a !== b && kotlin.math.abs(a.top - b.top) <= 2 && a.left != b.left
        } }
        val next = if (grid) cells.mapTo(linkedSetOf()) { it.second } else emptySet()
        val summary = cells.size to next.size
        if (summary != lastGridSummary) {
            lastGridSummary = summary
            Log.i("HyperBackground", "MiFitness RN grid matched=${summary.second} candidates=${summary.first}")
        }
        for (v in owned.toList()) if (v !in next) release(v)
        for (v in next) if (owned.add(v)) v.invalidate()
        if (owned.isEmpty()) {
            domain.disable {}
            return
        }
        if (domain.isActive) return
        runCatching {
            domain.enable {
                domain.hook(HookRuntime.module(), draw).intercept { chain ->
                    val drawable = chain.thisObject as? Drawable ?: return@intercept chain.proceed()
                    val v = drawable.callback as? View ?: return@intercept chain.proceed()
                    val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                    val wrapper = v.parent as? ViewGroup
                    if (v !in owned || wrapper?.parent !== content || drawable !== v.background ||
                        !v.isShown || !v.isAttachedToWindow || !enabled(v) ||
                        !shape(v, v.resources.displayMetrics.density) ||
                        drawable.alpha != 255 || drawable.colorFilter != null || !canvas.isHardwareAccelerated) {
                        return@intercept chain.proceed()
                    }
                    if (!drawGlass(v, drawable, canvas)) return@intercept chain.proceed()
                    // Verified card style has no stroke; native drawable only renders its fill.
                    // Leave its color, corner, interaction and all children untouched.
                    null
                }
            }
        }.onFailure { clear() }
    }

    private fun drawGlass(v: View, drawable: Drawable, canvas: Canvas): Boolean = runCatching {
        val api = BionicsGlassMaterial.glassApi ?: return false
        rect.set(drawable.bounds)
        if (rect.isEmpty) return false
        val density = v.resources.displayMetrics.density
        val r = 16f * density
        path.rewind()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        val colors = palette.forContext(v.context)
        val dark = !colors.darkFollowsLight &&
            v.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val config = if (dark) colors.darkGlass else colors.lightGlass
        val tint = DynamicSoftGlassDrawable.materialTintColor(if (dark) colors.darkFrost else colors.lightFrost, config)
        val node = nodes.getOrPut(v) { GlassNode(v.context, api) }
        node.draw(canvas, rect, path, config, density, tint, r, true, true)
        HyperLightSource.watch(v, config.syncHyperLight) { it.invalidate() }
        if (!logged) { logged = true; Log.i("HyperBackground", "MiFitness verified RN card grid glass drawn") }
        true
    }.getOrElse { release(v); false }

    private fun release(v: View) {
        owned.remove(v)
        nodes.remove(v)?.clear()
        HyperLightSource.watch(v, false)
        v.invalidate()
    }

    fun clear() {
        content = null
        lastGridSummary = null
        owned.toList().forEach(::release)
        domain.disable {}
    }
}