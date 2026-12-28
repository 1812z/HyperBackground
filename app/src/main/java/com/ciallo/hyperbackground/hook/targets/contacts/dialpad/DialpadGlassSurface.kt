package com.ciallo.hyperbackground.hook.targets.contacts.dialpad

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider
import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.GlassNode
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.runtime.bridge.log
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

/** One non-interactive surface inside the original panel's shadow insets, behind every key. */
internal class DialpadGlassSurface(
    context: Context,
    private val opacity: Float,
    private val useGlass: (Boolean) -> Unit,
) : View(context) {
    private val prefs get() = HookRuntime.preferences()
    private val radius = 30f * resources.displayMetrics.density
    // This is a rendering lifetime only: the surface installs no input or window hooks.
    private val lifetime = MaterialHookDomain()
    private var current: DialpadMaterial? = null
    private var liquid: LiquidCardDrawable? = null
    private var glassNode: GlassNode? = null
    private var hostBlurActive = false
    private var softFailed = false
    private var softDrawn = false
    private val softCommit = Runnable {
        if (isAttachedToWindow && current is DialpadMaterial.Soft && softDrawn && !softFailed) {
            useGlass(true)
        }
    }
    private val rect = RectF()
    private val rounded = Path()
    private val update = Runnable { reconcile() }
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in MATERIAL_KEYS) {
            removeCallbacks(update)
            post(update)
        }
    }

    init {
        setAdditionalInstanceField(DialpadBackdropView.OWNED_VIEW_FIELD, true)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
                outline.alpha = 1f
            }
        }
        clipToOutline = true
        // A bare View can otherwise be optimised out of the hardware display list.
        setWillNotDraw(false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.registerOnSharedPreferenceChangeListener(changed)
        reconcile()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isAttachedToWindow) { removeCallbacks(update); post(update) }
    }

    private fun reconcile() {
        if (!isAttachedToWindow) return
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val next = DialpadMaterial.resolve(DynamicMaterialPalette.read(prefs), night, context.packageName)
        if (next == current) return
        clearMaterial()
        useGlass(false)
        current = next
        val active = when (next) {
            DialpadMaterial.Native -> false
            is DialpadMaterial.Soft -> {
                // Do not accept a vendor setter return value as proof of a drawn material.
                // Draw a real rounded hardware RenderNode at final panel size; opacity belongs
                // to the tint, not View.alpha (which can flatten the native blur into a layer).
                HyperLightSource.watch(this, next.config.syncHyperLight) { it.invalidate() }
                false
            }
            is DialpadMaterial.Liquid -> {
                lifetime.enable {}
                val lens = LiquidCardDrawable(this, next.config, radius, lifetime)
                liquid = lens
                lens.callback = this
                lens.setBounds(0, 0, width, height)
                lens.alpha = (opacity * 255f).toInt()
                true
            }
        }
        useGlass(active)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        liquid?.setBounds(0, 0, w, h)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        rounded.rewind()
        val r = radius.coerceAtMost(minOf(w, h) / 2f)
        rounded.addRoundRect(rect, r, r, Path.Direction.CW)
    }

    override fun verifyDrawable(who: Drawable): Boolean = who === liquid || super.verifyDrawable(who)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        liquid?.draw(canvas)
        (current as? DialpadMaterial.Soft)?.let { drawSoft(canvas, it) }
    }

    private fun drawSoft(canvas: Canvas, style: DialpadMaterial.Soft) {
        if (rect.isEmpty || softFailed) return
        if (!canvas.isHardwareAccelerated || !BionicsGlassMaterial.isBionicsActive(context)) {
            failSoft("hardware canvas or Bionics material unavailable")
            return
        }
        val api = BionicsGlassMaterial.glassApi ?: return failSoft("Bionics API unavailable")
        try {
            // The grouped-card renderer activates the host blur surface before drawing its
            // bridge node. Mirror that prerequisite, without installing any card/touch hooks.
            if (!hostBlurActive) {
                hostBlurActive = true // clear partial native state if a vendor setter throws
                api.backgroundMode.invoke(this, 1)
                api.viewMode.invoke(this, 1)
                api.enhanceFlag.invoke(this, 8192, 12288)
            }
            val node = glassNode ?: GlassNode(context, api).also { glassNode = it }
            val tint = BionicsGlassMaterial.materialTintColor(style.tint, style.config)
            val effectiveTint = DialpadMaterial.withPanelOpacity(tint, opacity)
            node.draw(canvas, rect, rounded, style.config, resources.displayMetrics.density,
                effectiveTint, radius, true, true)
            if (!softDrawn) {
                softDrawn = true
                // Hide the legacy backdrop after draw, not during a setter or a 0x0 attach.
                post(softCommit)
                log("[HyperBackground] Dialpad soft glass recorded: ${width}x${height}")
            }
        } catch (error: Throwable) {
            failSoft("native glass recording failed: $error")
        }
    }

    private fun failSoft(reason: String) {
        softFailed = true
        softDrawn = false
        removeCallbacks(softCommit)
        clearSoft()
        // Keep or restore the old backdrop outside the current rendering traversal.
        post {
            if (isAttachedToWindow && current is DialpadMaterial.Soft && softFailed) useGlass(false)
        }
        log("[HyperBackground] Dialpad soft glass fallback to native backdrop: $reason")
    }

    private fun clearSoft() {
        glassNode?.let { runCatching { it.clear() } }
        glassNode = null
        if (hostBlurActive) runCatching { BionicsGlassMaterial.clearFromView(this) }
        hostBlurActive = false
        HyperLightSource.watch(this, false)
    }

    private fun clearMaterial() {
        lifetime.disable {}
        liquid?.let { it.callback = null; it.dispose() }
        liquid = null
        removeCallbacks(softCommit)
        clearSoft()
        softDrawn = false
        softFailed = false
        invalidate()
        alpha = 1f
    }

    private companion object {
        val MATERIAL_KEYS = setOf(KEY_CUSTOM_CARD_ENABLED, KEY_CARD_BACKGROUND_MODE,
            KEY_DARK_CARD_BACKGROUND_MODE, KEY_CARD_DARK_FOLLOWS_LIGHT, KEY_LIGHT_SOFT_GLASS,
            KEY_DARK_SOFT_GLASS, KEY_LIGHT_LIQUID, KEY_DARK_LIQUID, KEY_LIGHT_FROST_COLOR,
            KEY_DARK_FROST_COLOR, KEY_COMPONENT_STANDALONE_CARD, KEY_APP_SCOPE_DISABLED,
            KEY_APP_COMPONENT_DISABLED)
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(changed)
        removeCallbacks(update)
        clearMaterial()
        current = null
        super.onDetachedFromWindow()
    }
}
