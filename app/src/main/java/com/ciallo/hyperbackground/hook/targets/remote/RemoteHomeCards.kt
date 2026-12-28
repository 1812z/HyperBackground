package com.ciallo.hyperbackground.hook.targets.remote

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import java.util.WeakHashMap

/**
 * The native home adapter rebuilds its items in Fragment.onResume and calls
 * notifyDataSetChanged. Its card is a standalone rounded LinearLayout, not a decorated
 * preference-group row. Register it from XML identity before attach, even at measured size 0,
 * so an animated returning/recycled holder cannot spend a frame in the generic size fallback.
 * No obfuscated Fragment/Adapter class or lifecycle lambda is needed.
 */
internal object RemoteHomeCards {
    private val cards=WeakHashMap<View,Unit>()
    private var reported=false
    private val listener=object:View.OnAttachStateChangeListener, View.OnLayoutChangeListener{
        override fun onViewAttachedToWindow(v:View){StandaloneCardHooks.registerBoundCard(v)}
        override fun onViewDetachedFromWindow(v:View){} // Generic owner handles the native material lease.
        override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){
            if(v.isAttachedToWindow)StandaloneCardHooks.registerBoundCard(v)
        }
    }
    fun matchesLayout(inflater:android.view.LayoutInflater,id:Int):Boolean =
        id!=0 && id==inflater.context.resources.getIdentifier("miui_home_controller_list_item","layout",RemotePanelMaterials.PACKAGE)

    fun register(view:View){
        if(cards.containsKey(view))return
        if(view !is LinearLayout || !nativeShape(view) || !structure(view))return
        cards[view]=Unit
        if(!reported){reported=true;com.ciallo.hyperbackground.hook.runtime.HookRuntime.log("[HyperBackground] Remote home native card pre-bound: miui_home_controller_list_item")}
        // Explicit registration bypasses the measured-size heuristic. It is retained
        // across temporary RecyclerView detaches and does not replace the shared renderer.
        StandaloneCardHooks.registerBoundCard(view)
        view.addOnAttachStateChangeListener(listener)
        view.addOnLayoutChangeListener(listener)
    }
    private fun nativeShape(view:View):Boolean{
        val bg=view.background as? GradientDrawable ?:return false
        return bg.shape==GradientDrawable.RECTANGLE &&
            (bg.cornerRadius>0f || bg.cornerRadii?.any{it>0f}==true)
    }
    private fun structure(view:View):Boolean {
        val r=view.resources
        fun child(name:String):View?=r.getIdentifier(name,"id",RemotePanelMaterials.PACKAGE)
            .takeIf{it!=0}?.let{view.findViewById(it)}
        val up=child("up_layout") as? RelativeLayout ?:return false
        val down=child("down_layout") as? RelativeLayout ?:return false
        val icon=child("device_icon") as? ImageView ?:return false
        val title=child("title") as? TextView ?:return false
        return up.parent===view && down.parent===view && icon.parent===up &&
            generateSequence(title.parent as? View){it.parent as? View}.take(3).any{it===down}
    }
    fun registerExisting(decor:View){
        if(decor.context.packageName!=RemotePanelMaterials.PACKAGE)return
        fun walk(v:View,depth:Int){
            if(depth>16)return
            if(v is LinearLayout && nativeShape(v) && structure(v)){register(v);return}
            if(v is ViewGroup)for(i in 0 until v.childCount)walk(v.getChildAt(i),depth+1)
        }
        walk(decor,0)
    }
    fun refresh(){cards.keys.toList().filter{it.isAttachedToWindow}.forEach{StandaloneCardHooks.registerBoundCard(it)}}
    fun disable(){
        cards.keys.toList().forEach{
            it.removeOnAttachStateChangeListener(listener);it.removeOnLayoutChangeListener(listener)
            StandaloneCardHooks.releaseBoundCard(it)
        }
        cards.clear();reported=false
    }
}
