package com.ciallo.hyperbackground.hook.materials.card

import com.ciallo.hyperbackground.hook.materials.glow.CardTouchGlow

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains

import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewOutlineProvider
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.installCardOutline
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.requestedRadius
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.restoreCardOutline
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.palette
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks.withStandaloneWrite
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import java.util.Collections
import java.util.WeakHashMap

internal object CustomCardMaterials {
    /** True when the exact custom card is owned by the new material router. */
    private const val CUSTOM_MATERIAL_NONE = 0
    private const val CUSTOM_MATERIAL_FLAT = 1
    private const val CUSTOM_MATERIAL_FROST = 2
    private const val CUSTOM_MATERIAL_GLASS = 3
    private const val CUSTOM_MATERIAL_TRANSPARENT = 4

    internal class CustomCardSpec(
        var cornerRadiusPx: Float,
        var rippleColor: Int?,
    ) {
        var outlineProvider: ViewOutlineProvider? = null
        var originalClipping = false
        var outlineInstalled = false
        var outlineListener: View.OnLayoutChangeListener? = null
        var liquid: LiquidCardDrawable? = null
        var material = CUSTOM_MATERIAL_NONE
        var signature = -1
        var attachPending = false
        var attachListener: View.OnAttachStateChangeListener? = null
    }

    private val customCards = Collections.synchronizedMap(WeakHashMap<View, CustomCardSpec>())

    fun clearForDisable() {
        val views = synchronized(customCards) { customCards.keys.toList() }
        views.forEach { view -> runCatching { clearCustomCardMaterial(view) } }
        // Keep only weak view-to-spec entries. Existing device cards can reapply immediately
        // on enable instead of requiring their parent Activity to be rebuilt.
    }

    fun refresh() {
        val custom = synchronized(customCards) { customCards.entries.map { it.key to it.value } }
        for ((view, spec) in custom) {
            applyCustomCardMaterial(view, spec.cornerRadiusPx, spec.rippleColor)
        }
    }

    /**
     * 自绘「我的设备」卡片（样式 1/2/3，无资源 id，走不了 standalone 路由）的材质接管。
     * 回退链：柔光玻璃 → 磨砂 → 纯色 → 透明；开关关闭或材质全部不可用时卡面直接透明，
     * 不保留任何写死兜底色。可在构造/refresh（含 PreDraw 每帧）中反复调用，签名一致时短路。
     */
    fun applyCustomCardMaterial(view: View, cornerRadiusPx: Float, rippleColor: Int? = null) {
        val colors = palette.forContext(view.context)
        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val spec = synchronized(customCards) {
            customCards.getOrPut(view) { CustomCardSpec(cornerRadiusPx, rippleColor) }.apply {
                if (this.cornerRadiusPx != cornerRadiusPx || this.rippleColor != rippleColor) signature = -1
                this.cornerRadiusPx = cornerRadiusPx
                this.rippleColor = rippleColor
            }
        }
        if (!MaterialHookDomains.card.isActive || !colors.enabledFor(HookRuntime.targetPackage)) {
            clearCustomCardMaterial(view)
            return
        }
        if (!view.isAttachedToWindow) {
            // enforce/addView 先于挂载：先保持透明，attach 后重新走一遍。
            if (!spec.attachPending) {
                restoreCardOutline(view, spec)
                spec.attachPending = true
                spec.material = CUSTOM_MATERIAL_TRANSPARENT
                spec.signature = -1
                setCustomCardBackground(view, null)
                val token = MaterialHookDomains.card.generation
                val listener = object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        spec.attachPending = false
                        spec.attachListener = null
                        if (MaterialHookDomains.card.isCurrent(token)) {
                            applyCustomCardMaterial(v, spec.cornerRadiusPx, spec.rippleColor)
                        }
                    }

                    override fun onViewDetachedFromWindow(v: View) {}
                }
                spec.attachListener = listener
                view.addOnAttachStateChangeListener(listener)
            }
            return
        }
        val signature = colors.hashCode() * 2 + if (night) 1 else 0
        if (spec.signature == signature && spec.material != CUSTOM_MATERIAL_NONE &&
            spec.material != CUSTOM_MATERIAL_TRANSPARENT
        ) {
            return
        }
        spec.signature = signature
        spec.liquid?.dispose(); spec.liquid = null
        CardTouchGlow.unbind(view)
        val dark = night && !colors.darkFollowsLight
        val density = view.resources.displayMetrics.density
        // Keep the supplied radius in spec for native restoration on disable; only this
        // verified card's actual material and press mask use the selected override.
        val effectiveCorner = if (colors.mode == CARD_BACKGROUND_LIQUID || colors.mode == CARD_BACKGROUND_SOFT_GLASS)
            requestedRadius(view, cornerRadiusPx, colors.cardCorners) else cornerRadiusPx
        if (colors.mode == CARD_BACKGROUND_LIQUID) {
            if (spec.material == CUSTOM_MATERIAL_GLASS) DynamicSoftGlassDrawable.clearFromView(view)
            if (spec.material == CUSTOM_MATERIAL_FROST) DynamicFrostDrawable.clearFromView(view)
            val lens = LiquidCardDrawable(view, if (dark) colors.darkLiquidGlass else colors.lightLiquidGlass, effectiveCorner)
            spec.liquid = lens
            setCustomCardBackground(view, if (rippleColor == null) lens else
                RippleDrawable(ColorStateList.valueOf(rippleColor), lens, roundedCardFill(-1, effectiveCorner, null)))
            installCardOutline(view, spec, effectiveCorner)
            spec.material = CUSTOM_MATERIAL_FLAT
            return
        }
        val frostColor = if (dark) colors.darkFrost else colors.lightFrost
        // 1) 柔光玻璃（Bionics API + 系统开关齐备才尝试）
        if (colors.mode == CARD_BACKGROUND_SOFT_GLASS &&
            DynamicSoftGlassDrawable.isBionicsActive(view.context)
        ) {
            val config = if (dark) colors.darkGlass else colors.lightGlass
            setCustomCardBackground(
                view,
                roundedCardFill(
                    DynamicSoftGlassDrawable.materialTintColor(frostColor, config),
                    effectiveCorner,
                    rippleColor,
                ),
            )
            if (withStandaloneWrite { DynamicSoftGlassDrawable.applyToView(view, config, density) }) {
                installCardOutline(view, spec, effectiveCorner)
                spec.material = CUSTOM_MATERIAL_GLASS
                if (config.touchGlow) CardTouchGlow.bind(view, config, radius = effectiveCorner)
                return
            }
            DynamicSoftGlassDrawable.clearFromView(view)
        }
        // 2) 磨砂（Gaussian blur）
        if (colors.mode != CARD_BACKGROUND_COLOR) {
            setCustomCardBackground(view, roundedCardFill(frostColor, effectiveCorner, rippleColor))
            if (withStandaloneWrite {
                    DynamicFrostDrawable.applyToView(
                        view,
                        if (dark) colors.darkBlur else colors.lightBlur,
                        density,
                    )
                }
            ) {
                installCardOutline(view, spec, effectiveCorner)
                spec.material = CUSTOM_MATERIAL_FROST
                return
            }
            DynamicFrostDrawable.clearFromView(view)
        }
        // 3) 纯色
        restoreCardOutline(view, spec)
        setCustomCardBackground(
            view,
            roundedCardFill(if (dark) colors.dark else colors.light, cornerRadiusPx, rippleColor),
        )
        spec.material = CUSTOM_MATERIAL_FLAT
    }

    /** 清掉模糊状态并把卡面置透明（开关关闭、切回自定义图、或材质不可用时）。幂等。 */
    fun clearCustomCardMaterial(view: View) {
        CardTouchGlow.unbind(view)
        val spec = synchronized(customCards) { customCards[view] } ?: return
        spec.liquid?.dispose(); spec.liquid = null
        spec.attachListener?.let(view::removeOnAttachStateChangeListener)
        spec.attachListener = null
        spec.attachPending = false
        restoreCardOutline(view, spec)
        if (spec.material == CUSTOM_MATERIAL_TRANSPARENT) return
        spec.material = CUSTOM_MATERIAL_TRANSPARENT
        spec.signature = -1
        DynamicSoftGlassDrawable.clearFromView(view)
        DynamicFrostDrawable.clearFromView(view)
        setCustomCardBackground(view, null)
    }

    /** Target adapters restore the original background after releasing their ownership. */
    internal fun releaseCustomCardMaterial(view: View) {
        clearCustomCardMaterial(view)
        synchronized(customCards) { customCards.remove(view) }
    }

    private fun roundedCardFill(color: Int, cornerRadiusPx: Float, rippleColor: Int?): Drawable {
        val fill = GradientDrawable().apply {
            setColor(color)
            cornerRadius = cornerRadiusPx
        }
        if (rippleColor == null) return fill
        return RippleDrawable(ColorStateList.valueOf(rippleColor), fill, null)
    }

    private fun setCustomCardBackground(view: View, drawable: Drawable?) {
        withStandaloneWrite { view.background = drawable }
    }
}
