package com.ciallo.hyperbackground.hook.materials.glow

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** One non-interactive highlight per bound host. No bitmap, readback, or frame loop while idle. */
internal class GlowSurface(view: View, val owner: Any?, val grouped: Boolean, var corner: Float) :
    Drawable(), View.OnAttachStateChangeListener {
    private val host = WeakReference(view)
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private val density = view.resources.displayMetrics.density
    private var size = 175
    private var intensity = 130
    private val ink by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }

    fun configure(sizePercent: Int, intensityPercent: Int) {
        val nextSize = sizePercent.coerceIn(50, 300)
        val nextIntensity = intensityPercent.coerceIn(0, 200)
        if (size == nextSize && intensity == nextIntensity) return
        stop()
        size = nextSize
        intensity = nextIntensity
        // Rebuild once on the next actual touch, never on an idle preference layout.
        gradientDirty = true
    }

    private var gradientDirty = true
    private fun updateGradient() {
        if (!gradientDirty) return
        val center = glowOpacity(0x4D, intensity)
        val middle = glowOpacity(0x20, intensity)
        ink.shader = RadialGradient(0f, 0f, 1f,
            intArrayOf((center shl 24) or 0x00FFFFFF, (middle shl 24) or 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        gradientDirty = false
    }
    private val matrix = Matrix()
    private val outline = Path()
    private var row: WeakReference<View>? = null
    private var rowTop = 0f
    private var x = 0f
    private var y = 0f
    private var downX = 0f
    private var downY = 0f
    private var pointer = -1
    private var started = 0L
    private var released = -1L
    private var releaseAlpha = 0f
    private var installed = false
    private val tick = Runnable { advance() }
    private var posted = false
    private var active = false

    fun event(v: View, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stop()
                downX = e.x; downY = e.y; x = downX; y = downY
                if (grouped) {
                    val list = v as? ViewGroup ?: return
                    val child = (list.childCount - 1 downTo 0).asSequence().map(list::getChildAt)
                        .firstOrNull { it.visibility == View.VISIBLE && x >= it.x && x < it.x + it.width &&
                            y >= it.y && y < it.y + it.height } ?: return
                    row = WeakReference(child); rowTop = child.y
                }
                pointer = e.getPointerId(0); started = SystemClock.uptimeMillis(); released = -1
                active = true
                if (!grouped) {
                    setBounds(0, 0, v.width, v.height)
                    v.overlay.add(this); installed = true
                }
                invalidate(v); schedule(v)
            }
            MotionEvent.ACTION_MOVE -> {
                if (pointer < 0) return
                val i = e.findPointerIndex(pointer)
                if (i < 0) { stop(); return }
                val nx = e.getX(i); val ny = e.getY(i)
                if (grouped && (row.getOrNull()?.parent !== v ||
                        row.getOrNull()?.y != rowTop ||
                        (abs(ny - downY) > slop && abs(ny - downY) > abs(nx - downX) &&
                         (v.canScrollVertically(1) || v.canScrollVertically(-1))))) {
                    stop(); return
                }
                x = nx; y = ny; invalidate(v)
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) release(v)
            MotionEvent.ACTION_UP -> if (pointer >= 0) release(v)
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_OUTSIDE -> stop()
        }
    }

    private fun release(v: View) {
        val now = SystemClock.uptimeMillis()
        releaseAlpha = strength(now)
        pointer = -1; released = now
        if (releaseAlpha == 0f) stop() else schedule(v)
    }
    private fun strength(now: Long): Float =
        glowStrength(started, released, releaseAlpha, now)

    private fun invalidate(v: View) { if (grouped) v.invalidate() else invalidateSelf() }
    private fun schedule(v: View) { if (!posted) { posted = true; v.postOnAnimation(tick) } }
    private fun advance() {
        posted = false
        val v = host.get() ?: return
        if (!active) return
        val a = strength(SystemClock.uptimeMillis())
        if (!v.isAttachedToWindow || released >= 0 && a <= 0f) { stop(); return }
        invalidate(v)
        if (released >= 0 || a < 1f) schedule(v)
    }
    private fun paint(canvas: Canvas, radius: Float) {
        updateGradient()
        matrix.setScale(radius, radius); matrix.postTranslate(x, y)
        ink.shader?.setLocalMatrix(matrix)
        ink.alpha = (strength(SystemClock.uptimeMillis()) * 255f).toInt()
        canvas.drawCircle(x, y, radius, ink)
    }
    fun drawGroup(canvas: Canvas, rect: RectF, clip: Path) {
        if (!active) return
        val child = row.getOrNull() ?: return
        if (child.parent !== host.get() || child.y != rowTop) return
        val radius = groupGlowRadius(rect.left, rect.top, rect.right, rect.bottom,
            downX, downY, density, size)
        if (radius <= 0f) return
        val save = canvas.save()
        try {
            // MIUIX supplies the complete CardArea path. The pressed row only identifies
            // the anchor/lifecycle; clipping to that row would cut off adjacent options.
            canvas.clipPath(clip)
            paint(canvas, radius)
        } finally { canvas.restoreToCount(save) }
    }
    override fun draw(canvas: Canvas) {
        if (!active || grouped) return
        val v = host.get() ?: return
        val save = canvas.save()
        try {
            outline.rewind()
            outline.addRoundRect(0f, 0f, v.width.toFloat(), v.height.toFloat(),
                corner, corner, Path.Direction.CW)
            canvas.clipPath(outline)
            paint(canvas, glowRadius(v.width.toFloat(), v.height.toFloat(), density, size))
        } finally { canvas.restoreToCount(save) }
    }
    fun stop() {
        if (!active && !posted) return
        val v = host.get()
        if (posted) v?.removeCallbacks(tick)
        posted = false; active = false; pointer = -1; row = null
        if (installed) { v?.overlay?.remove(this); installed = false }
        else v?.invalidate()
    }
    override fun onViewAttachedToWindow(v: View) = CardTouchGlow.attached(v, this)
    override fun onViewDetachedFromWindow(v: View) { stop(); CardTouchGlow.detach(v) }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Suppress("OVERRIDE_DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
    private fun WeakReference<View>?.getOrNull() = this?.get()
}

/** Finite fades: no continuous redraw at full strength, and no brightness jump on a quick tap. */
internal fun glowStrength(start: Long, release: Long, atRelease: Float, now: Long): Float =
    if (release < 0) ((now - start + 12) / 85f).coerceIn(0f, 1f)
    else atRelease * (1f - (now - release) / 145f).coerceIn(0f, 1f)

/** Percentage scales the previous geometry and its 100dp cap, not the card's actual size. */
internal fun glowRadius(width: Float, height: Float, density: Float, size: Int): Float =
    (min(100f * density, maxOf(height, min(width, height) * 1.25f)) *
        (size.coerceIn(50, 300) / 100f)).coerceAtLeast(1f)

/**
 * Anchor to the pressed card, not the moving pointer or its individual preference row.
 * A neighboring card is never lit, even when the radial extent crosses its bounds.
 */
internal fun groupGlowRadius(
    left: Float, top: Float, right: Float, bottom: Float,
    downX: Float, downY: Float, density: Float, size: Int,
): Float = if (downX >= left && downX < right && downY >= top && downY < bottom)
    glowRadius(right - left, bottom - top, density, size) else 0f

/** Preserve the feathered profile while scaling both stops above the original opacity. */
internal fun glowOpacity(base: Int, intensity: Int): Int =
    (base * intensity.coerceIn(0, 200) / 100f).roundToInt().coerceIn(0, 255)
