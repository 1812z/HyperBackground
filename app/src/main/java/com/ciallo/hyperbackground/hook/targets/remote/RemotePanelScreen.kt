package com.ciallo.hyperbackground.hook.targets.remote

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.ColorStateListDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.background.layer.GLOBAL_SESSION
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField

/** Only native rendering intercepts. Never substitute a View or a Drawable, or touch padding. */
internal class RemotePanelScreen(private val root:ViewGroup, private val header:ViewGroup?,
    private val grid:LinearLayout?, private val tv:Boolean=false):View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    private val plates=LinkedHashMap<View,RemotePlate>()
    private var lastPalette:DynamicMaterialPalette?=null
    private var sampling:RemoteSamplingLease?=null
    private val reported=HashSet<View>()
    private val clearedKeys=HashSet<View>()
    private val density get()=root.resources.displayMetrics.density

    fun start(){
        root.addOnAttachStateChangeListener(this);root.addOnLayoutChangeListener(this)
        fun releaseGeneric(v:View) {
            StandaloneCardHooks.releaseBoundCard(v)
            if(v is ViewGroup) for(i in 0 until v.childCount) releaseGeneric(v.getChildAt(i))
        }
        releaseGeneric(root);schedule()
    }
    fun stop(){root.removeOnAttachStateChangeListener(this);root.removeOnLayoutChangeListener(this);release()}
    override fun onViewAttachedToWindow(v:View){schedule()}
    override fun onViewDetachedFromWindow(v:View){release()}
    override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){schedule()}

    private fun nativeActivity():Activity?{
        var c=root.context
        while(c is ContextWrapper && c !is Activity)c=c.baseContext
        return (c as? Activity)?.takeIf{RemotePanelMaterials.isPanelActivity(it)}
    }
    private fun ready()=(nativeActivity()?.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession)?.media?.isReady==true
    fun schedule(){
        if(!root.isAttachedToWindow)return
        val p=DynamicCardBackgroundHook.palette.forContext(root.context)
        val active=!tv && ready() && p.enabledFor(RemotePanelMaterials.PACKAGE,ComponentKeys.GROUP_CARD) &&
            when(p.mode){
                CARD_BACKGROUND_LIQUID -> LiquidBackdrops.source(root)!=null
                CARD_BACKGROUND_SOFT_GLASS -> BionicsGlassMaterial.isBionicsActive(root.context)
                CARD_BACKGROUND_FROST,CARD_BACKGROUND_COLOR -> true
                else -> false
            }
        if(!active){if(plates.isNotEmpty())release();return}
        if(lastPalette==p && plates.isNotEmpty())return
        release()
        if(p.mode==CARD_BACKGROUND_SOFT_GLASS){
            sampling=RemoteSamplingLease.acquire(root)
            if(sampling==null)HookRuntime.log("[HyperBackground] Remote sampling carrier unavailable; using tint only")
        }
        val samplingReady=p.mode!=CARD_BACKGROUND_SOFT_GLASS || sampling!=null
        header?.let{plates[it]=RemotePlate(it,p,false,6*density,samplingReady)}
        grid?.let{plates[it]=RemotePlate(it,p,false,6*density,samplingReady)}
        lastPalette=p
        invalidateBackgroundOwners()
    }
    fun draw(view:ViewGroup,canvas:Canvas){
        val plate=plates[view] ?: return
        if(view.width<=0 || view.height<=0 || !canvas.isHardwareAccelerated)return
        try {
            plate.setBounds(0,0,view.width,view.height)
            plate.draw(canvas)
            if(reported.add(view))HookRuntime.log("[HyperBackground] Remote panel native draw class=${view.javaClass.simpleName} size=${view.width}x${view.height} mode=${lastPalette?.mode} route=${plate.lastRoute}")
        }catch(error:Throwable){
            HookRuntime.log("[HyperBackground] Remote plate render failed: ${error.javaClass.simpleName}")
            release()
        }
    }
    private fun neutral(c:Int):Boolean {
        if(Color.alpha(c)!=255)return false
        val max=maxOf(Color.red(c),Color.green(c),Color.blue(c))
        val min=minOf(Color.red(c),Color.green(c),Color.blue(c))
        return max-min<12 && (max<65 || min>218)
    }
    private fun neutralColor(d:Drawable?,view:View):Int?=when(d){
        is ColorDrawable -> d.color
        is ColorStateListDrawable -> d.colorStateList.let{it.getColorForState(view.drawableState,it.defaultColor)}
        // A neutral solid fill is safe; shapes with gradients, icons, or outlines aren't.
        is GradientDrawable -> d.color?.takeUnless{it.isStateful}?.defaultColor
        else -> null
    }
    private fun idName(view:View):String=runCatching{view.resources.getResourceEntryName(view.id)}.getOrDefault("")
    private fun commandKey(view:View)=idName(view).let{it.startsWith("ac_command_") ||
        it.startsWith("acl_command_") || it.startsWith("wh_command_") || it=="command_power" ||
        it.startsWith("fan_command_") || (it.startsWith("btn_") && it.length>4 && it.substring(4).all(Char::isDigit))}
    private fun belongsToGrid(view:View):Boolean{
        val keys=grid ?:return false
        var p:View?=view.parent as? View
        while(p!=null && p!==keys && p!==root)p=p.parent as? View
        return p===keys
    }
    fun suppress(view:View,drawable:Drawable,canvas:Canvas):Boolean{
        if(!canvas.isHardwareAccelerated || view.background!==drawable || plates.isEmpty())return false
        if(view===header || view===grid)return neutralColor(drawable,view)?.let(::neutral)==true
        if(!belongsToGrid(view))return false
        if(view is LinearLayout && drawable is ColorDrawable && neutral(drawable.color))return true
        // Unsupported AC commands (e.g. Gree sleep) share the normal idle fill.
        // A dedicated disabled state remains visible via the identity check below.
        if(!commandKey(view) || view.isPressed)return false
        val selector=drawable as? StateListDrawable ?:return false
        val n=selector.stateCount
        if(n !in 2..10 || selector.getStateSet(n-1).isNotEmpty() ||
            (0 until n).none{android.R.attr.state_pressed in selector.getStateSet(it)})return false
        val nativeIdle=selector.getStateDrawable(n-1) ?:return false
        // The XML selector has a single default white state. Force-dark may make it appear
        // #1c1c1c at render time; the actual source may still report #FFFFFFFF. Never infer
        // pressed or disabled from pixels, verify the exact native default state identity.
        val color=neutralColor(nativeIdle,view) ?:return false
        val skip=selector.current===nativeIdle && neutral(color)
        if(skip && clearedKeys.add(view))
            HookRuntime.log("[HyperBackground] Remote idle key cleared id=${idName(view)} fill=${Integer.toHexString(color)}")
        return skip
    }
    private fun invalidateBackgroundOwners(){
        header?.invalidate()
        val keys=grid ?:return
        keys.invalidate()
        // Parent invalidation alone reuses old child display lists. Re-record only the
        // verified button/row backgrounds once when the material becomes ready or is removed.
        fun walk(v:View){
            if(commandKey(v) || v is LinearLayout)v.invalidate()
            if(v is ViewGroup)for(i in 0 until v.childCount)walk(v.getChildAt(i))
        }
        walk(keys)
    }
    private fun release(){
        plates.values.forEach{it.dispose()}
        sampling?.release();sampling=null
        plates.clear();reported.clear();clearedKeys.clear();lastPalette=null
        invalidateBackgroundOwners()
    }
}
