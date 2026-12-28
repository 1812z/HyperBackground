package com.ciallo.hyperbackground.hook.materials.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.view.View
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import kotlin.math.ceil
import kotlin.math.roundToInt

internal class GlassNode(context: Context, private val api: BionicsGlassApi) {
    private val bridge = View(context.applicationContext)
    private val node = api.renderNode.get(bridge) as RenderNode
    private val localPath = Path()
    private val outline = Outline()
    private val geometry = GlassOutlineGeometry()
    private var width = 0
    private var height = 0
    private var color = 0
    private var radius: GlassRadii? = null
    private var material: SoftGlassParams? = null
    private var externalMaterial: HyperLightSnapshot? = null
    private var active = false
    private var lastKnownShape = false

    fun draw(
        canvas: Canvas,
        rect: RectF,
        path: Path,
        config: SoftGlassParams,
        density: Float,
        tintColor: Int,
        cornerRadius: Float,
        topRounded: Boolean,
        bottomRounded: Boolean,
    ) {
        val knownShape = cornerRadius >= 0f
        val shapeChanged = geometry.update(
            rect.width(), rect.height(), cornerRadius.coerceAtLeast(0f),
            topRounded, bottomRounded,
        )
        val w = ceil(geometry.width).toInt().coerceAtLeast(1)
        val h = ceil(geometry.height).toInt().coerceAtLeast(1)
        try {
            if (width != w || height != h) {
                bridge.layout(0, 0, w, h)
                node.setPosition(0, 0, w, h)
            }
            val external = HyperLightSource.current(config)
            val physicalRadius = glassRadii(config, density, external)
            // External shader already includes tint. Keep a display-list draw but no duplicate card tint.
            val fillColor = if (external == null) tintColor else android.graphics.Color.TRANSPARENT
            if (!active || radius != physicalRadius || material != config || externalMaterial !== external) {
                active = true
                api.backgroundMode.invoke(bridge, 1)
                api.viewMode.invoke(bridge, 1)
                api.clearBlend.invoke(bridge)
                api.materialType.invoke(bridge, 1)
                HyperLightSource.submit(bridge, external != null) {
                    api.glassRadius.invoke(bridge, physicalRadius.small, physicalRadius.large)
                    api.setGlass.invoke(bridge, followedShader(BionicsGlassMaterial.baseParams(), config, external))
                }
                api.enhanceFlag.invoke(bridge, 8192, 12288)
                radius = physicalRadius
                material = config
                externalMaterial = external
            }
            if (width != w || height != h || color != fillColor || !node.hasDisplayList()) {
                val recording = node.beginRecording(w, h)
                try { recording.drawColor(fillColor) } finally { node.endRecording() }
                width = w
                height = h
                color = fillColor
            }
            if (shapeChanged || !knownShape || knownShape != lastKnownShape) {
                if (knownShape) {
                    // Keep a complete rounded shader outline, extending ONLY a missing edge
                    // beyond the native clip. A real visible edge always aligns with rect.
                    // Restoring the top row restores the top edge even at the same height.
                    localPath.rewind()
                    localPath.addRoundRect(
                        0f, 0f, geometry.width, geometry.height,
                        geometry.radius, geometry.radius, Path.Direction.CW,
                    )
                } else {
                    localPath.set(path)
                    localPath.offset(-rect.left, -rect.top)
                }
                outline.setPath(localPath)
                outline.alpha = 1f
                node.setOutline(outline)
                node.setClipToOutline(true)
                node.setClipToBounds(true)
            }
            lastKnownShape = knownShape
            val checkpoint = canvas.save()
            try {
                canvas.clipPath(path)
                canvas.translate(rect.left, rect.top - geometry.topInset)
                canvas.drawRenderNode(node)
            } finally {
                canvas.restoreToCount(checkpoint)
            }
        } catch (error: Throwable) {
            clear()
            throw error
        }
    }

    fun clear() {
        if (active) {
            runCatching { api.materialType.invoke(bridge, 0) }
            // Vendor setMiGlass requires exactly 42 floats; never clear it with an empty array.
            runCatching { api.glassRadius.invoke(bridge, 0, 0) }
            runCatching { api.enhanceFlag.invoke(bridge, 0, 12288) }
            runCatching { api.clearBlend.invoke(bridge) }
            runCatching { api.viewMode.invoke(bridge, 0) }
            runCatching { api.backgroundMode.invoke(bridge, 0) }
        }
        active = false
        radius = null
        material = null
        lastKnownShape = false
        geometry.reset()
        node.discardDisplayList()
    }
}
