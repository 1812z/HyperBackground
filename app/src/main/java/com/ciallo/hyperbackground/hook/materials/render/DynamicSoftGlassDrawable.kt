package com.ciallo.hyperbackground.hook.materials.render

import com.ciallo.hyperbackground.hook.materials.glow.CardTouchGlow
import com.ciallo.hyperbackground.hook.materials.glow.GlowSurface

import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.appearance.CardCornerSettings
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import java.lang.ref.WeakReference

/**
 * Per-frame lifecycle shared by group drawables that must bypass MIUIX's saveLayerAlpha clip.
 * The card router sends each visible group to the implementation selected by the
 * card background mode, and BaseDecoration's clip hook dispatches through this interface.
 */
internal interface DynamicGroupMaterial {
    fun bindHost(view: View?)
    fun beginFrame()
    fun endFrame()
    fun drawGroup(canvas: Canvas, rect: RectF, path: Path)
    fun dispose()
}

/**
 * 柔光玻璃 card material. Reuses DynamicFrostDrawable's bridge-View RenderNode trick,
 * but the bridge carries HyperOS 4's Bionics material (setMiViewMaterialType + setMiGlass)
 * instead of the Gaussian blur setters. Each visible group owns one bridge; the bridge View
 * never enters the view tree, and the recorded tint color stays controllable by the palette.
 */
internal class DynamicSoftGlassDrawable(
    context: Context,
    private val onFailure: (Throwable) -> Unit,
) : Drawable(), View.OnAttachStateChangeListener, DynamicGroupMaterial {
    private val context = context.applicationContext
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nodes = ArrayList<GlassNode>()
    private val cardShape = NativeCardShape()
    private var host: WeakReference<View>? = null
    private var cursor = 0
    private var config = SoftGlassParams()
    var cardCorners = CardCornerSettings()
    private var density = 1f
    private var failed = false
    private val glowOwner = Any()
    private var glow: GlowSurface? = null

    fun configure(color: Int, value: SoftGlassParams, density: Float) {
        tint.color = materialTintColor(color, value)
        config = value
        this.density = density
        host?.get()?.let { watchHost(it); bindGlow(it) }
    }

    /** Bind the decoration, not its adapter: it already knows the current corner visibility. */
    fun bindDecoration(owner: Any) { cardShape.bind(owner) }

    private fun bindGlow(v: View) {
        glow = CardTouchGlow.bind(v, config, glowOwner)
    }

    override fun bindHost(view: View?) {
        if (view == null || host?.get() === view) return
        host?.get()?.let { CardTouchGlow.unbind(it, glowOwner); HyperLightSource.watch(it, false); it.removeOnAttachStateChangeListener(this) }
        releaseNodes()
        host = WeakReference(view)
        view.addOnAttachStateChangeListener(this)
        bindGlow(view)
        activateHostBlurSurface(view)
        watchHost(view)
    }

    private fun watchHost(view: View) {
        HyperLightSource.watch(view, config.syncHyperLight) { it.invalidate() }
    }

    override fun beginFrame() { cursor = 0 }

    override fun endFrame() {
        // Keep the bounded slot pool alive until detach. Do not retire a native node on each
        // scroll transition, or clear nodes still referenced by the previous display list.
    }

    override fun drawGroup(canvas: Canvas, rect: RectF, path: Path) {
        if (rect.isEmpty) return
        val slot = cursor++
        val knownShape = cardShape.read(rect, slot, path)
        val resolvedPath = if (knownShape) cardShape.applyCustomPath(rect, path, cardCorners, density) else path
        val api = BionicsGlassMaterial.glassApi
        if (canvas.isHardwareAccelerated && api != null && !failed && slot < MAX_GROUP_NODES) {
            try {
                val node = nodes.getOrNull(slot) ?: GlassNode(context, api).also(nodes::add)
                node.draw(
                    canvas, rect, resolvedPath, config, density, tint.color,
                    if (knownShape) cardShape.radius else -1f,
                    !knownShape || cardShape.topRounded,
                    !knownShape || cardShape.bottomRounded,
                )
                glow?.drawGroup(canvas, rect, resolvedPath)
                return
            } catch (error: Throwable) {
                failed = true
                releaseNodes()
                onFailure(error)
                host?.get()?.postInvalidateOnAnimation()
            }
        }
        canvas.drawPath(resolvedPath, tint)
        glow?.drawGroup(canvas, rect, resolvedPath)
    }

    override fun draw(canvas: Canvas) { canvas.drawRect(bounds, tint) }
    override fun setAlpha(alpha: Int) { tint.alpha = alpha.coerceIn(0, 255) }
    override fun setColorFilter(filter: ColorFilter?) { tint.colorFilter = filter }
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun onViewAttachedToWindow(view: View) { view.invalidate() }
    override fun onViewDetachedFromWindow(view: View) { releaseNodes() }

    override fun dispose() {
        host?.get()?.let { CardTouchGlow.unbind(it, glowOwner); HyperLightSource.watch(it, false); it.removeOnAttachStateChangeListener(this) }
        glow = null
        host = null
        cardShape.unbind()
        releaseNodes()
    }

    private fun releaseNodes() {
        nodes.forEach(GlassNode::clear)
        nodes.clear()
        cursor = 0
    }

    private fun activateHostBlurSurface(view: View) {
        if (view.getAdditionalInstanceField(HOST_SURFACE_ACTIVE) == true) return
        runCatching {
            val intType = Int::class.javaPrimitiveType!!
            View::class.java.getMethod("setMiBackgroundBlurMode", intType).invoke(view, 1)
            View::class.java.getMethod("setMiViewBlurMode", intType).invoke(view, 1)
            View::class.java.getMethod("setMiBackgroundBlurEnhanceFlag", intType, intType)
                .invoke(view, 8192, 12288)
            view.setAdditionalInstanceField(HOST_SURFACE_ACTIVE, true)
        }
    }

    companion object {
        private const val MAX_GROUP_NODES = 32
        private const val HOST_SURFACE_ACTIVE = "hyperbackground_glass_host_surface_active"

        fun isBionicsActive(context: Context): Boolean =
            BionicsGlassMaterial.isBionicsActive(context)

        fun applyToView(view: View, config: SoftGlassParams, density: Float): Boolean =
            BionicsGlassMaterial.applyToView(view, config, density)

        fun applyToView(
            view: View, color: Int, config: SoftGlassParams, density: Float,
            clearBackground: Boolean = true,
        ): Boolean =
            BionicsGlassMaterial.applyToView(view, color, config, density, clearBackground)

        fun clearFromView(view: View) = BionicsGlassMaterial.clearFromView(view)

        fun materialTintColor(color: Int, config: SoftGlassParams): Int =
            BionicsGlassMaterial.materialTintColor(color, config)
    }
}
