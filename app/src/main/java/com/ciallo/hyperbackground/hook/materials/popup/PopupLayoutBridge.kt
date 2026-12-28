package com.ciallo.hyperbackground.hook.materials.popup

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import java.lang.reflect.Modifier
import java.lang.ref.WeakReference
import android.widget.ListView
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.dialog.SheetMaterialOwner
import java.util.WeakHashMap
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule

/** Resolve the host's own MIUIX/Material XML, never a menu-item class, package or obfuscated symbol. */
internal object PopupLayoutBridge {
    private data class Layouts(val menus: Set<Int>, val sheets: Set<Int>, val covers: Set<Int>)
    private val ids = WeakHashMap<Resources, MutableMap<String, Layouts>>()
    private val menuOwners = WeakHashMap<View, Unit>()
    private val sameRoots=WeakHashMap<View,WeakReference<View>>()
    private val creators = WeakHashMap<Class<*>, Unit>()
    fun verifiedMenu(view: View): Boolean = menuOwners.containsKey(view)
    /** An in-decor popup is not a PopupWindow. Scope the same-window opt-in to a verified
     * MIUIX menu layout and a live Activity DecorView (never use a PopupDecorView). */
    fun sameActivityMenu(view: View): Boolean {
        if(!verifiedMenu(view) || !view.isAttachedToWindow) return false
        val root=view.rootView
        if(root.javaClass.name!="com.android.internal.policy.DecorView") return false
        val active= sameRoots[view]?.get()===root ||
            com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks.activeDecorViews().any { it.rootView===root }
        if(active && sameRoots[view]?.get()!==root) sameRoots[view]=WeakReference(root)
        return PopupLayoutPolicy.sameWindowMenu(true,true,true,active)
    }
    private val pending = WeakHashMap<View, View.OnAttachStateChangeListener>()
    fun clear() {
        pending.toMap().forEach { (v,l) -> l.onViewDetachedFromWindow(v); v.removeOnAttachStateChangeListener(l) }
        pending.clear()
        menuOwners.clear()
        sameRoots.clear()
        creators.clear()
        SheetMaterialOwner.clear()
    }
    fun install(module: XposedModule, enabled: () -> Boolean, surface: (View) -> Unit) {
        val inflate = LayoutInflater::class.java.getDeclaredMethod("inflate", Int::class.javaPrimitiveType,
            ViewGroup::class.java, Boolean::class.javaPrimitiveType)
        MaterialHookDomains.card.hook(module, inflate).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:popup-layout-owners").intercept { chain ->
                val inflater = chain.thisObject as? LayoutInflater
                val id = chain.getArg(0) as? Int
                if (id == null || inflater == null || !enabled() ||
                    android.os.Looper.myLooper() !== android.os.Looper.getMainLooper()) return@intercept chain.proceed()
                val context = inflater.context
                val layouts = ids.getOrPut(context.resources) { HashMap() }.getOrPut(context.packageName) {
                    fun resolve(names: Set<String>) = names.map {
                        context.resources.getIdentifier(it, "layout", context.packageName)
                    }.filter { it != 0 }.toSet()
                    Layouts(resolve(PopupLayoutPolicy.menuLayoutsFor(context.packageName)), resolve(PopupLayoutPolicy.sheets), resolve(PopupLayoutPolicy.sheetCovers))
                }
                val menu = id in layouts.menus
                val cover=id in layouts.covers
                if (!menu && id !in layouts.sheets && !cover) return@intercept chain.proceed()
                val parent = chain.getArg(1) as? ViewGroup
                val before = parent?.childCount ?: 0
                val result = chain.proceed()
                val root = if (chain.getArg(2) == true && parent != null)
                    parent.takeIf { it.childCount == before + 1 }?.getChildAt(before) else result as? View
                if (root != null) {
                    if (menu) {
                        // The effect belongs to the panel surrounding the OEM list, not its offset
                        // animation wrapper, ripple, shadow, modal scrim or any menu item.
                        val owner = child(root,"content_view") ?: root
                        if (owner is ViewGroup && owner.findViewById<View>(android.R.id.list) is ListView) {
                            menuOwners[owner]=Unit
                            whenAttached(owner,surface)
                            // This LayoutInflater overload is called from the real native
                            // PopupView constructor, even when its class/method names are
                            // obfuscated (Calendar currently does exactly that).
                            if(parent!=null && chain.getArg(2)==true) installNativeCreator(module,parent,surface)
                        }
                    } else if(cover) {
                        // Known editor Fragment root. Only a verified sheet may later clear
                        // this opaque cover; the fullscreen editor variant stays native.
                        if(root is ViewGroup) {
                            SheetMaterialOwner.registerCover(root)
                            whenAttached(root) { SheetMaterialOwner.refreshCover(it) }
                        }
                    } else {
                        val panel = child(root,"bottom_sheet_view") ?: child(root,"design_bottom_sheet")
                        if (panel is ViewGroup && child(root,"touch_outside") != null)
                            SheetMaterialOwner.bind(panel)
                    }
                }
                result
            }
    }
    private fun installNativeCreator(module: XposedModule,parent: ViewGroup,surface: (View)->Unit) {
        val type=parent.javaClass
        if(creators.put(type,Unit)!=null) return
        val content=runCatching { type.getMethod("getContentView") }.getOrNull()
            ?.takeIf { View::class.java.isAssignableFrom(it.returnType) } ?: return
        val anchor=runCatching { type.getMethod("getAnchor") }.getOrNull()
            ?.takeIf { View::class.java.isAssignableFrom(it.returnType) } ?: return
        val prepare=type.declaredMethods.singleOrNull { m ->
            Modifier.isPublic(m.modifiers) && !Modifier.isStatic(m.modifiers) &&
                m.returnType==Boolean::class.javaPrimitiveType &&
                m.parameterTypes.contentEquals(arrayOf(View::class.java))
        } ?: return
        runCatching {
            MaterialHookDomains.card.hook(module,prepare).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:popupview-verified-prepare").intercept { chain ->
                    val result=chain.proceed()
                    if(result==true) {
                        val view=runCatching { content.invoke(chain.thisObject) as? View }.getOrNull()
                        // Anchor/content must be the widget's actual getters, not fields guessed by name.
                        val target=runCatching { anchor.invoke(chain.thisObject) as? View }.getOrNull()
                        if(view!=null && verifiedMenu(view) && target!=null &&
                            (target===chain.getArg(0) || target.rootView===(chain.getArg(0) as? View)?.rootView)) {
                            MenuGlassHandoff.bind(module, chain.thisObject!!, target, view)
                            whenAttached(view,surface)
                        }
                    }
                    result
                }
        }
    }
    internal fun child(root: View, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", root.context.packageName)
        return if (id == 0) null else root.findViewById(id)
    }
    private fun whenAttached(view: View, callback: (View) -> Unit) {
        val token = MaterialHookDomains.card.generation
        if(pending.containsKey(view)) {
            // Native prepare can be called for an already attached popup after changing its material.
            if(view.isAttachedToWindow && MaterialHookDomains.card.isCurrent(token)) callback(view)
            return
        }
        val listener = object : View.OnAttachStateChangeListener {
            private var first: ViewTreeObserver.OnPreDrawListener?=null
            private var tree: ViewTreeObserver?=null
            override fun onViewAttachedToWindow(v: View) {
                if(!MaterialHookDomains.card.isCurrent(token)) return
                if (verifiedMenu(v) && PopupLayoutPolicy.leaveIndependentMenusNative(v.context.packageName) &&
                    v.rootView.javaClass.simpleName == "PopupDecorView") return
                callback(v)
                // Some popup frames have zero dimensions or are still in their native opening
                // alpha at attach. Bind once more before the first display-list recording.
                val observer=v.viewTreeObserver
                tree=observer
                var remaining=45
                val pre=ViewTreeObserver.OnPreDrawListener {
                    if(MaterialHookDomains.card.isCurrent(token)) callback(v)
                    // Native popup is initially invisible/alpha=0. Retry only while the real
                    // transition draws frames; never generate frames or borrow another window.
                    if (!MaterialHookDomains.card.isCurrent(token) ||
                        !verifiedMenu(v) || --remaining <= 0 || !DynamicPopupMaterialHook.awaitVerifiedLiquid(v)) {
                        first?.let { l -> if(observer.isAlive) observer.removeOnPreDrawListener(l) }
                        first=null;tree=null
                    }
                    true
                }
                first=pre
                observer.addOnPreDrawListener(pre)
            }
            override fun onViewDetachedFromWindow(v: View) {
                first?.let { l -> tree?.takeIf { it.isAlive }?.removeOnPreDrawListener(l) }
                first=null;tree=null
                sameRoots.remove(v)
                if(verifiedMenu(v)) DynamicPopupMaterialHook.releaseVerifiedMenu(v)
            }
        }
        pending[view] = listener
        view.addOnAttachStateChangeListener(listener)
        if(view.isAttachedToWindow) listener.onViewAttachedToWindow(view)
    }
}
