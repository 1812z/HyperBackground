package com.ciallo.hyperbackground.hook.materials.card

import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import java.util.WeakHashMap

/** Match the two named card-fill layers, never the Bluetooth preference's class or an icon.
 * MIUIX animates the connected shape's Drawable.alpha after binding the parent background.
 * Keep both native objects alive; a translucent draw pass follows the original animation. */
internal object NativeCardAccents {
    private val resourceNames = WeakHashMap<Resources, MutableMap<Int, String>>()

    class Shapes(val root: LayerDrawable, val on: GradientDrawable, val off: GradientDrawable)

    fun shapes(view: View, source: Drawable?): Shapes? {
        val root = source as? LayerDrawable ?: return null
        if (root.numberOfLayers !in 2..8) return null
        val resources = view.resources
        var on: GradientDrawable? = null
        var off: GradientDrawable? = null
        val names = synchronized(resourceNames) { resourceNames.getOrPut(resources) { HashMap() } }
        for (i in 0 until root.numberOfLayers) {
            val id = root.getId(i)
            if (id == View.NO_ID || id == 0) continue
            // The ID may come from a shared resource package rather than context.packageName.
            val name = synchronized(names) {
                names.getOrPut(id) {
                    runCatching { resources.getResourceEntryName(id) }.getOrDefault("")
                }
            }
            if (name == "shape_preference_connected") on = root.getDrawable(i) as? GradientDrawable
            if (name == "shape_preference_disconnected") off = root.getDrawable(i) as? GradientDrawable
        }
        val fg = on ?: return null
        val bg = off ?: return null
        if (fg === bg || fg.shape != GradientDrawable.RECTANGLE || bg.shape != GradientDrawable.RECTANGLE ||
            fg.color == null || bg.color == null) return null
        return Shapes(root, fg, bg)
    }

    /**
     * Native glass follows HyperLight by muting ordinary GradientDrawable/LayerDrawable fills.
     * This independent background draw pass keeps the semantic accent visible on top of the
     * native glass, below content; only the ordinary ground is muted during external follow.
     *
     * MIUIX holds the original connected child and drives its alpha with ValueAnimator.
     * Preserve those exact objects and forward their invalidations. Reading the one retained
     * child at draw time needs no list traversal, polling, shader update or mutation of OEM colors.
     */
    class Overlay(
        private val source: Drawable,
        private val shapes: Shapes?,
        private val themedAccent: ColorStateList?,
        private val base: Int,
        private val config: SoftGlassParams,
        private val night: Boolean,
        private val rowOnly: Boolean,
        private val radius: Float,
    ) : Drawable(), Drawable.Callback {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var opacity = 255
        var transparentFallback = false

        fun bind() {
            // Set after View.background installation: View clears the previous drawable callback.
            source.callback = this
            source.bounds = bounds
            source.state = state
        }

        fun close() {
            if (source.callback === this) source.callback = null
        }

        override fun draw(canvas: Canvas) {
            if (bounds.isEmpty) return
            rect.set(bounds)
            val r = radius.coerceIn(0f, minOf(rect.width(), rect.height()) / 2f)
            if (!rowOnly && !transparentFallback && HyperLightSource.current(config) == null) {
                paint.color = base
                paint.alpha = CardAccentPolicy.scaleAlpha(base ushr 24, opacity)
                if (paint.alpha != 0) canvas.drawRoundRect(rect, r, r, paint)
            }
            val child = shapes?.on
            val accent = if (child != null) {
                val colors = child.color ?: return
                val native = colors.getColorForState(child.state, colors.defaultColor)
                CardAccentPolicy.connectedTint(native, child.alpha, night)
            } else themedAccent?.getColorForState(state, themedAccent.defaultColor) ?: return
            paint.color = accent
            paint.alpha = CardAccentPolicy.scaleAlpha(accent ushr 24, opacity)
            if (paint.alpha != 0) canvas.drawRoundRect(rect, r, r, paint)
        }

        override fun onBoundsChange(bounds: Rect) { source.bounds = bounds }
        override fun isStateful(): Boolean = source.isStateful || themedAccent?.isStateful == true
        override fun onStateChange(state: IntArray): Boolean {
            source.state = state
            return true
        }
        override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); invalidateSelf() }
        override fun getAlpha(): Int = opacity
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        override fun getOutline(outline: Outline) {
            if (!bounds.isEmpty) outline.setRoundRect(bounds, radius.coerceIn(0f, minOf(bounds.width(), bounds.height()) / 2f))
            else source.getOutline(outline)
        }
        override fun getPadding(padding: Rect): Boolean = source.getPadding(padding)
        override fun getMinimumWidth(): Int = source.minimumWidth
        override fun getMinimumHeight(): Int = source.minimumHeight
        override fun getIntrinsicWidth(): Int = source.intrinsicWidth
        override fun getIntrinsicHeight(): Int = source.intrinsicHeight
        override fun invalidateDrawable(who: Drawable) { invalidateSelf() }
        override fun scheduleDrawable(who: Drawable, what: Runnable, whenMillis: Long) { scheduleSelf(what, whenMillis) }
        override fun unscheduleDrawable(who: Drawable, what: Runnable) { unscheduleSelf(what) }
    }

    /** Independently themed solid/selected cards. Match the actual theme's accent exactly;
     * pressed ripple, icons, errors, bitmaps and arbitrary bright decorations are not fills. */
    fun themeFill(view: View, source: Drawable?, cardColor: ColorStateList?, base: Int): ColorStateList? {
        if (view is android.widget.Button || view.backgroundTintList != null) return null
        if (source !is ColorDrawable && source !is GradientDrawable && source !is StateListDrawable && cardColor == null) return null
        fun themeColor(id: Int): Int? {
            val out = TypedValue()
            if (!view.context.theme.resolveAttribute(id, out, true)) return null
            if (out.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) return out.data
            return if (out.resourceId != 0) runCatching { view.context.getColorStateList(out.resourceId).defaultColor }.getOrNull() else null
        }
        val accent = themeColor(android.R.attr.colorAccent) ?: return null
        val error = themeColor(android.R.attr.colorError)
        fun native(state: IntArray): Int? {
            val surface = if (source is StateListDrawable) {
                val index = source.findStateDrawableIndex(state)
                if (index < 0) null else source.getStateDrawable(index)
            } else source
            return cardColor?.getColorForState(state, cardColor.defaultColor) ?: when (surface) {
                is ColorDrawable -> surface.color
                is GradientDrawable -> surface.color?.let { it.getColorForState(state, it.defaultColor) }
                else -> null
            }
        }
        val states = arrayOf(intArrayOf(-android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_enabled, android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_enabled, android.R.attr.state_activated),
            intArrayOf(android.R.attr.state_enabled, android.R.attr.state_selected),
            intArrayOf(android.R.attr.state_enabled), intArrayOf())
        val colors = IntArray(states.size) { base }
        var found = false
        for (i in 1 until states.lastIndex) {
            val color = native(states[i]) ?: continue
            if (CardAccentPolicy.matches(color, accent, error)) {
                colors[i] = CardAccentPolicy.tint(color); found = true
            }
        }
        return if (found) ColorStateList(states, colors) else null
    }
}
