package com.ciallo.hyperbackground.hook.targets.settings.home

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object HomeTileAppearance {
    private class Saved(val h:Int,val left:Int,val top:Int,val right:Int,val bottom:Int,
        val bg: Drawable?, val padding:IntArray, val glass:Boolean, val paint:Boolean)
    private val saved = WeakHashMap<View,Saved>()
    fun apply(v:View, half:Boolean, column:Int, height:Int, paint:Boolean, ordinary:Boolean) {
        val lp = v.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val density = v.resources.displayMetrics.density
        fun px(dp:Int)=(dp*density).roundToInt()
        val glass = paint && MaterialHookDomains.card.isActive &&
            DynamicCardBackgroundHook.palette.forContext(v.context).enabledFor(HookRuntime.targetPackage)
        saved[v]=Saved(lp.height,lp.leftMargin,lp.topMargin,lp.rightMargin,lp.bottomMargin,v.background,
            intArrayOf(v.paddingLeft,v.paddingTop,v.paddingRight,v.paddingBottom),glass,paint)
        lp.height = HomeTileText.tileHeight(px(height),lp.height,ordinary)
        val left = column == (if (v.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else 0)
        lp.leftMargin += px(if (!half || left) 12 else 4)
        lp.rightMargin += px(if (!half || !left) 12 else 4)
        lp.topMargin += px(3); lp.bottomMargin += px(3)
        v.layoutParams=lp
        if (!paint) return
        val night=v.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val color=TypedValue().let { if(v.context.theme.resolveAttribute(android.R.attr.colorBackground,it,true) &&
            it.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) it.data else if(night) 0xff292929.toInt() else Color.WHITE }
        val radius = px(20).toFloat()
        val ripple = if(night) 0x33ffffff else 0x19000000
        if(glass) CustomCardMaterials.applyCustomCardMaterial(v,radius,ripple)
        else v.background=RippleDrawable(ColorStateList.valueOf(ripple),GradientDrawable().apply {
            cornerRadius=radius;setColor(color)
        },null)
        saved[v]?.padding?.let { v.setPadding(it[0],it[1],it[2],it[3]) }
        if (ordinary) HomeTileText.apply(v,half)
    }
    fun restore(v:View) {
        HomeTileText.restore(v)
        val old=saved.remove(v) ?: return
        if(old.glass) CustomCardMaterials.releaseCustomCardMaterial(v)
        if(old.paint) { v.background=old.bg; old.padding.let { v.setPadding(it[0],it[1],it[2],it[3]) } }
        (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.height=old.h;it.setMargins(old.left,old.top,old.right,old.bottom);v.layoutParams=it
        }
    }
}
