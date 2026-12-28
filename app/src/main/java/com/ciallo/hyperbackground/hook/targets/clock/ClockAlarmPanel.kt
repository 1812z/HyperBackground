package com.ciallo.hyperbackground.hook.targets.clock

import android.graphics.Canvas
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.dialog.SheetSurface
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Method
import java.util.WeakHashMap

/** The decor-attached quick editor morphs its holder independently of the full-window dim.
 * The holder owns one material lease, including the closing animation. */
internal object ClockAlarmPanel {
    const val PACKAGE = "com.android.deskclock"
    private const val TYPE = "miuix.smooth.SmoothFrameLayout2"
    private val panels = WeakHashMap<View, Watch>()
    private var radius: Method? = null
    private var blur: Method? = null
    private var scale: Method? = null
    private var clearBlur: Method? = null
    private var restoring = false

    fun owns(v: View): Boolean {
        if (v.context.packageName != PACKAGE || v.javaClass.name != TYPE || v.id == View.NO_ID) return false
        fun id(name:String) = v.resources.getIdentifier(name, "id", PACKAGE)
        if (v.id != id("dialog_holder")) return false
        val root = v.parent as? ViewGroup ?: return false
        val mask = root.findViewById<View>(id("background_dialog"))
        return mask?.parent === root && listOf("alarm_time_ghost_root", "time_picker", "alarm_button_group").all {
            val i=id(it); i!=0 && v.findViewById<View>(i)!=null
        }
    }

    fun install(loader: ClassLoader) {
        val type = runCatching { loader.loadClass(TYPE) }.getOrNull() ?: return
        if (!ViewGroup::class.java.isAssignableFrom(type)) return
        radius = runCatching { type.getMethod("getCornerRadius").takeIf { it.returnType == Float::class.javaPrimitiveType } }.getOrNull() ?: return
        val integer = Integer.TYPE
        val size = runCatching { type.getDeclaredMethod("onSizeChanged", integer, integer, integer, integer) }.getOrNull() ?: return
        val domain = MaterialHookDomains.card
        val token = domain.generation
        domain.hook(HookRuntime.module(), size).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("clock:alarm-panel-layout").intercept { chain ->
                val result = chain.proceed()
                val host = chain.thisObject as? ViewGroup
                if (domain.isCurrent(token) && host != null) match(host)?.apply(host)
                result
            }
        val corner = runCatching { type.getDeclaredMethod("setCornerRadius",Float::class.javaPrimitiveType) }.getOrNull()
        if (corner != null) domain.hook(HookRuntime.module(),corner).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("clock:alarm-panel-corner").intercept { chain ->
                val result=chain.proceed()
                val host=chain.thisObject as? View
                if (host!=null && domain.isCurrent(token)) panels[host]?.apply(host)
                result
            }
        val draw=runCatching { type.getDeclaredMethod("draw",Canvas::class.java) }.getOrNull()
        if (draw!=null) domain.hook(HookRuntime.module(),draw).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("clock:alarm-panel-first-frame").intercept {chain ->
                val host=chain.thisObject as? ViewGroup
                if(host!=null && domain.isCurrent(token)) match(host)?.apply(host)
                chain.proceed()
            }

        // 18.33 AlarmEditDialogView.onShowUpdate/onHideUpdate animate an independent
        // full-overlay 40/30dp native blur; prevent it from competing with the holder's glass.
        // The real dim View, touch/back handling and OEM animation are left alone.
        val utils=runCatching { loader.loadClass("miuix.core.util.MiuiBlurUtils") }.getOrNull()
        fun finder(name:String,arg:Class<*>) = runCatching {
            utils?.getDeclaredMethod(name,View::class.java,arg)?.takeIf {
                it.returnType==Boolean::class.javaPrimitiveType && java.lang.reflect.Modifier.isStatic(it.modifiers)
            }
        }.getOrNull()
        blur=finder("setBackgroundBlur",integer)
        scale=finder("setBackgroundBlurScaleRatio",Float::class.javaPrimitiveType!!)
        clearBlur=runCatching { utils?.getMethod("clearBackgroundBlur",View::class.java) }.getOrNull()
        listOfNotNull(blur,scale).forEach { method ->
            domain.hook(HookRuntime.module(), method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("clock:alarm-backdrop:"+method.name).intercept {chain ->
                    val root=chain.getArg(0) as? View
                    val watch=if(root!=null && !restoring && domain.isCurrent(token))
                        panels.entries.firstOrNull { (v,w) -> v.parent===root && w.applied(v) }?.value else null
                    // Only suppress the optional visual blur and scale on a verified live
                    // editor root with a successfully installed material, not other calls.
                    if (watch!=null && root!=null && clearBlur!=null) {
                        if(watch.defer(root,method,chain.getArg(1))) true else chain.proceed()
                    } else chain.proceed()
                }
        }
        com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks.activeDecorViews().forEach { root ->
            val id = root.resources.getIdentifier("dialog_holder", "id", PACKAGE)
            if (id != 0) (root.findViewById<View>(id) as? ViewGroup)?.takeIf { type.isInstance(it) }?.let {
                match(it)?.apply(it)
            }
        }
    }

    private fun match(v: ViewGroup): Watch? {
        panels[v]?.let { return it }
        if (!owns(v)) return null
        return Watch().also { watch -> panels[v]=watch; v.addOnAttachStateChangeListener(watch) }
    }

    private class Watch : View.OnAttachStateChangeListener {
        private var surface: SheetSurface? = null
        private var previous: ViewOutlineProvider? = null
        private var previousClip = false
        private var requestedBlur:Int?=null
        private var requestedScale:Float?=null
        private var cleared=false
        private fun corner(v:View)=ClockGeometry.radius(runCatching { radius?.invoke(v) as? Float }.getOrNull() ?: 0f,v.width,v.height)
        private val shape = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0,0,view.width,view.height,corner(view))
                outline.alpha=1f
            }
        }
        fun applied(v:View)=surface?.replacement===v.background && surface!=null
        fun apply(v: View) {
            val p = DynamicCardBackgroundHook.palette.forContext(v.context)
            if (!p.enabledFor(PACKAGE,ComponentKeys.POPUP) ||
                p.mode !in intArrayOf(CARD_BACKGROUND_SOFT_GLASS,CARD_BACKGROUND_LIQUID)) { restore(v); return }
            if (surface?.let { it.palette == p && v.background === it.replacement } == true) {
                (surface?.replacement as? LiquidCardDrawable)?.updateCornerRadius(corner(v))
                return
            }
            restore(v)
            if (!v.isAttachedToWindow || !v.isShown || v.width<=0 || v.height<=0) return
            val newSurface=SheetSurface.apply(v,p,corner(v)) ?: return
            previous = v.outlineProvider
            previousClip = v.clipToOutline
            surface = newSurface
            v.outlineProvider = shape
            v.clipToOutline = true
            v.invalidateOutline()
        }
        fun defer(root:View,method:Method,arg:Any?):Boolean {
            if(method===blur) requestedBlur=arg as? Int
            if(method===scale) requestedScale=arg as? Float
            if(!cleared) {
                restoring=true
                try {
                    // Clear only the native blur on the decor overlay; keep original dim.
                    scale?.invoke(null,root,0f)
                    cleared=clearBlur?.invoke(null,root)==true
                } catch (_:Exception) { } finally { restoring=false }
            }
            return cleared
        }
        fun restore(v: View, detached:Boolean=false) {
            val s = surface ?: return
            surface = null
            s.restore(v)
            if (v.outlineProvider === shape) {
                v.outlineProvider = previous
                v.clipToOutline = previousClip
                v.invalidateOutline()
            }
            previous = null
            if(cleared && !detached && v.isAttachedToWindow) (v.parent as? View)?.let { root ->
                restoring=true
                try {
                    requestedBlur?.let { blur?.invoke(null,root,it) }
                    requestedScale?.let { scale?.invoke(null,root,it) }
                } catch (_:Exception) { } finally { restoring=false }
            }
            requestedBlur=null; requestedScale=null; cleared=false
        }
        override fun onViewAttachedToWindow(v: View) = apply(v)
        override fun onViewDetachedFromWindow(v: View) = restore(v,true)
    }
    fun refresh() { panels.toMap().forEach { (v,w) -> if (v.isAttachedToWindow) w.apply(v) } }
    fun disable() {
        panels.toMap().forEach { (v,w) -> v.removeOnAttachStateChangeListener(w); w.restore(v) }
        panels.clear()
        radius = null; blur=null; scale=null; clearBlur=null
    }
}

internal object ClockGeometry {
    fun radius(native: Float,width:Int,height:Int):Float =
        if (!native.isFinite()) 0f else native.coerceIn(0f,minOf(width,height).coerceAtLeast(0)*0.5f)
}
