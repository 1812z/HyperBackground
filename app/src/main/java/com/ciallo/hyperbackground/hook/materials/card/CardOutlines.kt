package com.ciallo.hyperbackground.hook.materials.card

import android.graphics.Color
import com.ciallo.hyperbackground.appearance.CardCornerSettings
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.palette
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials.CustomCardSpec
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks.StandaloneState
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks.cloneDrawable

internal object CardOutlines {
    internal fun cloneAndTint(view: View, source: Drawable?, color: Int): Drawable? =
        (cloneDrawable(view, source) ?: nativeRoundedFill(view, source))?.let { drawable ->
            runCatching {
                // The legacy light-card hook may already have lowered the source alpha.
                // A selected card style owns its complete ARGB value, so do not multiply
                // that value by a stale drawable alpha when cloning the native shape.
                drawable.alpha = 255
                drawable.setTint(color)
                drawable
            }.getOrNull()
        }

    /** HyperCardView's RoundRectDrawable has no ConstantState; reconstruct its native radius. */
    private fun nativeRoundedFill(view: View, source: Drawable?): Drawable? {
        val radius = originalCardRadius(view, source) ?: return null
        return GradientDrawable().apply {
            // cloneAndTint applies the full ARGB tint; an already-tinted fill would square alpha.
            setColor(Color.WHITE)
            cornerRadius = radius
        }
    }

    internal fun originalCardRadius(view: View, source: Drawable?): Float? {
        val fromDrawable = source?.let { drawable ->
            CardSurfaceDetector.backgroundCornerRadius(drawable).takeIf { it > 0f }
                ?: runCatching {
                    val outline = Outline()
                    drawable.getOutline(outline)
                    outline.radius.takeIf { it > 0f }
                }.getOrNull()
        }
        if (fromDrawable != null) return fromDrawable
        val fromView = runCatching {
            (view.javaClass.getMethod("getRadius").invoke(view) as Number).toFloat()
                .takeIf { it > 0f }
        }.getOrNull()
        if (fromView != null) return fromView
        return view.outlineProvider?.let { provider ->
            runCatching {
                val outline = Outline()
                provider.getOutline(view, outline)
                outline.radius.takeIf { it > 0f }
            }.getOrNull()
        }
    }

    // A native accent lease keeps the host's own state-list geometry and restores its colors.
    // Do not replace that outline or shrink a mask without also owning its native state draws.
    internal fun materialCardRadius(view: View, state: StandaloneState): Float? {
        val native = originalCardRadius(view, state.original) ?: return null
        val colors = palette.forContext(view.context)
        if (state.nativeAccent != null || colors.mode !in intArrayOf(CARD_BACKGROUND_SOFT_GLASS, CARD_BACKGROUND_LIQUID)) return native
        return requestedRadius(view, native, colors.cardCorners)
    }

    internal fun requestedRadius(view: View, native: Float, settings: CardCornerSettings): Float {
        if (!settings.enabled) return native
        return settings.normalized().radiusDp * view.resources.displayMetrics.density
    }

    internal fun installCardOutline(view: View, state: StandaloneState) {
        val radius = materialCardRadius(view, state) ?: return
        if (!state.outlineInstalled) {
            state.outlineProvider = view.outlineProvider
            state.outlineInstalled = true
        }
        // CardStateDrawable paints hover/press independently of the View background.
        // Clone its stateful animation and keep the original for restoration.
        val foreground = state.originalForeground
        if (foreground?.javaClass?.name == "com.miui.support.drawable.CardStateDrawable") {
            val rounded = cloneDrawable(view, foreground)
            if (rounded != null && rounded !== foreground && runCatching {
                    rounded.javaClass.getMethod("setRadius", Int::class.javaPrimitiveType!!)
                        .invoke(rounded, radius.toInt())
                }.isSuccess
            ) {
                rounded.state = view.drawableState
                view.foreground = rounded
                state.appliedForeground = rounded
            }
        }
        val inset = com.ciallo.hyperbackground.hook.targets.securitycenter.home.SecurityHome.featureInsets(view, state.original)
        setCardOutline(view, radius, state.outlineListener, inset) { state.outlineListener = it }
    }

    internal fun installCardOutline(view: View, spec: CustomCardSpec, radius: Float) {
        if (radius < 0f) return
        if (!spec.outlineInstalled) {
            spec.outlineProvider = view.outlineProvider
            spec.originalClipping = view.clipToOutline
            spec.outlineInstalled = true
        }
        setCardOutline(view, radius, spec.outlineListener) { spec.outlineListener = it }
    }

    private fun setCardOutline(
        view: View, radius: Float, previous: View.OnLayoutChangeListener?,
        inset: android.graphics.Rect? = null,
        saveListener: (View.OnLayoutChangeListener) -> Unit,
    ) {
        previous?.let(view::removeOnLayoutChangeListener)
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                val top = (inset?.top ?: 0).coerceAtMost(v.height)
                  val bottom = (v.height - (inset?.bottom ?: 0)).coerceAtLeast(top)
                  outline.setRoundRect(0, top, v.width, bottom, radius.coerceAtMost(minOf(v.width, bottom-top).coerceAtLeast(0) / 2f))
            }
        }
        view.clipToOutline = true
        val update = {
            view.invalidateOutline()
            // Bionics can keep a stale RenderNode outline even after the View provider changes.
            runCatching {
                val node = View::class.java.getDeclaredField("mRenderNode")
                    .apply { isAccessible = true }.get(view) as android.graphics.RenderNode
                node.setOutline(Outline().apply {
                    val top=(inset?.top ?: 0).coerceAtMost(view.height)
                      val bottom=(view.height-(inset?.bottom ?: 0)).coerceAtLeast(top)
                      setRoundRect(0, top, view.width, bottom, radius.coerceAtMost(minOf(view.width, bottom-top).coerceAtLeast(0) / 2f))
                    alpha = 1f
                })
                node.setClipToOutline(true)
            }
        }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        view.addOnLayoutChangeListener(listener)
        saveListener(listener)
        if (view.width > 0 && view.height > 0) update()
    }

    internal fun restoreCardOutline(view: View, state: StandaloneState) {
        if (view.foreground === state.appliedForeground && state.appliedForeground != null) {
            view.foreground = state.originalForeground
        }
        state.appliedForeground = null
        if (!state.outlineInstalled) return
        state.outlineListener?.let(view::removeOnLayoutChangeListener)
        state.outlineListener = null
        view.outlineProvider = state.outlineProvider
        view.clipToOutline = state.originalClipToOutline
        view.invalidateOutline()
        runCatching {
            val node = View::class.java.getDeclaredField("mRenderNode")
                .apply { isAccessible = true }.get(view) as android.graphics.RenderNode
            val outline = Outline()
            view.outlineProvider?.getOutline(view, outline)
            node.setOutline(outline)
            node.setClipToOutline(state.originalClipToOutline)
        }
        state.outlineInstalled = false
    }

    internal fun restoreCardOutline(view: View, spec: CustomCardSpec) {
        if (!spec.outlineInstalled) return
        spec.outlineListener?.let(view::removeOnLayoutChangeListener)
        spec.outlineListener = null
        view.outlineProvider = spec.outlineProvider
        view.clipToOutline = spec.originalClipping
        view.invalidateOutline()
        runCatching {
            val node = View::class.java.getDeclaredField("mRenderNode")
                .apply { isAccessible = true }.get(view) as android.graphics.RenderNode
            val outline = Outline()
            view.outlineProvider?.getOutline(view, outline)
            node.setOutline(outline)
            node.setClipToOutline(spec.originalClipping)
        }
        spec.outlineInstalled = false
    }
}
