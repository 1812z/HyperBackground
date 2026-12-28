package com.ciallo.hyperbackground.hook.targets.filemanager

import android.app.Activity
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.LayoutInflater
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import android.widget.LinearLayout
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** The Browse fragment paints each visible row after binding. Keep one material per
 * actual native group, preserving native positioning, outlines, Folme and dividers. */
internal object FileBrowseMaterials {
    const val PACKAGE = "com.android.fileexplorer"
    private val groups = WeakHashMap<View, WeakReference<Group>>()

    fun install(loader: ClassLoader) {
        if (HookRuntime.targetPackage != PACKAGE) return
        val domain=MaterialHookDomains.card
        val token = domain.generation
        // The resource selected by the native Browse fragment is a stable UI contract.
        // Register the actual inflated layout; fragment/Activity class names are not gates.
        val inflate = LayoutInflater::class.java.getMethod("inflate", Int::class.javaPrimitiveType,
            ViewGroup::class.java, Boolean::class.javaPrimitiveType)
        domain.hook(HookRuntime.module(), inflate).intercept { c ->
            val r=c.proceed()
            val i=c.thisObject as? LayoutInflater
            val layout=c.getArg(0) as? Int
            if (i != null && layout != null && layout != 0 &&
                layout == i.context.resources.getIdentifier("phone_file_explorer_list_new", "layout", PACKAGE))
                (r as? View)?.let { runCatching { enroll(it) } }
            r
        }
        val shape = arrayOf(View::class.java, Integer.TYPE, Integer.TYPE, java.lang.Float.TYPE, Integer.TYPE)
        fun uniqueWriter(owner: Class<*>): Method? = owner.declaredMethods.singleOrNull {
            Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(shape)
        }
        VerifiedMethodCache.resolveOwner("file-browse-row-writer-v1", loader, {domain.isCurrent(token)},
            validate = { uniqueWriter(it) != null },
            discover = {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { bridge ->
                    val candidates = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create().returnType("void")
                            .paramTypes("android.view.View","int","int","float","int")))
                    val match = candidates.filter { m ->
                        m.invokes.any { it.name == "getBackground" } &&
                        m.invokes.any { it.name == "setBackground" } &&
                        m.invokes.any { it.className == "android.graphics.drawable.GradientDrawable" && it.name == "<init>" } &&
                        m.invokes.any { it.className == "android.graphics.drawable.GradientDrawable" && it.name == "setColor" } &&
                        m.invokes.any { it.className == "android.graphics.drawable.GradientDrawable" && it.name == "setCornerRadii" }
                    }.singleOrNull()?.getMethodInstance(loader)
                    match?.declaringClass?.takeIf { uniqueWriter(it) == match }
                }
            },
            install = { type ->
                val writer = uniqueWriter(type)
                if (writer != null) domain.hook(HookRuntime.module(), writer).intercept { c ->
                    val r=c.proceed()
                    val v=c.getArg(0) as? View
                    if(v!=null) runCatching { groups[v.parent as? View]?.get()?.onRowWritten(v) }
                    r
                }
            })
        FrameworkLifecycleHooks.activeDecorViews().forEach { if(it.context.packageName==PACKAGE) enroll(it) }
    }

    private fun enroll(v:View) {
        var ctx=v.context
        while(ctx is ContextWrapper && ctx !is Activity && ctx.baseContext!==ctx) ctx=ctx.baseContext
        if(ctx !is Activity || ctx.packageName != PACKAGE) return
        val r=v.resources
        fun id(n:String)=r.getIdentifier(n,"id",PACKAGE)
        fun container(n:String):ViewGroup?=id(n).takeIf { it!=0 }?.let { v.findViewById(it) }
        val quick=container("quick_entry_container") as? LinearLayout ?:return
        val storage=container("storage_entry_container") as? LinearLayout ?:return
        val sources=container("file_source_category_list") ?:return
        if (id("quick_entry_download").takeIf{it!=0}?.let{quick.findViewById<View>(it)?.parent}!==quick ||
            generateSequence<Class<*>>(sources.javaClass){it.superclass}.none{it.name=="androidx.recyclerview.widget.RecyclerView"}) return
        val radius=r.getIdentifier("phone_category_item_radius","dimen",PACKAGE)
        val fill=r.getIdentifier("category_file_icon_normal_color","color",PACKAGE)
        if(radius==0 || fill==0) return
        for(host in listOf(quick,storage,sources)) if(groups[host]?.get()==null) {
            Group(host,radius,fill).let { g ->
                groups[host]=WeakReference(g)
                host.addOnAttachStateChangeListener(g)
                if(host.isAttachedToWindow)g.onViewAttachedToWindow(host)
            }
        }
    }
    fun owns(v:View):Boolean = HookRuntime.targetPackage==PACKAGE &&
        (groups[v]?.get()?.active==true || groups[v.parent as? View]?.get()?.active==true)

    private class Group(val host:ViewGroup,val radius:Int,val fill:Int):
        View.OnAttachStateChangeListener,ViewTreeObserver.OnGlobalLayoutListener{
        var active=false
        private var original:Drawable?=null
        private var observer:ViewTreeObserver?=null
        private data class Row(val drawable:GradientDrawable,val colors:ColorStateList)
        private val rows=WeakHashMap<View,Row>()
        private fun eligible()=MaterialHookDomains.card.isActive &&
            DynamicCardBackgroundHook.palette.forContext(host.context).enabledFor(PACKAGE,ComponentKeys.GROUP_CARD)
        fun apply(){
            if(!host.isAttachedToWindow || !eligible()){restore();return}
            if(host.width<=0 || host.height<=0)return
            if(!active){
                active=true
                StandaloneCardHooks.releaseBoundCard(host)
                original=host.background
            }
            DynamicCardBackgroundHook.applyCustomCardMaterial(host,host.resources.getDimension(radius))
            for(i in 0 until host.childCount)onRowWritten(host.getChildAt(i))
        }
        fun onRowWritten(v:View){
            if(!active || v.parent!==host) return
            if(!rows.containsKey(v)) StandaloneCardHooks.releaseBoundCard(v)
            val d=v.background as? GradientDrawable ?:return
            val c=d.color ?:return
            if(c.isStateful || c.defaultColor!=host.context.getColor(fill))return
            if(d.mutate()!==d)return
            rows[v]=Row(d,c)
            d.setColor(Color.TRANSPARENT)
        }
        private fun restore(){
            if(!active)return
            active=false
            CustomCardMaterials.releaseCustomCardMaterial(host)
            if(host.background==null)host.background=original
            original=null
            rows.toMap().forEach{(v,s)->if(v.background===s.drawable && s.drawable.color?.defaultColor==Color.TRANSPARENT)s.drawable.setColor(s.colors)}
            rows.clear()
        }
        override fun onGlobalLayout()=apply()
        override fun onViewAttachedToWindow(v:View){
            observer?.takeIf{it.isAlive}?.removeOnGlobalLayoutListener(this)
            observer=v.viewTreeObserver.also{it.addOnGlobalLayoutListener(this)}
            apply()
        }
        override fun onViewDetachedFromWindow(v:View){
            observer?.takeIf{it.isAlive}?.removeOnGlobalLayoutListener(this)
            observer=null;restore()
        }
    }
    fun refresh()=groups.values.mapNotNull{it.get()}.forEach{it.apply()}
    fun disable(){
        groups.values.mapNotNull{it.get()}.forEach{it.host.removeOnAttachStateChangeListener(it);it.onViewDetachedFromWindow(it.host)}
        groups.clear()
    }
}
