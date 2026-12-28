package com.ciallo.hyperbackground.hook.targets.remote

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import android.app.Activity
import android.os.Bundle
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** Two-panel IR layouts only. TV gesture pads and learned/remapped buttons have different semantics. */
internal object RemotePanelMaterials {
    const val PACKAGE = "com.duokan.phone.remotecontroller"
    private val ids = WeakHashMap<Resources, Ids>()
    private val screens = WeakHashMap<View, WeakReference<RemotePanelScreen>>()
    private val domain get() = MaterialHookDomains.card
    @Volatile private var panelOwner:Class<*>?=null

    // Wallpaper lifecycle needs the native panel identity even if card materials are disabled.
    fun discoverPanelOwner(loader:ClassLoader) {
        if(HookRuntime.targetPackage!=PACKAGE)return
        VerifiedMethodCache.resolveOwner("remote-panel-owner-v1",loader,{HookRuntime.targetPackage==PACKAGE},
            validate={ owner -> Activity::class.java.isAssignableFrom(owner) &&
                runCatching{owner.getDeclaredMethod("onCreate",Bundle::class.java).returnType==Void.TYPE}.getOrDefault(false) },
            discover={
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader,false).use { bridge ->
                    bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create().returnType("void")
                        .name("onCreate").paramTypes("android.os.Bundle").usingStrings("id: ")))
                        .filter { m ->
                            m.invokes.any { it.name=="setContentView" } &&
                                m.invokes.any { call ->
                                    call.className==m.className && call.paramTypeNames.isEmpty() &&
                                        call.invokes.any { it.name=="getChildAt" } &&
                                        call.invokes.any { it.name=="setFitsSystemWindows" } &&
                                        call.invokes.any { it.name=="setPadding" }
                                }
                        }.singleOrNull()?.getMethodInstance(loader)?.declaringClass
                }
            },install={panelOwner=it})
    }

    private class Ids(val res: Resources) {
        fun id(name: String) = res.getIdentifier(name, "id", PACKAGE)
        val layouts = listOf("ac_kk","ac","rc_ac_nor","air_cleaner","rc_fan","rc_light","water_heater")
            .map { res.getIdentifier("ir_panel_activity_" + it, "layout", PACKAGE) }.filter { it != 0 }.toSet()
        val tvLayouts = listOf("tv_fragment","tv_fragment_compact","mitv_fragment","mitv_fragment_compact")
            .map { res.getIdentifier("ir_panel_activity_" + it,"layout",PACKAGE) }.filter{it!=0}.toSet()
        val powerIds = listOf(id("ac_command_power"),id("command_power")).filter { it != 0 }
        val headers = listOf(id("header_group"),id("big_image_container")).filter { it != 0 }
        val temp = id("ac_command_heat_up")
        val mode = id("ac_command_model")
        val fanIcon = id("rc_fan_v3_fan_speedup_imageview")
        val namedGrid = id("button_group")
        val bars = listOf("actionbar","actionBar","action_bar_container","action_bar")
            .map(::id).filter { it != 0 }
    }

    fun install() {
        if (HookRuntime.targetPackage != PACKAGE) return
        val inflate = LayoutInflater::class.java.getMethod("inflate", Int::class.javaPrimitiveType,
            ViewGroup::class.java, Boolean::class.javaPrimitiveType)
        domain.hook(HookRuntime.module(),inflate).intercept { chain ->
            val result = chain.proceed()
            runCatching {
                val i = chain.thisObject as? LayoutInflater ?: return@runCatching
                val k = ids.getOrPut(i.context.resources) { Ids(i.context.resources) }
                val layout=chain.getArg(0) as? Int ?:0
                if(RemoteHomeCards.matchesLayout(i,layout))(result as? View)?.let(RemoteHomeCards::register)
                else if (layout in k.layouts) (result as? ViewGroup)?.let{bind(it,k)}
                else if(layout in k.tvLayouts)(result as? ViewGroup)?.let{bindTv(it,k)}
            }
            result
        }
        // Draw behind the actual validated native group, without replacing its Drawable.
        val dispatch=ViewGroup::class.java.getDeclaredMethod("dispatchDraw",android.graphics.Canvas::class.java)
        domain.hook(HookRuntime.module(),dispatch).intercept { chain ->
            val v=chain.thisObject as? ViewGroup
            val canvas=chain.getArg(0) as? android.graphics.Canvas
            if(v!=null && canvas!=null)screen(v)?.draw(v,canvas)
            chain.proceed()
        }
        // View.drawBackground is before the optional cached background RenderNode. The
        // drawable hook below is a compatibility fallback for builds without this method.
        runCatching {
            val background=View::class.java.getDeclaredMethod("drawBackground",android.graphics.Canvas::class.java)
            domain.hook(HookRuntime.module(),background).intercept { chain ->
                val v=chain.thisObject as? View
                val d=v?.background
                val canvas=chain.getArg(0) as? android.graphics.Canvas
                if(v!=null && d!=null && canvas!=null && screen(v)?.suppress(v,d,canvas)==true)null
                else chain.proceed()
            }
            HookRuntime.log("[HyperBackground] Remote pre-background RenderNode hook ready")
        }.onFailure { HookRuntime.log("[HyperBackground] Remote pre-background hook unavailable: ${it.javaClass.simpleName}") }
        for(type in listOf(android.graphics.drawable.ColorDrawable::class.java,
            android.graphics.drawable.DrawableContainer::class.java)){
            val draw=type.getDeclaredMethod("draw",android.graphics.Canvas::class.java)
            domain.hook(HookRuntime.module(),draw).intercept { chain ->
                val d=chain.thisObject as? android.graphics.drawable.Drawable
                val v=d?.callback as? View
                val canvas=chain.getArg(0) as? android.graphics.Canvas
                if(d!=null && v!=null && canvas!=null && screen(v)?.suppress(v,d,canvas)==true)null
                else chain.proceed()
            }
        }
        // Enabling while an already inflated AC panel is visible must not require reopening it.
        FrameworkLifecycleHooks.activeDecorViews().filter { it.context.packageName == PACKAGE }.forEach { v ->
            val k = ids.getOrPut(v.resources) { Ids(v.resources) }
            (v as? ViewGroup)?.let { bind(it,k);bindTv(it,k) }
            RemoteHomeCards.registerExisting(v)
        }
    }

    private fun bind(view:ViewGroup, k:Ids) {
        val power = k.powerIds.firstNotNullOfOrNull { view.findViewById<View>(it) } ?: return
        var n: View? = power
        while (n!=null && !(n is LinearLayout && n.orientation==LinearLayout.VERTICAL &&
                    n.parent is RelativeLayout)) n=n.parent as? View
        val grid=n as? LinearLayout ?: return
        val root=grid.parent as RelativeLayout
        if (screens[root]?.get()!=null) return
        val header=k.headers.firstNotNullOfOrNull { id -> root.findViewById<ViewGroup>(id)?.takeIf { it.parent===root } }
            ?: (0 until root.childCount).asSequence().map { root.getChildAt(it) }.filterIsInstance<RelativeLayout>()
                .singleOrNull { k.fanIcon!=0 && it.findViewById<View>(k.fanIcon)!=null } ?: return
        val named=k.namedGrid!=0 && grid.id==k.namedGrid
        val ac=k.mode!=0 && k.temp!=0 && grid.findViewById<View>(k.mode)!=null &&
            grid.findViewById<View>(k.temp)!=null
        if ((!named && !ac) || root.indexOfChild(header)>=root.indexOfChild(grid)) return
        val screen=RemotePanelScreen(root,header,grid)
        screens[root]=WeakReference(screen)
        screen.start()
    }

    /** Layout identity is available in onContentChanged, even with material hooks disabled.
     * The panel is detected from the same exact native IDs used to bind the two surfaces.
     * A missing/mixed layout stays native; no Activity name or R8 numeric ID is needed. */
    fun isPanelActivity(a:android.app.Activity):Boolean {
        if(a.packageName!=PACKAGE)return false
        if(panelOwner?.isInstance(a)==true)return true
        val root=a.window?.peekDecorView() ?: return false
        val k=ids.getOrPut(a.resources){Ids(a.resources)}
        fun find(id:Int):View?=if(id!=0)root.findViewById(id) else null
        val power=k.powerIds.firstNotNullOfOrNull(::find)
        if(power!=null){
            var n:View?=power
            while(n!=null && !(n is LinearLayout && n.orientation==LinearLayout.VERTICAL && n.parent is RelativeLayout))
                n=n.parent as? View
            val grid=n as? LinearLayout
            val panel=grid?.parent as? RelativeLayout
            if(grid!=null && panel!=null){
                val header=k.headers.any { find(it)?.parent===panel } ||
                    (k.fanIcon!=0 && find(k.fanIcon)!=null)
                val named=k.namedGrid!=0 && grid.id==k.namedGrid
                val ac=k.mode!=0 && k.temp!=0 && find(k.mode)!=null && find(k.temp)!=null
                if(header && (named || ac))return true
            }
        }
        return find(k.id("btn_power")) is android.widget.ImageView &&
            find(k.id("btn_home")) is android.widget.ImageView &&
            (find(k.id("dpad_group"))!=null || find(k.id("rc_gesture_gesturepad_group"))!=null)
    }

    private fun screen(view:View):RemotePanelScreen? {
        if(view.context.packageName!=PACKAGE)return null
        var v:View?=view
        while(v!=null){screens[v]?.get()?.let{return it};v=v.parent as? View}
        return null
    }
    fun owns(view:View)=screen(view)!=null
    private fun bindTv(view:ViewGroup,k:Ids){
        val power=k.id("btn_power").takeIf{it!=0}?.let{view.findViewById<View>(it)} as? android.widget.ImageView ?:return
        val home=k.id("btn_home").takeIf{it!=0}?.let{view.findViewById<View>(it)} as? android.widget.ImageView ?:return
        val padIds=listOf(k.id("dpad_group"),k.id("rc_gesture_gesturepad_group")).filter{it!=0}
        val pad=padIds.firstNotNullOfOrNull{view.findViewById<View>(it)} ?:return
        var n:View?=power.parent as? View
        while(n is ViewGroup && (!isAncestor(n,home) || !isAncestor(n,pad)))n=n.parent as? View
        val root=n as? ViewGroup ?:return
        if(root===root.rootView || screens[root]?.get()!=null)return
        val screen=RemotePanelScreen(root,null,null,true);screens[root]=WeakReference(screen);screen.start()
    }
    private fun isAncestor(parent:View,child:View):Boolean {
        var v:View?=child
        while(v!=null){if(v===parent)return true;v=v.parent as? View}
        return false
    }

    fun refresh(){ screens.values.mapNotNull { it.get() }.forEach { it.schedule() }; RemoteHomeCards.refresh() }
    fun disable(){ screens.values.mapNotNull { it.get() }.forEach { it.stop() }; screens.clear(); ids.clear(); RemoteHomeCards.disable() }
}
