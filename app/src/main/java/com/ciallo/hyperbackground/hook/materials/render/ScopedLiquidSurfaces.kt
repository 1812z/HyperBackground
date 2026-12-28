package com.ciallo.hyperbackground.hook.materials.render

import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import com.ciallo.hyperbackground.appearance.LiquidGlassParams
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Each component domain owns only its own rounded, same-window surfaces. No extra hooks. */
internal class ScopedLiquidSurfaces(private val domain: MaterialHookDomain) {
    private val leases = WeakHashMap<View, WeakReference<Lease>>()

    private inner class Lease(
        val native: Drawable,
        val installed: Drawable,
        val liquid: LiquidCardDrawable,
        val params: LiquidGlassParams,
    ) : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = release(view)
    }

    fun apply(view: View, config: DynamicMaterialPalette, allowHostOverlay: Boolean = false) {
        val old = leases[view]?.get()
        val dark = !config.darkFollowsLight && view.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val params = if (dark) config.darkLiquidGlass else config.lightLiquidGlass
        if (old != null && old.params == params && view.background === old.installed) return
        release(view)
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return
        val native = view.background ?: return
        // Ripple/layer drawables can include pressed feedback, icons, strokes or content;
        // only replace the fill of a surface whose rounded outline we can identify.
        if (native is LayerDrawable || native is InsetDrawable) return
        val corner = when (native.javaClass.name) {
            "miuix.appcompat.internal.graphics.drawable.RoundStateDrawable",
            "miuix.smooth.SmoothContainerDrawable2" -> runCatching {
                (native.javaClass.getMethod("getCornerRadius").invoke(native) as Number).toFloat()
            }.getOrNull()?.takeIf { it > 0f }
            else -> null
        } ?: CardOutlines.originalCardRadius(view, native) ?: return
        val liquid = LiquidCardDrawable(view, params, corner, domain, allowHostOverlay)
        val installed = object : InsetDrawable(liquid, 0) {
            override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, corner)
            override fun getPadding(padding: Rect): Boolean = native.getPadding(padding)
            override fun getMinimumWidth(): Int = native.minimumWidth
            override fun getMinimumHeight(): Int = native.minimumHeight
        }
        val lease = Lease(native, installed, liquid, params)
        leases[view] = WeakReference(lease)
        view.addOnAttachStateChangeListener(lease)
        view.background = installed
    }

    fun release(view: View) {
        val lease = leases.remove(view)?.get() ?: return
        view.removeOnAttachStateChangeListener(lease)
        lease.liquid.dispose()
        if (view.background === lease.installed) view.background = lease.native
    }

    fun clear() = leases.keys.toList().forEach(::release)
}
