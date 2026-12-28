package com.ciallo.hyperbackground.hook.materials.dialog

import android.graphics.Outline
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.HorizontalScrollView
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.popup.PopupLayoutBridge
import com.ciallo.hyperbackground.hook.materials.popup.PopupLayoutPolicy
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal object SheetMaterialOwner {
    private var palette = DynamicMaterialPalette()
    private val owners = WeakHashMap<ViewGroup, Watch>()
    /** Shared renderers may not create another backdrop inside a sheet claimed here.
     * Disabling the independent sheet switch leaves ordinary component rules in place. */
    fun owns(view: View, requireApplied: Boolean = false): Boolean {
        if(owners.isEmpty() || !MaterialHookDomains.card.isActive ||
            !palette.forContext(view.context).enabledFor(HookRuntime.targetPackage,ComponentKeys.BOTTOM_SHEET)) return false
        var node: View?=view
        while(node!=null) {
            if(node is ViewGroup) {
                val watch = owners[node]
                if (watch != null) return !requireApplied || watch.hasSurface(node)
            }
            node=node.parent as? View
        }
        return false
    }
    private val editorCovers=WeakHashMap<ViewGroup,Unit>()
    fun registerCover(view: ViewGroup) { editorCovers[view]=Unit }
    fun refreshCover(view: View) {
        var node=view.parent as? View
        while(node!=null) {
            if(node is ViewGroup) owners[node]?.let { it.refresh();return }
            node=node.parent as? View
        }
    }
    private fun belongs(view: View,panel: ViewGroup): Boolean {
        var node=view.parent as? View
        while(node!=null) {
            if(node===panel) return true
            node=node.parent as? View
        }
        return false
    }
    fun refresh(value: DynamicMaterialPalette) {
        palette=value
        owners.values.toList().forEach { it.refresh() }
    }
    /** Published MIUIX widget API is stable even when the modal creator and fragment are obfuscated. */
    fun installNativeOwners(module: XposedModule, loader: ClassLoader) {
        val type = runCatching { Class.forName("miuix.bottomsheet.BottomSheetView", false, loader) }.getOrNull() ?: return
        if (!ViewGroup::class.java.isAssignableFrom(type)) return
        val inflate = runCatching { type.getDeclaredMethod("onFinishInflate") }.getOrNull() ?: return
        MaterialHookDomains.card.hook(module, inflate).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:sheet-native-owner").intercept { chain ->
                val result = chain.proceed()
                val panel=chain.thisObject as? ViewGroup
                if (panel!=null && PopupLayoutBridge.child(panel,"miuix_bottom_sheet_container_view") is ViewGroup)
                    bind(panel)
                result
            }
        // Native onAttach configures its own material helper and may replace the background.
        // Bind after that callback; scheduling the first layout pass occurs before any draw.
        val attach=runCatching {type.getDeclaredMethod("onAttachedToWindow")}.getOrNull() ?: return
        MaterialHookDomains.card.hook(module, attach).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:sheet-native-attached").intercept {chain ->
                val result=chain.proceed()
                val panel=chain.thisObject as? ViewGroup
                if(panel!=null && PopupLayoutBridge.child(panel,"miuix_bottom_sheet_container_view") is ViewGroup) {
                    bind(panel)
                    owners[panel]?.refresh()
                }
                result
            }
        // Native material helper can rewrite shader/blur channels without replacing the
        // Background drawable, and update the top-only outline as the sheet expands.
        for((name,arg) in listOf("setEnableBlur" to Boolean::class.javaPrimitiveType,
            "setSupportBlur" to Boolean::class.javaPrimitiveType,
            "setBottomSheetMode" to Int::class.javaPrimitiveType,
            "setThemeType" to Int::class.javaPrimitiveType)) {
            val method=runCatching { type.getDeclaredMethod(name,arg) }.getOrNull() ?: continue
            if(method.returnType!=Void.TYPE) continue
            MaterialHookDomains.card.hook(module,method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:sheet-native-mode-$name").intercept { chain ->
                    val result=chain.proceed()
                    val panel=chain.thisObject as? ViewGroup
                    if(panel!=null) owners[panel]?.markNativeChanged()
                    result
                }
        }
        // On some MIUIX builds the registered native material callback assigns the stock
        // Drawable again without a layout pass. Only inspect this one verified sheet owner;
        // resume our surface before native drawing, not a later posted frame.
        val draw=runCatching {type.getDeclaredMethod("draw",android.graphics.Canvas::class.java)}.getOrNull() ?: return
        MaterialHookDomains.card.hook(module,draw).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:sheet-native-fill-rebind").intercept { chain ->
                val panel=chain.thisObject as? ViewGroup
                if(panel!=null) owners[panel]?.repairIfNativeChanged()
                chain.proceed()
            }
    }
    fun bind(panel: ViewGroup) {
        if (owners.containsKey(panel)) return
        val watch=Watch(panel)
        owners[panel]=watch
        panel.addOnAttachStateChangeListener(watch)
        if(panel.isAttachedToWindow) watch.onViewAttachedToWindow(panel)
    }
    fun clear() {
        owners.toMap().forEach { (panel,w) -> panel.removeOnAttachStateChangeListener(w); w.onViewDetachedFromWindow(panel) }
        owners.clear()
        editorCovers.clear()
    }

    private class Watch(panel: ViewGroup) : View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
        private val ref=WeakReference(panel)
        private val states=WeakHashMap<View, SheetSurface>()
        private val tabs=WeakHashMap<View, SheetTabAccent.Saved>()
        private var content: ViewGroup?=null
        private var observer: ViewTreeObserver?=null
        private var locked=false
        private var nativeDirty=false
        private var reported: String?=null
        private fun report(message:String) {
            if(reported!=message) { reported=message; runCatching { HookRuntime.module().log(android.util.Log.DEBUG,"HyperBackgroundSheets",message) } }
        }
        private var firstFrame: ViewTreeObserver.OnPreDrawListener?=null
        override fun onViewAttachedToWindow(v: View) {
            val panel=ref.get() ?: return
            content=PopupLayoutBridge.child(panel,"miuix_bottom_sheet_container_view") as? ViewGroup ?: panel
            observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
            observer=panel.viewTreeObserver.also { it.addOnGlobalLayoutListener(this) }
            val listener=ViewTreeObserver.OnPreDrawListener {
                firstFrame?.let { l -> observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(l) }
                firstFrame=null
                refresh()
                true
            }
            firstFrame?.let { observer?.removeOnPreDrawListener(it) }
            firstFrame=listener
            observer?.addOnPreDrawListener(listener)
            if(panel.isLaidOut) refresh()
        }
        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
            firstFrame?.let { l -> observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(l) }
            firstFrame=null
            observer=null
            content=null
            reset()
        }
        private fun reset() {
            tabs.toMap().forEach { (v,s) -> if(v.background===s.copy) v.background=s.original }; tabs.clear()
            val copy=states.toMap()
            states.clear()
            copy.forEach { (v,s) -> s.restore(v) }
        }
        override fun onGlobalLayout() { refresh() }
        fun hasSurface(panel: ViewGroup) = states[panel]?.isCurrent(panel) == true
        fun markNativeChanged() { nativeDirty=true }
        fun repairIfNativeChanged() {
            val panel=ref.get() ?: return
            val state=states[panel]
            if(nativeDirty || state!=null && panel.background!==state.replacement) refresh()
        }
        fun refresh() {
            val panel=ref.get() ?: return
            if (locked || !panel.isAttachedToWindow || panel.width<=0) return
            locked=true
            val dirty=nativeDirty
            nativeDirty=false
            try {
                val p=palette.forContext(panel.context)
                if (!MaterialHookDomains.card.isActive || !p.enabledFor(HookRuntime.targetPackage, ComponentKeys.BOTTOM_SHEET)) {
                    report("Verified sheet route disabled: mode="+p.mode)
                    reset(); return
                }
                val present=HashSet<View>()
                val activeTabs=HashSet<View>()
                fun paint(v: View, radius: Float, cover: Boolean=false): Boolean {
                    present.add(v)
                    val old=states[v]
                    if(old!=null && old.isCurrent(v) && old.palette==p && old.isCover==cover && (v!==panel || !dirty)) return true
                    if(old!=null) states.remove(v)?.restore(v)
                    // Finish any earlier generic lease before accepting its old background as
                    // native. Otherwise its next restore could switch off our native material.
                    com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks.yieldToSheet(v)
                    val next=if(cover) SheetSurface.clearCover(v,p) else if(v===panel) SheetSurface.apply(v,p,radius) else SheetSurface.applyInner(v,p)
                    if(next!=null) states[v]=next
                    return next!=null
                }
                if(!paint(panel, radius(panel))) { report("Verified sheet renderer unavailable: mode="+p.mode); reset(); return }
                report("Verified sheet material applied: mode="+p.mode)
                val contentRoot=content ?: return
                // A native sheet often contains one full-size neutral Fragment root over its own
                // surface. Clear only that immediate cover, never editors, header buttons or scrims.
                var branch: ViewGroup=contentRoot
                for (level in 0 until 6) {
                    if (branch.childCount!=1) break
                    val v=branch.getChildAt(0) as? ViewGroup ?: break
                    if(v is HorizontalScrollView || v.isClickable || v.isFocusable || v.layoutParams.width!=ViewGroup.LayoutParams.MATCH_PARENT ||
                        v.layoutParams.height!=ViewGroup.LayoutParams.MATCH_PARENT) break
                    val color=(v.background as? ColorDrawable)?.color
                    if(states[v]?.isCover==true || (color!=null && PopupLayoutPolicy.plainCover(color))) paint(v,0f,true)
                    // Stop once this branch becomes an actual scrollable/content surface.
                    if(v.isScrollContainer || v.clipToOutline) break
                    branch=v
                }
                // A native fragment wrapper may have multiple siblings or a focusable
                // outer root. Registered editor cover layout is stronger evidence than
                // those generic structural exclusions. Still require the sheet ancestry.
                for(cover in editorCovers.keys.toList()) {
                    if(!belongs(cover,panel) || !cover.isAttachedToWindow) continue
                    val color=(cover.background as? ColorDrawable)?.color
                    if((states[cover]?.isCover==true || color!=null && PopupLayoutPolicy.plainCover(color)) &&
                       (cover.layoutParams?.width==ViewGroup.LayoutParams.MATCH_PARENT || cover.width>=panel.width*.7f))
                        paint(cover,0f,true)
                }
                var budget=280
                val minHeight=(48*panel.resources.displayMetrics.density).toInt()
                fun visit(v: View,depth: Int) {
                    if (--budget<0 || depth>14 || v.visibility!=View.VISIBLE || v !is ViewGroup) return
                    if(v is HorizontalScrollView && v.javaClass.name.contains("FilterSortView")) {
                        // Keep the entire native track untouched. The enclosing neutral editor
                        // root can cover the sheet even when there are several children.
                        var parent=v.parent as? ViewGroup
                        while(parent!=null && parent!==contentRoot && parent!==panel) {
                            val cover=parent
                            val color=(cover.background as? ColorDrawable)?.color
                            if(!cover.isClickable && !cover.isFocusable && !cover.clipToOutline &&
                                (states[cover]?.isCover==true || color!=null && PopupLayoutPolicy.plainCover(color)) &&
                                cover.width>=panel.width*0.7f && cover.height>=maxOf(minHeight.toFloat(),panel.height*0.35f)) paint(cover,0f,true)
                            parent=cover.parent as? ViewGroup
                        }
                        // Native FilterSortView2 has a layout row; some versions insert one
                        // extra strip. Verify the actual TabView subclass and never repaint track.
                        fun buttons(group: ViewGroup, depth: Int) {
                            if(depth>3) return
                            for(j in 0 until group.childCount) {
                                val tab=group.getChildAt(j)
                                val type=tab.javaClass
                                if(type.name.contains("FilterSortView") && type.simpleName=="TabView" ||
                                    type.superclass?.name?.endsWith("FilterSortView2\$TabView")==true) {
                                    activeTabs.add(tab)
                                    val old=tabs[tab]
                                    if(old!=null && old.copy===tab.background && old.palette==p) continue
                                    tabs.remove(tab)
                                    if(old!=null && old.copy===tab.background) tab.background=old.original
                                    SheetTabAccent.apply(tab,p)?.let { tabs[tab]=it }
                                } else if(tab is ViewGroup) buttons(tab,depth+1)
                            }
                        }
                        buttons(v,0)
                        return
                    }
                    val cardRadius=if(v !in present && v!==panel && v!==contentRoot) SheetNativeCardFill.radius(v) else null
                    if (v !in present && v!==panel && v!==contentRoot && (v.clipToOutline || cardRadius!=null) && !v.isClickable && !v.isFocusable &&
                        !v.isScrollContainer && v.childCount>0) {
                        val r=cardRadius ?: radius(v); val native=v.background
                        if((states[v]?.isCover==false ||cardRadius!=null ||native is ColorDrawable || native is GradientDrawable && !native.isStateful) &&
                           PopupLayoutPolicy.isCard(v.width,panel.width,v.height,minHeight,r)) {
                            paint(v,r); return
                        }
                    }
                    for(i in 0 until v.childCount) visit(v.getChildAt(i),depth+1)
                }
                visit(contentRoot,0)
                for(v in tabs.keys.toList()) if(v !in activeTabs) tabs.remove(v)?.let { if(v.background===it.copy) v.background=it.original }
                for(v in states.keys.toList()) if(v !in present) states.remove(v)?.restore(v)
            } finally { locked=false }
        }
        private fun radius(v: View): Float = runCatching {
            val o=Outline()
            v.outlineProvider?.getOutline(v,o)
            o.radius.coerceAtLeast(0f).takeIf { it>0 } ?: (v.background as? GradientDrawable)?.cornerRadius ?: 0f
        }.getOrDefault(0f)
    }
}
