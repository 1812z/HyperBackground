package com.ciallo.hyperbackground.hook.targets.settings

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.appearance.LiquidGlassParams
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette

/** Settings' header uses a selector: one smooth fill, or that fill plus a pressed overlay.
 * MIUIX fades that selector's alpha to zero during floating-mode transitions. Keep that alpha
 * on the original fill (including for restoration); do not fade the independent lens with it.
 */
internal object SettingsHomeSearchLiquid {
    private class Surface(
        val native: StateListDrawable, val lens: LiquidCardDrawable, val params: LiquidGlassParams,
        private val press: Drawable, private val radius: Float,
    ) : InsetDrawable(lens, 0) {
        override fun getPadding(padding: Rect) = native.getPadding(padding)
        override fun getMinimumHeight() = native.minimumHeight
        override fun getMinimumWidth() = native.minimumWidth
        override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)
        override fun isStateful() = true
        override fun getAlpha() = native.alpha
        override fun setAlpha(alpha: Int) { native.alpha = alpha }
        override fun draw(canvas: Canvas) {
            super.draw(canvas)
            if (android.R.attr.state_pressed in state) {
                press.bounds = bounds
                press.state = state
                press.draw(canvas)
            }
        }
    }

    fun owns(view: View) = view.background is Surface

    fun matches(view: View, owner: View): Boolean {
        if (view.context.packageName != "com.android.settings" || !view.isAttachedToWindow ||
            !view.isHardwareAccelerated || view.findViewById<View>(android.R.id.input) == null) return false
        // The collapsed Settings search stub's immediate material parent is named
        // search_mode_stub in the real layout. Do not match an action-mode input or result row.
        val parent = view.parent as? ViewGroup ?: return false
        if (parent.parent !== owner || parent.id == View.NO_ID ||
            runCatching { parent.resources.getResourceEntryName(parent.id) }.getOrNull() != "search_mode_stub") return false
        return true
    }

    fun apply(view: View, palette: DynamicMaterialPalette): Boolean {
        val dark = !palette.darkFollowsLight && view.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val params = if (dark) palette.darkLiquidGlass else palette.lightLiquidGlass
        val old = view.background as? Surface
        if (old?.params == params) return true
        release(view)
        val native = view.background as? StateListDrawable ?: return false
        if (native.stateCount != 2) return false
        val i = (0 until native.stateCount).singleOrNull { native.getStateSet(it).contentEquals(
            intArrayOf(android.R.attr.state_pressed)) } ?: return false
        val normal = native.getStateDrawable(1-i) ?: return false
        if (native.getStateSet(1-i).isNotEmpty() || normal.javaClass.name != "miuix.smooth.SmoothContainerDrawable2") return false
        val pressed = native.getStateDrawable(i) as? LayerDrawable ?: return false
        if (pressed.numberOfLayers != 2 || (0..1).any { pressed.getDrawable(it).javaClass != normal.javaClass }) return false
        val radius = runCatching { (normal.javaClass.getMethod("getCornerRadius").invoke(normal) as Number).toFloat() }
            .getOrNull()?.takeIf { it.isFinite() && it > 0f } ?: run {
                val id = view.resources.getIdentifier("miuix_appcompat_search_mode_bg_radius", "dimen", view.context.packageName)
                if (id == 0) return false
                view.resources.getDimension(id).takeIf { it > 0f } ?: return false
            }
        val accent = pressed.getDrawable(1).constantState?.newDrawable(view.resources, view.context.theme)?.mutate() ?: return false
        val lens = LiquidCardDrawable(view, params, radius)
        view.background = Surface(native, lens, params, accent, radius)
        return true
    }

    fun release(view: View) {
        val state = view.background as? Surface ?: return
        state.lens.dispose()
        view.background = state.native
        state.native.state = view.drawableState
    }
}
