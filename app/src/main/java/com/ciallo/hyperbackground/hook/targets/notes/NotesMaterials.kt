package com.ciallo.hyperbackground.hook.targets.notes

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.dialog.SheetSurface
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import android.widget.FrameLayout
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.util.WeakHashMap

/** Visual owners in the Notes list/editor. Do not inspect note models or editor text. */
internal object NotesMaterials {
    const val PACKAGE = "com.miui.notes"
    private const val TAB = "miuix.miuixbasewidget.widget.FilterSortView2\$TabView"
    private const val SEARCH = "miuix.appcompat.app.SearchModeStubView"
    private const val NESTED = "miuix.nestedheader.widget.NestedHeaderLayout"
    private val present = WeakHashMap<View, WeakReference<Binding>>()
    private val widgets = WeakHashMap<View, WeakReference<Binding>>()
    private val masks = WeakHashMap<View, Float>()
    private val ids = mutableMapOf<String,Int>()
    private val native = WeakHashMap<View, Native>()
    private var replaying = false
    private var fallbackSearch = false
    private data class Native(val method: Method, var requested: Boolean, var muted: Boolean, val key: String)

    private fun id(v: View, name: String) = ids.getOrPut(name) { v.resources.getIdentifier(name, "id", PACKAGE) }
    private fun find(v: View, name: String): View? = id(v,name).takeIf { it != 0 }?.let { v.findViewById(it) }
    private fun parents(v: View) = generateSequence(v) { it.parent as? View }.take(14)
    private fun isFilter(v: View?): Boolean = v is ViewGroup && v.id == id(v,"filterSortView") &&
        generateSequence<Class<*>>(v.javaClass) { it.superclass }.any {
            it.name == "miuix.miuixbasewidget.widget.FilterSortView2"
        }
    private fun editorBody(v: View): LinearLayout? {
        val body = (v as? FrameLayout)?.getChildAt(0) as? LinearLayout ?: return null
        return body.takeIf { find(it,"quickActionsBar") != null && find(it,"formatActionsScrollView") != null }
    }
    private fun publicHeader(v: View): ViewGroup? {
        val n = parents(v).firstOrNull { it.javaClass.name == NESTED } as? ViewGroup ?: return null
        return n.takeIf { (isFilter(find(it,"filterSortView")) && find(it,"rvNotes") != null) ||
            (find(it,"folder_rv")?.let { folder -> generateSequence<Class<*>>(folder.javaClass) { c -> c.superclass }.any { c -> c.name == "androidx.recyclerview.widget.RecyclerView" } } == true) }
    }
    private fun enabled(v:View,key:String) = MaterialHookDomains.card.isActive &&
        DynamicCardBackgroundHook.palette.forContext(v.context).enabledFor(PACKAGE,key)
    fun owns(v:View) = HookRuntime.targetPackage == PACKAGE && widgets[v]?.get()?.lease != null

    fun install(loader:ClassLoader) {
        if(HookRuntime.targetPackage != PACKAGE)return
        fallbackSearch = runCatching { loader.loadClass("miuix.appcompat.app.SearchViewMaterialImpl") }.isFailure
        // Some Notes releases obfuscate the MIUIX material helper but keep this public stub setter.
        val token = MaterialHookDomains.card.generation
        fun maskSetter(type: Class<*>): Method? = type.declaredMethods.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
        }
        VerifiedMethodCache.resolveOwner("notes-overlay-mask-v1", loader, {MaterialHookDomains.card.isCurrent(token)},
            validate = { FrameLayout::class.java.isAssignableFrom(it) && maskSetter(it) != null },
            discover = {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { bridge ->
                    val match = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                        .returnType("void").paramTypes("boolean").usingStrings("OverlayMaskFrame")))
                        .filter { m -> m.invokes.any { it.name == "setClipChildren" } &&
                            m.invokes.any { it.name == "invalidate" } }
                        .singleOrNull()?.getMethodInstance(loader)
                    match?.declaringClass?.takeIf { maskSetter(it) == match &&
                        FrameLayout::class.java.isAssignableFrom(it) }
                }
            },
            install = { type -> maskSetter(type)?.let { hookBoolean(it,ComponentKeys.TOP_BAR_BUTTON,true) } })
        if(fallbackSearch) hookBoolean(loader,SEARCH,"setMaterialEnabled",ComponentKeys.SEARCH)
        val attach=ViewGroup::class.java.declaredMethods.first { it.name=="dispatchAttachedToWindow" && it.parameterCount==2 }
        MaterialHookDomains.card.hook(HookRuntime.module(),attach).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("notes:attach-owners").intercept { chain ->
                val result=chain.proceed()
                (chain.thisObject as? ViewGroup)?.let { runCatching { enroll(it) } }
                result
            }
        // Hot enabling: walk only Android view groups once. Never descend into editor content.
        com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks.activeDecorViews().forEach { root ->
            if(root.context.packageName==PACKAGE && root is ViewGroup) {
                for(name in listOf("nestedheaderlayout","nested_header_layout","editor_toolbar_root","quickActionsBar","editor_mode_tool_group")) {
                    val target=find(root,name) ?: continue
                    val page=if(name=="quickActionsBar") parents(target).firstOrNull{editorBody(it)!=null} else target
                    (page as? ViewGroup)?.let { enroll(it) }
                    if(page?.javaClass?.name==NESTED) {
                        for(child in listOf("searchBarContainer","search_bar","filterSortView","btnCreateFolder"))
                            (find(page,child) as? ViewGroup)?.let { enroll(it) }
                        val filter=find(page,"filterSortView") as? ViewGroup ?: continue
                        fun tabs(group:ViewGroup,depth:Int) {
                            for(i in 0 until group.childCount) (group.getChildAt(i) as? ViewGroup)?.let {
                                if(it.javaClass.name==TAB) enroll(it) else if(depth>0)tabs(it,depth-1)
                            }
                        }
                        tabs(filter,2)
                    }
                }
            }
        }
    }
    private fun hookBoolean(loader:ClassLoader,cls:String,name:String,key:String) {
        val method=runCatching{loader.loadClass(cls).getMethod(name,Boolean::class.javaPrimitiveType)}.getOrNull() ?:return
        hookBoolean(method,key,false)
    }
    private fun hookBoolean(method:Method,key:String,mask:Boolean) {
        MaterialHookDomains.card.hook(HookRuntime.module(),method).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("notes:"+key).intercept { chain ->
                val v=chain.thisObject as? View
                if(v==null || replaying || publicHeader(v)==null) return@intercept chain.proceed()
                val requested=chain.getArg(0) == true
                val mute=enabled(v,key) && (mask || searchLease(v)!=null)
                native[v]=Native(method,requested,mute,key)
                if(mute && requested) chain.proceed(arrayOf<Any?>(false)) else chain.proceed()
            }
    }
    private fun searchLease(v:View): SheetSurface? {
        val owner=(v as? ViewGroup)?.getChildAt(0) as? ViewGroup ?:return null
        return widgets[owner.getChildAt(0)]?.get()?.lease
    }
    private fun updateNative() {
        replaying=true
        try {
            native.toMap().forEach { (v,n) ->
                val mute=enabled(v,n.key) && (n.key!=ComponentKeys.SEARCH || searchLease(v)!=null)
                if(n.muted!=mute) { n.method.invoke(v,n.requested && !mute);n.muted=mute }
            }
        } finally { replaying=false }
    }
    private fun enroll(v:ViewGroup) {
        if(v.context.packageName!=PACKAGE || !v.isAttachedToWindow)return
        when {
            v.javaClass.name == NESTED -> if(publicHeader(v)!=null) {
                // MIUIX inserts a decorative, ID-less View immediately above the scroll host.
                // Its onDraw paints a gradient even if its Drawable is transparent.
                val scroll=runCatching{v.javaClass.getMethod("getScrollableView").invoke(v) as? View}.getOrNull() ?:return
                val index=v.indexOfChild(scroll)
                val mask=if(index>=0 && index+1<v.childCount)v.getChildAt(index+1) else null
                if(mask!=null && mask.id==View.NO_ID && mask !is ViewGroup && mask.isClickable &&
                    mask.importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                    if(!masks.containsKey(mask))masks[mask]=mask.alpha
                    if(enabled(v,ComponentKeys.TOP_BAR_BUTTON)) mask.alpha=0f
                }
            }
            v.javaClass.name == TAB -> if(parents(v).any{isFilter(it)} && publicHeader(v)!=null)
                bind(v, ComponentKeys.TOP_BAR_BUTTON, true)
            v.javaClass.name == SEARCH -> if(fallbackSearch && publicHeader(v)!=null) {
                val parent=v.getChildAt(0) as? ViewGroup ?:return
                val surface=parent.getChildAt(0) as? ViewGroup ?:return
                if(parent.id==id(v,"search_mode_stub") && surface.findViewById<View>(android.R.id.input)!=null) bind(surface, ComponentKeys.SEARCH)
            }
            editorBody(v) != null -> {
                val body=editorBody(v) ?:return
                if (find(body,"quickActionsBar")!=null && find(body,"formatActionsScrollView")!=null) bind(body,ComponentKeys.FLOATING_BAR)
            }
            else -> if(v.id!=View.NO_ID && v.id!=0) {
                if(v.id==id(v,"editor_mode_tool_group")) {
                    // Older editor layouts share a separate mix_view behind the toolbar.
                    val back=find(v,"mix_view")
                    val bar=find(v,"toolbar_container")
                    if(back!=null && back !is ViewGroup && back.parent===v && bar?.parent===v &&
                        find(bar,"toolbar")!=null && find(bar,"gallery")!=null) bind(back,ComponentKeys.FLOATING_BAR)
                } else if(v.id==id(v,"btnCreateFolder") && publicHeader(v)!=null) bind(v,ComponentKeys.TOP_BAR_BUTTON)
                else if(v.id==id(v,"data_folder_list_layout") && parents(v).any{it.id==id(v,"folder_rv")} && publicHeader(v)!=null)
                    bind(v,ComponentKeys.TOP_BAR_BUTTON,true)
            }
        }
    }
    private fun bind(v:View,key:String,chip:Boolean=false) {
        if(present[v]?.get()!=null)return
        val b=Binding(v,key,chip)
        present[v]=WeakReference(b); widgets[v]=WeakReference(b)
        v.addOnAttachStateChangeListener(b); v.addOnLayoutChangeListener(b)
        b.apply()
    }
    private class Binding(val view:View,val key:String,val chip:Boolean):View.OnAttachStateChangeListener,View.OnLayoutChangeListener {
        var lease:SheetSurface?=null
        var originalFg:Drawable?=null
        var appliedFg:Drawable?=null
        fun apply() {
            val p=DynamicCardBackgroundHook.palette.forContext(view.context)
            if(!enabled(view,key)){restore();return}
            if(!view.isAttachedToWindow || view.width<=0 || view.height<=0)return
            if(lease?.let{it.palette==p && it.isCurrent(view)}==true)return
            restore()
            StandaloneCardHooks.releaseBoundCard(view)
            val radius= if(chip || key==ComponentKeys.SEARCH) view.height*0.5f else 18f*view.resources.displayMetrics.density
            lease=SheetSurface.apply(view,p,radius) ?: return
            if(chip) {
                // Keep MIUIX's own activated label, arrow, touch handling and ripple. Only add
                // a translucent activated fill; the parent strip never gets a second lens.
                originalFg=view.foreground
                val value=TypedValue()
                val accent=if(view.context.theme.resolveAttribute(android.R.attr.colorAccent,value,true)) {
                    if(value.resourceId!=0) runCatching{view.context.getColor(value.resourceId)}.getOrDefault(value.data) else value.data
                } else 0xff3983ff.toInt()
                val fill=GradientDrawable().apply { cornerRadius=radius;setColor((accent and 0xffffff) or 0x3d000000) }
                val marks=StateListDrawable().apply{
                    addState(intArrayOf(android.R.attr.state_activated),fill)
                    addState(intArrayOf(android.R.attr.state_selected),fill.constantState?.newDrawable() ?: fill)
                    addState(intArrayOf(),ColorDrawable(Color.TRANSPARENT))
                }
                appliedFg=originalFg?.let { LayerDrawable(arrayOf(marks,it)) } ?:marks
                view.foreground=appliedFg
            }
            if(key==ComponentKeys.SEARCH)updateNative()
        }
        fun restore(){
            if(appliedFg!=null && view.foreground===appliedFg)view.foreground=originalFg
            appliedFg=null;originalFg=null
            lease?.restore(view);lease=null
        }
        override fun onViewAttachedToWindow(v:View)=Unit
        override fun onViewDetachedFromWindow(v:View){dispose()}
        fun dispose(){restore();view.removeOnLayoutChangeListener(this);view.removeOnAttachStateChangeListener(this);present.remove(view);widgets.remove(view)}
        override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){apply()}
    }
    fun refresh() {
        present.values.mapNotNull{it.get()}.forEach{it.apply()}
        masks.toMap().forEach{(v,a)->if(enabled(v,ComponentKeys.TOP_BAR_BUTTON))v.alpha=0f else if(v.alpha==0f)v.alpha=a}
        updateNative()
    }
    fun disable() {
        present.values.mapNotNull{it.get()}.forEach{it.dispose()}
        masks.toMap().forEach{(v,a)->if(v.alpha==0f)v.alpha=a};masks.clear()
        replaying=true
        try{ native.toMap().forEach{(v,n)->if(n.muted)runCatching{n.method.invoke(v,n.requested)}} }
        finally{native.clear();replaying=false;ids.clear()}
    }
}

