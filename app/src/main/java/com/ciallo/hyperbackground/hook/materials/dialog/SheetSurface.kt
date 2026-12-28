package com.ciallo.hyperbackground.hook.materials.dialog

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.card.CardAccentPolicy
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable

/** No window/scrim/outline or input changes. Each surface owns precisely one reversible background. */
internal class SheetSurface private constructor(
    private val original: Drawable?, val replacement: Drawable, private val mode: Int,
    val palette: DynamicMaterialPalette, private val acquiredPass: Boolean=false,
    val isCover:Boolean=false,
    private val nativeCard:SheetNativeCardFill.Lease?=null,
) {
    fun isCurrent(v:View):Boolean = v.background===replacement && (nativeCard?.current(v) ?: true)
    fun restore(v: View) {
        if(nativeCard!=null) { if(v.background===replacement)nativeCard.restore(v);return }
        when (mode) {
            CARD_BACKGROUND_SOFT_GLASS -> DynamicSoftGlassDrawable.clearFromView(v)
            CARD_BACKGROUND_FROST -> DynamicFrostDrawable.clearFromView(v)
            CARD_BACKGROUND_LIQUID -> (replacement as? LiquidCardDrawable)?.dispose()
        }
        if (acquiredPass) setPass(v, false)
        if (v.background === replacement) setBackground(v, original)
    }
    companion object {
        private fun setBackground(v: View, drawable: Drawable?) {
            val s=v.paddingStart; val t=v.paddingTop; val e=v.paddingEnd; val b=v.paddingBottom
            v.background = drawable
            if (s!=v.paddingStart || t!=v.paddingTop || e!=v.paddingEnd || b!=v.paddingBottom)
                v.setPaddingRelative(s,t,e,b)
        }
        fun clearCover(v: View,p: DynamicMaterialPalette): SheetSurface {
            val original=v.background
            val empty=ColorDrawable(Color.TRANSPARENT)
            setBackground(v,empty)
            return SheetSurface(original,empty,-1,p,isCover=true)
        }
        private fun shapeFill(v: View, original: Drawable?, radius: Float, color: Int, primary: Boolean): GradientDrawable =
            ((original as? GradientDrawable)?.constantState?.newDrawable(v.resources,v.context.theme)?.mutate()
                as? GradientDrawable ?: GradientDrawable().apply { cornerRadius=if(primary && v.clipToOutline) 0f else radius })
                .apply { setColor(color) }

        /** A sheet has exactly one sampled backdrop. Inner groups retain their rounded
         * tinted fill and semantic accents, not a second blur/refraction of the first. */
        fun applyInner(v: View,p: DynamicMaterialPalette): SheetSurface? {
            val original=v.background ?: return null
            val night=(v.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
            val dark=night && !p.darkFollowsLight
            val frost=if(dark)p.darkFrost else p.lightFrost
            val glass=if(dark)p.darkGlass else p.lightGlass
            val liquid=if(dark)p.darkLiquidGlass else p.lightLiquidGlass
            val configured=when(p.mode) {
                CARD_BACKGROUND_COLOR -> if(dark)p.dark else p.light
                CARD_BACKGROUND_FROST -> frost
                CARD_BACKGROUND_SOFT_GLASS -> DynamicSoftGlassDrawable.materialTintColor(frost,glass)
                CARD_BACKGROUND_LIQUID -> liquid.baseColorArgb
                else -> return null
            }
            fun transform(native:Int):Int {
                val accent=p.preserveCardAccent && CardAccentPolicy.matches(native,native,null)
                val target=if(accent) CardAccentPolicy.connectedTint(native,255,night)
                    else if(p.mode==CARD_BACKGROUND_COLOR)configured else SheetTintPolicy.innerTint(configured)
                return SheetTintPolicy.nativeAlpha(native,target)
            }
            if(SheetNativeCardFill.radius(v)!=null) {
                // Do not replace RoundRectDrawable, setRadius or the View outline. The card
                // keeps its own 20dp (or whichever value the host actually configured).
                val lease=SheetNativeCardFill.apply(v,::transform) ?: return null
                return SheetSurface(original,original,-1,p,nativeCard=lease)
            }
            // Clone the exact native background geometry; modify only its fill's alpha and
            // never synthesize a rounded rectangle from a prior/outer material outline.
            val clone=runCatching {
                original.constantState?.newDrawable(v.resources,v.context.theme)?.mutate()
            }.getOrNull()
            val replacement=when(original) {
                is ColorDrawable -> ((clone as? ColorDrawable)?.takeIf { it!==original }
                    ?: ColorDrawable(original.color)).apply { color=transform(original.color) }
                is GradientDrawable -> {
                    val copy=(clone as? GradientDrawable)?.takeIf { it!==original } ?: return null
                    val colors=original.color ?: return null
                    copy.setColor(SheetNativeCardFill.colors(colors,::transform) ?: return null)
                    copy
                }
                else -> return null
            }
            setBackground(v,replacement)
            return SheetSurface(original,replacement,-1,p)
        }
        fun apply(v: View, p: DynamicMaterialPalette, radius: Float): SheetSurface? {
            val original=v.background
            val density=v.resources.displayMetrics.density
            val dark=!p.darkFollowsLight && (v.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
            val frostColor=if(dark) p.darkFrost else p.lightFrost
            val base=if(dark) p.dark else p.light
            val glass=if(dark)p.darkGlass else p.lightGlass
            val fill: Drawable = when(p.mode) {
                CARD_BACKGROUND_LIQUID -> {
                    val sameActivity=activityWindow(v)
                    if (!v.isHardwareAccelerated || LiquidBackdrops.source(v,allowHostOverlay=sameActivity)==null) return null
                    LiquidCardDrawable(v, if(dark) p.darkLiquidGlass else p.lightLiquidGlass, radius,allowHostOverlay=sameActivity)
                }
                CARD_BACKGROUND_COLOR, CARD_BACKGROUND_FROST, CARD_BACKGROUND_SOFT_GLASS -> {
                    // Match ordinary cards: one background tint from the configured color,
                    // with the untinted shader. Do not additionally run shader RGB tint or
                    // inject a fixed theme layer on top of a dimmed scene.
                    val color=when(p.mode) {
                        CARD_BACKGROUND_COLOR -> base
                        CARD_BACKGROUND_FROST -> frostColor
                        else -> DynamicSoftGlassDrawable.materialTintColor(frostColor,glass)
                    }
                    shapeFill(v,original,radius,color,true)
                }
                else -> return null
            }
            var acquiredPass=false
            if (p.mode == CARD_BACKGROUND_SOFT_GLASS || p.mode == CARD_BACKGROUND_FROST) {
                if (!v.isHardwareAccelerated || !v.isAttachedToWindow) return null
                if (!activityWindow(v) && LiquidBackdrops.source(v)==null) {
                    if (!passAllowed(v)) return null
                    val before=pass(v) ?: return null
                    if (!before) {
                        if (!setPass(v,true)) return null
                        if (pass(v)!=true) { setPass(v,false); return null }
                        acquiredPass=true
                    }
                }
                // The ordinary card path intentionally installs its tint first so following
                // HyperLight can mute that exact Drawable. Installing after the shader would
                // put an independent fill back over the externally supplied material.
                setBackground(v,fill)
                val applied=if (p.mode==CARD_BACKGROUND_SOFT_GLASS)
                    DynamicSoftGlassDrawable.applyToView(v,glass,density)
                else DynamicFrostDrawable.applyToView(v,if(dark)p.darkBlur else p.lightBlur,density)
                if (!applied) {
                    if (p.mode==CARD_BACKGROUND_SOFT_GLASS) DynamicSoftGlassDrawable.clearFromView(v)
                    else DynamicFrostDrawable.clearFromView(v)
                    if (acquiredPass) setPass(v,false)
                    if(v.background===fill)setBackground(v,original)
                    return null
                }
            } else setBackground(v,fill)
            return SheetSurface(original,fill,p.mode,p,acquiredPass)
        }
        private fun passAllowed(v: View) = runCatching {
            View::class.java.getMethod("isPassWindowBlurWhitelisted",String::class.java).invoke(v,v.context.packageName)==true
        }.getOrDefault(false)
        private fun pass(v: View) = runCatching {
            View::class.java.getMethod("getPassWindowBlurEnabled").invoke(v) as? Boolean
        }.getOrNull()
        private fun setPass(v: View, value: Boolean) = runCatching {
            View::class.java.getMethod("setPassWindowBlurEnabled",Boolean::class.javaPrimitiveType).invoke(v,value)
            true
        }.getOrDefault(false)
        private fun activityWindow(v: View): Boolean {
            // Normal Activity windows draw their own app scene. The separate dialog/popup path
            // uses only the OEM allowlisted pass-through channel and restores its previous state.
            if (com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks.activeDecorViews().any { it.rootView===v.rootView }) return true
            var ctx=v.context
            val seen=HashSet<android.content.Context>()
            while(ctx is android.content.ContextWrapper && seen.add(ctx)) {
                if (ctx is android.app.Activity && ctx.window.decorView.rootView===v.rootView) return true
                ctx=ctx.baseContext
            }
            return false
        }
    }
}
