package com.ciallo.hyperbackground.hook.materials.topbar

import android.content.res.Configuration
import android.util.Log
import android.view.View
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.materials.render.glassRadii
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** A native floating glass button already owns a glass RenderNode. Adding a second glass
 * child multiplies its opacity. Adapt the existing MIUIX writes instead, preserving the
 * helper's permission checks, native fade and material clear. */
internal class NativeMenuGlass(private val domain: MaterialHookDomain = MaterialHookDomains.top) {
    private data class Api(val permission: Method, val glass: Method, val radius: Method)
    private data class Lease(
        val api: Api,
        var palette: DynamicMaterialPalette,
        var original: FloatArray?,
        var originalRadius: IntArray?,
        var writing: Boolean = false,
    )
    private val apis = HashMap<ClassLoader, Api?>()
    private val leases = WeakHashMap<View, Lease>()
    private val observed = HashSet<Method>()

    fun sync(view: View, palette: DynamicMaterialPalette, active: Boolean, animatorTag: Int,
             module: XposedModule, role: Any = view, liquidReady: Boolean = false): Boolean {
        val old = leases[view]
        if (!active || (palette.mode != CARD_BACKGROUND_SOFT_GLASS && !(palette.mode == CARD_BACKGROUND_LIQUID && liquidReady)) ||
            !BionicsGlassMaterial.isBionicsActive(view.context)) {
            if (old != null) release(view)
            return false
        }
        if (old != null) {
            if (old.palette != palette) {
                old.palette = palette
                refresh(view, old)
                watch(view, old)
            }
            return true
        }
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated || view.background == null) return false
        val api = resolve(view.javaClass.classLoader ?: return false, module) ?: return false
        // Native capability and actual floating/material flags must all agree.
        val token = runCatching { role.javaClass.getMethod("getGlassShaderParams").apply { isAccessible = true }.invoke(role) as? FloatArray }
            .getOrNull()?.takeIf { it.size == 42 && it[18] > 0f } ?: return false
        val radius = runCatching { role.javaClass.getMethod("getGlassBlurRadius").apply { isAccessible = true }.invoke(role) as? IntArray }
            .getOrNull()?.takeIf { it.size == 2 } ?: return false
        val permitted = runCatching {
            api.permission.invoke(null, view, view.context.packageName, 8) == true
        }.getOrDefault(false)
        if (!permitted) return true // native permission denial: never add a second surface
        val initial = token.copyOf()
        val running = if (animatorTag == 0) null else (view.getTag(animatorTag) as? android.animation.ValueAnimator)?.takeIf { it.isStarted }
        (running?.animatedValue as? Float)?.let { initial[18] *= it.coerceIn(0f,1f) }
        val lease = Lease(api, palette, initial, radius.copyOf())
        leases[view] = lease
        if (!refresh(view, lease)) {
            release(view)
            return true // native helper rejected the write; keep its own material
        }
        watch(view, lease)
        module.log(Log.DEBUG, "HyperBackgroundCards", "Native menu button glass: single owner ${view.javaClass.name}")
        return true
    }

    private fun resolve(loader: ClassLoader, module: XposedModule): Api? {
        if (apis.containsKey(loader)) return apis[loader]
        return runCatching {
            val utils = Class.forName("miuix.core.util.MiuiBlurUtils", false, loader)
            val materials = Class.forName("miuix.core.util.HyperMaterialUtils", false, loader)
            val permission = materials.getMethod("hasMaterialPermission", View::class.java, String::class.java, Int::class.javaPrimitiveType)
            val glass = utils.getMethod("setGlass", View::class.java, FloatArray::class.java)
            val radius = utils.getMethod("setMiGlassBlurRadius", View::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val api = Api(permission, glass, radius)
            if (listOf(permission, glass, radius).any { !Modifier.isStatic(it.modifiers) ||
                    it.returnType != Boolean::class.javaPrimitiveType }) return@runCatching null
            if (observed.add(glass)) domain.hook(module, glass)
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val view = chain.getArg(0) as? View ?: return@intercept chain.proceed()
                    val lease = leases[view] ?: return@intercept chain.proceed()
                    if (lease.writing) return@intercept chain.proceed()
                    val native = chain.getArg(1) as? FloatArray
                    // Null/empty tokens clear native glass, most importantly during menu transfer.
                    lease.original = native?.copyOf()
                    if (native == null || native.size != 42) return@intercept chain.proceed()
                    val replacement = shader(view, lease, native)
                    var result: Any? = null
                    HyperLightSource.submit(view, HyperLightSource.current(config(view,lease)) != null) {
                        result = chain.proceed(arrayOf<Any?>(view, replacement))
                    }
                    result
                }
            if (observed.add(radius)) domain.hook(module, radius)
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val view = chain.getArg(0) as? View ?: return@intercept chain.proceed()
                    val lease = leases[view] ?: return@intercept chain.proceed()
                    if (lease.writing) return@intercept chain.proceed()
                    val small = chain.getArg(1) as? Int ?: return@intercept chain.proceed()
                    val large = chain.getArg(2) as? Int ?: return@intercept chain.proceed()
                    lease.originalRadius = intArrayOf(small, large)
                    if (small <= 0 && large <= 0) return@intercept chain.proceed()
                    val r = radii(view, lease)
                    var result: Any? = null
                    HyperLightSource.submit(view, HyperLightSource.current(config(view,lease)) != null) {
                        result = chain.proceed(arrayOf<Any?>(view, r[0], r[1]))
                    }
                    result
                }
            api
        }.getOrNull().also { apis[loader] = it }
    }

    private fun dark(v: View, l: Lease) = !l.palette.darkFollowsLight &&
        v.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun config(v: View, l: Lease) = if (dark(v,l)) l.palette.darkGlass else l.palette.lightGlass

    private fun shader(v: View, l: Lease, native: FloatArray): FloatArray {
        // The approved liquid lens paints this exact surface; native glass must not paint beneath it.
        if (l.palette.mode == CARD_BACKGROUND_LIQUID) return FloatArray(0)
        val cfg = config(v,l)
        return BionicsGlassMaterial.tintedParams(BionicsGlassMaterial.baseParams(),cfg,
            if (dark(v,l)) l.palette.darkFrost else l.palette.lightFrost,HyperLightSource.current(cfg)).apply {
            // File Manager's FloatingEffectHelper animates ONLY shader channel 18,
            // multiplying its baseline 1.0 by native in/out progress.
            this[18] = MenuMotionPolicy.glassOpacity(this[18],native[18])
        }
    }

    private fun radii(v: View,l: Lease): IntArray {
        if (l.palette.mode == CARD_BACKGROUND_LIQUID) return intArrayOf(0,0)
        val cfg=config(v,l)
        val r=glassRadii(cfg,v.resources.displayMetrics.density,HyperLightSource.current(cfg))
        return intArrayOf(r.small,r.large)
    }

    private fun refresh(v: View,l: Lease): Boolean {
        if (v.background == null) return true
        val native=l.original?.takeIf { it.size == 42 } ?: return true
        val originalRadius=l.originalRadius ?: return true
        if (originalRadius.all { it == 0 }) return true
        val r=radii(v,l)
        return runCatching {
            l.writing=true
            var accepted=false
            HyperLightSource.submit(v, HyperLightSource.current(config(v,l)) != null) {
                val radiusOk=l.api.radius.invoke(null,v,r[0],r[1])==true
                val glassOk=l.api.glass.invoke(null,v,shader(v,l,native))==true
                accepted=radiusOk && glassOk
            }
            accepted
        }.getOrDefault(false).also { l.writing=false }
    }

    private fun watch(v: View,l: Lease) {
        HyperLightSource.watch(v,l.palette.mode == CARD_BACKGROUND_SOFT_GLASS && config(v,l).syncHyperLight) { changed ->
            leases[changed]?.let { refresh(changed,it) }
        }
    }

    fun release(v: View) {
        val l=leases.remove(v) ?: return
        HyperLightSource.watch(v,false)
        if (v.background == null) return
        l.originalRadius?.let { r -> runCatching { l.api.radius.invoke(null,v,r[0],r[1]) } }
        l.original?.let { token -> runCatching { l.api.glass.invoke(null,v,token) } }
    }

    fun clear() {
        leases.keys.toList().forEach(::release)
        apis.clear()
        observed.clear()
    }
}
