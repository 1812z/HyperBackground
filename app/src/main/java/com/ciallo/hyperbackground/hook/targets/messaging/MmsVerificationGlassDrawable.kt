package com.ciallo.hyperbackground.hook.targets.messaging

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Rect
import android.view.View
import java.lang.ref.WeakReference
import android.graphics.drawable.Drawable
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassApi
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import com.ciallo.hyperbackground.hook.materials.render.GlassNode

/** OTP-only material plate, drawn in the exact list item's background coordinate space.
 * One reusable native node, no backdrop capture and no parent/content translations. */
internal class MmsVerificationGlassDrawable(
    host: View,
    private val api: BionicsGlassApi,
    val signature: Signature,
    val listCanvas: Boolean,
) : Drawable() {
    data class Signature(val params: SoftGlassParams, val tint: Int, val radius: Float)
    private val owner = WeakReference(host)
    private val app = host.context.applicationContext
    private val density = host.resources.displayMetrics.density
    private val fill = DynamicSoftGlassDrawable.materialTintColor(signature.tint,signature.params)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val rect = RectF()
    private val clip = Path()
    private var node: GlassNode? = null
    private var failed = false
    private var traced = false

    override fun draw(canvas: Canvas) {
        if (listCanvas || bounds.isEmpty) return
        rect.set(bounds)
        drawPlate(canvas,rect,"local-node")
    }

    fun drawPlate(canvas: Canvas, actualBounds: RectF, route: String) {
        if (actualBounds.isEmpty) return
        rect.set(actualBounds)
        val radius = signature.radius.coerceIn(0f,minOf(rect.width(),rect.height())/2f)
        clip.rewind()
        clip.addRoundRect(rect,radius,radius,Path.Direction.CW)
        if (canvas.isHardwareAccelerated && !failed) {
            try {
                val glass = node ?: GlassNode(app,api).also { node=it }
                glass.draw(canvas,rect,clip,signature.params,density,paint.color,radius,true,true)
                trace(canvas,route)
                return
            } catch (_: Throwable) {
                failed = true
                dispose()
            }
        }
        canvas.drawPath(clip,paint)
        trace(canvas,if(listCanvas) "list-canvas-tint-fallback" else "local-tint-fallback")
    }

    private fun trace(canvas: Canvas, route: String) {
        if (traced) return
        val row = owner.get() ?: return
        if (!row.isAttachedToWindow || row.width <= 0 || row.height <= 0) return
        traced = true
        val clipBounds = Rect()
        canvas.getClipBounds(clipBounds)
        val plate = Rect()
        rect.roundOut(plate)
        MmsVerificationGeometryTrace.record(row,route,plate,clipBounds)
    }

    override fun getOutline(outline: Outline) {
        val radius = signature.radius.coerceIn(0f,minOf(bounds.width(),bounds.height()).coerceAtLeast(0)/2f)
        outline.setRoundRect(bounds,radius)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = ((fill ushr 24) * alpha.coerceIn(0,255) / 255)
        invalidateSelf()
    }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    fun dispose() { node?.clear(); node=null }
}
