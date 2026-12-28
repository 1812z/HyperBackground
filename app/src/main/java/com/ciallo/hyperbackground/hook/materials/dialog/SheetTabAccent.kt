package com.ciallo.hyperbackground.hook.materials.dialog

import android.graphics.Color
import android.content.res.Configuration
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import com.ciallo.hyperbackground.hook.materials.card.CardAccentPolicy

/** Only tint the selected state's own colored shape. Preserve state order, ripple and unselected fill. */
internal object SheetTabAccent {
    data class Saved(val original: Drawable, val copy: Drawable,val palette: DynamicMaterialPalette)
    fun apply(tab: View, p: DynamicMaterialPalette): Saved? {
        val night=tab.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val original=tab.background as? StateListDrawable ?: return null
        val copy=original.constantState?.newDrawable(tab.resources,tab.context.theme)?.mutate() as? StateListDrawable ?: return null
        val indexes=(0 until copy.stateCount).filter { i ->
            copy.getStateSet(i).any { it==android.R.attr.state_activated || it==android.R.attr.state_selected }
        }
        val picked=indexes.singleOrNull() ?: return null
        val selected=copy.getStateDrawable(picked) ?: return null
        val shape=when(selected) {
            is GradientDrawable -> selected
            else -> runCatching { selected.javaClass.getMethod("getChildDrawable").invoke(selected) as? GradientDrawable }.getOrNull()
        } ?: return null
        val colors=shape.color ?: return null
        if(colors.isStateful || shape.shape!=GradientDrawable.RECTANGLE) return null
        val color=colors.defaultColor
        if(Color.alpha(color)==0) return null
        val emphasized=CardAccentPolicy.matches(color,color,null)
        if (emphasized && !p.preserveCardAccent) return null
        // Only the selector's active button shape is translucent; its track stays native and
        // its selected/unselected states, rounded shape, foreground and OEM animation survive.
        shape.setColor(if (emphasized) CardAccentPolicy.connectedTint(color,255,night)
            else (color and 0x00ffffff) or (CardAccentPolicy.scaleAlpha(Color.alpha(color),140) shl 24))
        tab.background=copy
        return Saved(original,copy,p)
    }
}
