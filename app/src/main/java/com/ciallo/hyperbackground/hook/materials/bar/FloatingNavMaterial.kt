package com.ciallo.hyperbackground.hook.materials.bar

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SYSTEM
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.dialog.SheetSurface
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** The navigation tab capsule is not the suspended action menu. Verified standard BottomNavigator
 * uses a FrameLayout containing its LinearLayout items; keep those items and their native state. */
internal object FloatingNavMaterial {
    private const val TYPE=FloatingNavPolicy.STANDARD
    private val states=WeakHashMap<ViewGroup,Watch>()
    private var corner:Method?=null
    private var appliedBlur:Method?=null
    private var applyBlur:Method?=null
    private var refreshNative:Method?=null

    private val nativeTypes=java.util.Collections.synchronizedMap(WeakHashMap<Class<*>,Int>())
    // Type identity is independent from successful material resolution and the user toggle.
    // A legacy framework navigator or unrecognized capsule must stay native, never fall
    // through to the ordinary card detector (including its selected/highlight children).
    private fun navKind(type:Class<*>):Int = nativeTypes.getOrPut(type) {
        FloatingNavPolicy.kind(generateSequence<Class<*>>(type) { it.superclass }.map { it.name })
    }
    private fun capsule(host:ViewGroup):FrameLayout? {
        if(HookRuntime.targetPackage=="com.android.calendar" || navKind(host.javaClass)!=1) return null
        val v=host.getChildAt(0) as? FrameLayout ?: return null
        if(v.javaClass!=FrameLayout::class.java) return null
        // MIUIX may insert its selection overlay before the actual tab row;
        // recognize the verified direct-child shape, not a package or child index.
        return v.takeIf { (0 until v.childCount).count {
            val row=v.getChildAt(it)
            row is LinearLayout && row.orientation==LinearLayout.HORIZONTAL
        }==1 }
    }
    fun owns(view:View):Boolean {
        var v:View?=view
        repeat(16) {
            val node=v ?: return false
            if(navKind(node.javaClass)!=0) return true
            v=node.parent as? View
        }
        return false
    }
    fun install(loader:ClassLoader) {
        if(HookRuntime.targetPackage=="com.android.calendar") return
        val type=runCatching { loader.loadClass(TYPE) }.getOrNull() ?: return
        if(!ViewGroup::class.java.isAssignableFrom(type)) return
        corner=runCatching { type.getMethod("getContainerCornerRadius").takeIf { it.returnType==Float::class.javaPrimitiveType } }.getOrNull() ?: return
        appliedBlur=runCatching { type.getMethod("isApplyBlur").takeIf { it.returnType==Boolean::class.javaPrimitiveType } }.getOrNull() ?: return
        applyBlur=runCatching { type.getMethod("applyBlur",Boolean::class.javaPrimitiveType) }.getOrNull() ?: return
        val domain=MaterialHookDomains.card
        val epoch=domain.generation
        val integer=Integer.TYPE
        val layout=runCatching { type.getDeclaredMethod("onLayout",Boolean::class.javaPrimitiveType,integer,integer,integer,integer) }.getOrNull() ?: return
        fun observe(method: java.lang.reflect.Method) {
            domain.hook(HookRuntime.module(),method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("floating-nav:"+method.name).intercept { chain ->
                    val result=chain.proceed()
                    val host=chain.thisObject as? ViewGroup
                    if(host!=null && domain.isCurrent(epoch)) bind(host)
                    result
                }
        }
        observe(layout)
        VerifiedMethodCache.resolve("floating-nav-background-refresh-v1", type, loader,
            VerifiedMethodShape(type, Void.TYPE, emptyArray()), { domain.isCurrent(epoch) },
            { discoverRefresh(type, loader) }) { members ->
                refreshNative = members.method
                observe(members.method)
            }
        val detach=runCatching { type.getDeclaredMethod("onDetachedFromWindow") }.getOrNull()
        if(detach!=null) domain.hook(HookRuntime.module(),detach).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("floating-nav:detach").intercept { chain ->
                val host=chain.thisObject as? ViewGroup
                if(host!=null) states[host]?.let { runCatching { it.restore(host) } }
                chain.proceed()
            }
    }
    /** The color and gradient setters share the native compositor refresh. */
    private fun discoverRefresh(type: Class<*>, loader: ClassLoader): VerifiedMembers? {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            val owner = bridge.getClassData(type) ?: return null
            val color = owner.methods.singleOrNull { it.name == "setBackgroundColor" &&
                it.returnTypeName == "void" && it.paramTypeNames == listOf("int") } ?: return null
            val gradient = owner.methods.singleOrNull { it.name == "setGradientBackground" &&
                it.returnTypeName == "void" && it.paramTypeNames == listOf("boolean") } ?: return null
            val writer = owner.methods.singleOrNull { method ->
                method.returnTypeName == "void" && method.paramTypeNames.isEmpty() &&
                    color.invokes.any { it.descriptor == method.descriptor } &&
                    gradient.invokes.any { it.descriptor == method.descriptor }
            } ?: return null
            return VerifiedMembers(writer.getMethodInstance(loader))
        }
    }
    fun bind(view:View) {
        if(view !is ViewGroup || capsule(view)==null) return
        val watch=states.getOrPut(view) { Watch(view).also(view::addOnAttachStateChangeListener) }
        if(view.isAttachedToWindow) watch.connect(view)
    }
    private class Watch(host:ViewGroup):View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener {
        private val ref=WeakReference(host)
        private var observer:ViewTreeObserver?=null
        private var surface:SheetSurface?=null
        private var oldTint:ColorStateList?=null
        private var nativeBlur=false
        private var busy=false
        private var owner=WeakReference<View>(null)
        private val mapping by lazy { com.ciallo.hyperbackground.hook.materials.liquid.BackdropMapping() }

        private fun liquidReady(v: View): Boolean {
            if (!v.isHardwareAccelerated || android.os.Build.VERSION.SDK_INT<33) return false
            val source=LiquidBackdrops.source(v,allowHostOverlay=true) ?: return false
            val drawable=source.drawable as? android.graphics.drawable.BitmapDrawable ?: return false
            if(!mapping.update(source,v,drawable,true)) return false
            val area=mapping.viewport
            return FloatingNavPolicy.covers(area.left,area.top,area.right,area.bottom,v.width,v.height)
        }
        fun connect(host:ViewGroup) {
            if(observer!==host.viewTreeObserver) {
                disconnect()
                observer=host.viewTreeObserver.also { it.addOnPreDrawListener(this) }
            }
            runCatching { refresh(host) }
        }
        override fun onPreDraw():Boolean {
            ref.get()?.let { runCatching { refresh(it) } }
            return true
        }
        private fun refresh(host:ViewGroup) {
            if(busy) return
            val v=capsule(host) ?: return
            val p=DynamicCardBackgroundHook.palette.forContext(v.context)
            if(!p.enabledFor(HookRuntime.targetPackage,ComponentKeys.FLOATING_NAV_BAR) ||
                p.mode==CARD_BACKGROUND_SYSTEM || !v.isShown) {
                restore(host); return
            }
            if(v.width<=0 || v.height<=0) return
            val r=(runCatching { corner?.invoke(host) as? Float }.getOrNull() ?: return)
                .coerceAtMost(minOf(v.width,v.height)/2f)
            if(!r.isFinite() || r<=0f) return
            // Same-Decor wallpaper source must be verified before touching native blur.
            if(p.mode==CARD_BACKGROUND_LIQUID && !liquidReady(v)) {
                restore(host)
                return
            }
            busy=true
            try {
                val old=surface
                val stillNative=appliedBlur?.invoke(host)==true
                if(old!=null && owner.get()===v && old.palette==p && v.background===old.replacement && !stillNative) {
                    // The native capsule's tint writer can run again after binding its tabs.
                    if (v.backgroundTintList!=null) {
                        oldTint=v.backgroundTintList; v.backgroundTintList=null
                    }
                    (old.replacement as? LiquidCardDrawable)?.updateCornerRadius(r)
                    return
                }
                releaseSurface()
                if(stillNative) {
                    nativeBlur=true
                    applyBlur?.invoke(host,false)
                    if(appliedBlur?.invoke(host)==true) return
                }
                val tint=v.backgroundTintList
                val next=SheetSurface.apply(v,p,r)
                if(next==null) {
                    if(nativeBlur) { nativeBlur=false; applyBlur?.invoke(host,true) }
                    return
                }
                owner=WeakReference(v)
                surface=next
                oldTint=tint
                v.backgroundTintList=null
            } finally {busy=false}
        }
        private fun releaseSurface() {
            val v=owner.get()
            val s=surface
            surface=null
            if(v!=null && s!=null) {
                val stillOwned=v.background===s.replacement
                s.restore(v)
                // A new OEM fill owns its latest tint; never restore a stale tint over it.
                if(stillOwned && v.backgroundTintList==null) v.backgroundTintList=oldTint
            }
            oldTint=null
            owner.clear()
        }
        fun restore(host:ViewGroup, detached:Boolean=false) {
            if(busy) return
            busy=true
            try {
                releaseSurface()
                if(nativeBlur) {
                    nativeBlur=false
                    if(!detached) {
                        applyBlur?.invoke(host,true)
                        refreshNative?.invoke(host)
                    }
                }
            } finally {busy=false}
        }
        private fun disconnect() { observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this); observer=null }
        override fun onViewAttachedToWindow(v:View)=connect(v as ViewGroup)
        override fun onViewDetachedFromWindow(v:View) { disconnect(); restore(v as ViewGroup,true) }
    }
    fun refresh() { states.toMap().forEach { (v,w) -> if(v.isAttachedToWindow) w.connect(v) } }
    fun clear() {
        states.toMap().forEach { (v,w) -> w.restore(v); w.onViewDetachedFromWindow(v);v.removeOnAttachStateChangeListener(w) }
        states.clear()
        corner=null;appliedBlur=null;applyBlur=null;refreshNative=null
    }
}