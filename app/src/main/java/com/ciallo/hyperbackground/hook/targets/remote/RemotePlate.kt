package com.ciallo.hyperbackground.hook.targets.remote

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.materials.render.*

/** A single draw owner for each plate. Insets exist only in this Canvas, never in native layout. */
internal class RemotePlate(private val host:View, private val palette:DynamicMaterialPalette,
    private val pill:Boolean, private val inset:Float, private val samplingReady:Boolean=true):Drawable(){
    private val dark=!palette.darkFollowsLight &&
        host.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val frost=if(dark)palette.darkFrost else palette.lightFrost
    private val base=if(dark)palette.dark else palette.light
    private val density=host.resources.displayMetrics.density
    private val rect=RectF()
    private val path=Path()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=if(palette.mode==CARD_BACKGROUND_COLOR)base else frost}
    private val config=if(dark)palette.darkGlass else palette.lightGlass
    // Never activate blur on the actual host: it would create a second full-size glass layer.
    private val glass=if(palette.mode==CARD_BACKGROUND_SOFT_GLASS && samplingReady && BionicsGlassMaterial.isBionicsActive(host.context))
        BionicsGlassMaterial.glassApi?.let{GlassNode(host.context,it)} else null
    private val liquid=if(palette.mode==CARD_BACKGROUND_LIQUID)
        LiquidCardDrawable(host,if(dark)palette.darkLiquidGlass else palette.lightLiquidGlass,0f) else null
    private val fallback=if(palette.mode==CARD_BACKGROUND_FROST || palette.mode==CARD_BACKGROUND_SOFT_GLASS && samplingReady)
        DynamicFrostDrawable(host.context){}.apply{
            configure(frost,if(dark)palette.darkBlur else palette.lightBlur,density);bindHost(host)
        } else null
    private var glassFailed=false
    var lastRoute="none"; private set
    init { if(glass!=null) HyperLightSource.watch(host,config.syncHyperLight){it.invalidate()} }
    override fun draw(canvas:Canvas){
        rect.set(bounds);rect.inset(inset,inset)
        if(rect.isEmpty)return
        val radius=if(pill)minOf(rect.width(),rect.height())*.5f else
            palette.cardCorners.resolvePx(density,rect.width(),rect.height(),true).takeIf{it>=0} ?:20*density
        path.reset();path.addRoundRect(rect,radius,radius,Path.Direction.CW)
        if(liquid!=null){
            lastRoute="liquid"
            liquid.updateCornerRadius(radius)
            liquid.beginFrame()
            try{liquid.drawGroup(canvas,rect,path)}finally{liquid.endFrame()}
            return
        }
        if(glass!=null && canvas.isHardwareAccelerated && !glassFailed){
            try{
                glass.draw(canvas,rect,path,config,density,DynamicSoftGlassDrawable.materialTintColor(frost,config),
                    radius,true,true)
                lastRoute="soft-glass"
                return
            }catch(_:Throwable){glassFailed=true;glass.clear()}
        }
        if(fallback!=null){
            lastRoute=if(glassFailed)"frost-fallback" else "frost"
            fallback.beginFrame()
            try{fallback.drawGroup(canvas,rect,path)}finally{fallback.endFrame()}
        }else { if(palette.mode==CARD_BACKGROUND_SOFT_GLASS){
                lastRoute="sampling-unavailable-tint";paint.color=DynamicSoftGlassDrawable.materialTintColor(frost,config)
            }else lastRoute="color"; canvas.drawPath(path,paint) }
    }
    fun dispose(){
        liquid?.dispose();glass?.clear();fallback?.dispose()
        if(glass!=null)HyperLightSource.watch(host,false)
    }
    override fun getOpacity()=PixelFormat.TRANSLUCENT
    override fun setAlpha(alpha:Int){paint.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
}
