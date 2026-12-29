package com.ciallo.hyperbackground.hook.materials.liquid

import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import com.ciallo.hyperbackground.appearance.LiquidGlassParams
import com.ciallo.hyperbackground.appearance.CardCornerSettings
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.render.NativeCardShape
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.render.DynamicGroupMaterial
import java.lang.ref.WeakReference

internal class LiquidCardDrawable(
    host: View,
    val params: LiquidGlassParams,
    private var cornerPx: Float,
    private val ownerDomain: MaterialHookDomain = MaterialHookDomains.card,
    private val allowHostOverlay: Boolean = false,
    // Compose owns its draw modifier; a shared AndroidComposeView must not retain every card.
    private val observeHost: Boolean = true,
    private val composeWallpaper: Bitmap? = null,
    private val wallpaperBrightness: Float = 1f,
    // Compose page surfaces can remain opaque even though the registered wallpaper
    // is safely behind them. Only that route opts into a full centre sample.
    private val fullBackdrop: Boolean = false,
) : Drawable(), DynamicGroupMaterial, View.OnAttachStateChangeListener {
    private var owner = WeakReference(host)
    private var source: WeakReference<ImageView>? = null
    private val generation = ownerDomain.generation
    private val groupShape = NativeCardShape()
    var cardCorners = CardCornerSettings()
    private var cursor = 0
    private var eventSource = false
    private var touchAttempted = false
    private var hotX = 0f
    private var hotY = 0f
    private val press = PressLens()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = params.baseColorArgb }
    private val highlightPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = paint.alpha; colorFilter = paint.colorFilter } }
    private var highlightShader: RuntimeShader? = null
    private var highlightFailed = false
    private val mapping = BackdropMapping()
    private val recording = BackdropRecording()
    private val pendingOverlayRecording = if (allowHostOverlay) BackdropRecording() else null
    private var shader: RuntimeShader? = null
    private var pixels: BitmapShader? = null
    private var bitmap: Bitmap? = null
    private var failed = false
    private var disposed = false
    private var watching = false
    private val rect = RectF()
    private val path = Path()
    private val density = host.resources.displayMetrics.density
    private val frame = Runnable {
        val v = owner.get() ?: return@Runnable
        if (disposed || !ownerDomain.isCurrent(generation) || !v.isAttachedToWindow) return@Runnable
        v.invalidate()
        if (press.animating(SystemClock.uptimeMillis())) schedule()
    }

    init {
        if (observeHost) {
            host.addOnAttachStateChangeListener(this)
            if (host.isAttachedToWindow) onViewAttachedToWindow(host)
        }
    }

    private fun schedule() { owner.get()?.let { it.removeCallbacks(frame); it.postOnAnimation(frame) } }
    internal fun backdropChanged() {
        source = null; releasePixels()
        owner.get()?.invalidate()
    }
    private fun releasePixels() {
        paint.shader = null; shader = null; pixels = null; bitmap = null
        recording.clear()
        pendingOverlayRecording?.clear()
    }
    internal fun cancelTouch() {
        press.cancel()
        owner.get()?.let { it.removeCallbacks(frame); it.invalidate() }
    }
    internal fun touch(event: MotionEvent) {
        if (disposed || !params.touchEnabled || !ownerDomain.isCurrent(generation)) return
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> press.down(event.getPointerId(0), event.x, event.y, now)
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(press.activePointer())
                if (i < 0) return
                press.move(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> press.release(event.getPointerId(event.actionIndex), now)
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_OUTSIDE -> { cancelTouch(); return }
            else -> return
        }
        owner.get()?.invalidate()
        if (press.animating(now)) schedule()
    }

    override fun bindHost(view: View?) {
        val old = owner.get()
        if (view == null || view === old || disposed) return
        if (old != null) { onViewDetachedFromWindow(old); old.removeOnAttachStateChangeListener(this) }
        owner = WeakReference(view)
        view.addOnAttachStateChangeListener(this)
        if (view.isAttachedToWindow) onViewAttachedToWindow(view)
    }
    override fun onViewAttachedToWindow(v: View) {
        if (disposed || watching || !ownerDomain.isCurrent(generation)) return
        watching = true
        LiquidBackdrops.watch(this, v)
        touchAttempted = false
        v.invalidate()
    }
    override fun onViewDetachedFromWindow(v: View) {
        watching = false
        if (eventSource) LiquidTouchObserver.release(v, this)
        eventSource = false; touchAttempted = false
        LiquidBackdrops.forget(this)
        press.cancel(); v.removeCallbacks(frame)
        source = null; releasePixels()
        if (highlightShader != null) highlightPaint.shader = null
        highlightShader = null
    }
    // A property/parent translation can reuse the child's old GPU display list without
    // running Drawable.draw or dispatching OnScrollChanged. Check only actual drawing
    // traversals, never post a frame merely to poll the position while idle.
    internal fun refreshSamplingPosition() {
        if (disposed || failed || !watching || !ownerDomain.isCurrent(generation)) return
        val v = owner.get()?.takeIf { it.isAttachedToWindow && it.isShown } ?: return
        if (!recording.hasRecording) {
            // A sheet may attach during a native transition that has not yet established
            // an unambiguous source/order. Re-evaluate only on actual window traversals.
            // Invalidate once on each newly valid source/geometry, not every idle draw.
            val pending = pendingOverlayRecording ?: return
            val candidate = LiquidBackdrops.source(v, allowHostOverlay) ?: run {
                source = null; pending.clear(); return
            }
            val draw = candidate.drawable as? BitmapDrawable ?: return
            if (!mapping.update(candidate, v, draw, true)) { pending.clear(); return }
            if (source?.get() !== candidate || pending.changed(mapping.geometry)) {
                source = WeakReference(candidate)
                pending.mark(mapping.geometry)
                v.invalidate()
            }
            return
        }
        val image = source?.get()
        val draw = image?.drawable as? BitmapDrawable
        if (image == null || draw == null || !LiquidBackdrops.isSourceFor(v, image, allowHostOverlay) ||
            draw.bitmap !== bitmap || !mapping.update(image, v, draw, allowHostOverlay)) {
            source = null
            releasePixels()
            v.invalidate()
            return
        }
        // Compare with the last frame actually recorded, not the last pre-draw callback.
        // Sub-pixel motions are accumulated, and unchanged traversals never invalidate.
        if (recording.changed(mapping.geometry)) v.invalidate()
    }
    override fun dispose() {
        if (disposed) return
        disposed = true
        owner.get()?.let { onViewDetachedFromWindow(it); it.removeOnAttachStateChangeListener(this); it.invalidate() }
        owner.clear()
    }
    fun bindDecoration(owner: Any) { groupShape.bind(owner) }
    override fun beginFrame() { cursor = 0 }

    // For ordinary framework views, consume only the existing Drawable state/hotspot updates.
    override fun isStateful() = params.touchEnabled
    override fun setHotspot(x: Float, y: Float) {
        hotX = x; hotY = y
        if (!eventSource && params.touchEnabled && press.activePointer() == 0) {
            press.move(0, x, y); invalidateSelf()
        }
    }
    override fun onStateChange(state: IntArray): Boolean {
        if (disposed || !params.touchEnabled || eventSource || source?.get() == null) return false
        val now = SystemClock.uptimeMillis()
        val held = android.R.attr.state_pressed in state
        if (held && press.activePointer() < 0) press.down(0, hotX, hotY, now)
        else if (!held && press.activePointer() >= 0) press.release(0, now)
        else return false
        schedule(); invalidateSelf(); return true
    }
    override fun endFrame() = Unit

    internal fun updateCornerRadius(radius: Float) {
        if (cornerPx == radius || !radius.isFinite()) return
        cornerPx=radius.coerceAtLeast(0f)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        path.rewind()
        val r = cornerPx.coerceIn(0f, minOf(rect.width(), rect.height()).coerceAtLeast(0f) / 2f)
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        drawSurface(canvas, rect, path, r, r)
    }
    override fun drawGroup(canvas: Canvas, rect: RectF, path: Path) {
        if (groupShape.read(rect, cursor++, path)) {
            val resolvedPath = groupShape.applyCustomPath(rect, path, cardCorners, density)
            drawSurface(canvas, rect, resolvedPath,
                if (groupShape.topRounded) groupShape.radius else 0f,
                if (groupShape.bottomRounded) groupShape.radius else 0f)
        } else drawSurface(canvas, rect, path, cornerPx, cornerPx)
    }
    private fun drawSurface(canvas: Canvas, rect: RectF, path: Path, topRadius: Float, bottomRadius: Float) {
        if (disposed || rect.isEmpty || !ownerDomain.isCurrent(generation)) return
        if (!failed && (params.needsBackdrop || fullBackdrop) &&
            Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated) {
            drawRefraction(canvas, rect, path, topRadius, bottomRadius)
        }
        // An explicit ARGB base layer covers the exact card shape even without a sampleable
        // backdrop. At alpha zero we never draw the color, including the transparent center.
        if (basePaint.alpha != 0) canvas.drawPath(path, basePaint)
        if (params.highlightEnabled && !highlightFailed && Build.VERSION.SDK_INT >= 33 &&
            canvas.isHardwareAccelerated) {
            drawHighlight(canvas, rect, path, topRadius, bottomRadius)
        }
    }

    private fun drawHighlight(canvas: Canvas, rect: RectF, path: Path, topRadius: Float, bottomRadius: Float) {
        try {
            val program = highlightShader ?: RuntimeShader(LENS_HIGHLIGHT).also { highlightShader = it }
            program.setFloatUniform("box",rect.left,rect.top,rect.right,rect.bottom)
            program.setFloatUniform("corner",topRadius,bottomRadius)
            // Density-aware sub-dp lip; antialias the stroke's inward falloff and
            // use the same native path, so nothing spills over rectangular/rounded corners.
            program.setFloatUniform("lipWidth", params.highlightWidthDp * density)
            program.setFloatUniform("highlightStrength", params.highlightStrength / 100f)
            highlightPaint.shader = program
            canvas.drawPath(path, highlightPaint)
        } catch (_: RuntimeException) {
            highlightFailed = true
            highlightPaint.shader = null
            highlightShader = null
        }
    }

    private fun drawRefraction(canvas: Canvas, rect: RectF, path: Path, topRadius: Float, bottomRadius: Float) {
        val v = owner.get() ?: return
        val sample = composeWallpaper
        val texture = if (sample != null && !sample.isRecycled && v.width > 0 && v.height > 0) {
            // The caller supplies the actual full-window wallpaper, never app content.
            val scale = maxOf(v.width.toFloat() / sample.width, v.height.toFloat() / sample.height)
            mapping.local.setScale(scale, scale)
            mapping.local.postTranslate((v.width - sample.width * scale) / 2f, (v.height - sample.height * scale) / 2f)
            mapping.viewport.set(0f, 0f, v.width.toFloat(), v.height.toFloat())
            if (wallpaperBrightness < 1f && paint.colorFilter == null) {
                val factor = wallpaperBrightness.coerceIn(0f, 1f)
                paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(factor, factor, factor, 1f) })
            }
            sample
        } else {
            val image = source?.get()?.takeIf { LiquidBackdrops.isSourceFor(v, it, allowHostOverlay) }
                ?: LiquidBackdrops.source(v, allowHostOverlay)?.also { source = WeakReference(it) } ?: return
            val drawable = image.drawable as? BitmapDrawable ?: return
            if (!mapping.update(image, v, drawable, allowHostOverlay)) return
            drawable.bitmap
        }
        if (observeHost && !touchAttempted && ownerDomain === MaterialHookDomains.card && params.touchEnabled) {
            touchAttempted = true
            eventSource = LiquidTouchObserver.bind(v, this)
        }
        val amp = if (params.touchEnabled && rect.contains(press.x, press.y)) press.amplitude(SystemClock.uptimeMillis()) else 0f
        if (!fullBackdrop && params.blurRadiusDp == 0 && params.refractionStrength == 0 && amp == 0f) { recording.clear(); return }
        try {
            val program = shader ?: RuntimeShader(liquidLensShaderSource(
                blurred = params.blurRadiusDp > 0,
                fullBackdrop = fullBackdrop,
                dispersion = params.dispersionStrength,
                refraction = params.refractionStrength,
            )).also {
                if (params.blurRadiusDp > 0) it.setFloatUniform("blurRadius", params.blurRadiusDp * density)
                shader = it
            }
            val imagePixels = pixels?.takeIf { bitmap === texture } ?: BitmapShader(texture,
                Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                }.also { bitmap = texture; pixels = it }
            imagePixels.setLocalMatrix(mapping.local)
            program.setInputShader("wallpaper", imagePixels)
            program.setFloatUniform("box",rect.left,rect.top,rect.right,rect.bottom)
            program.setFloatUniform("corner",topRadius,bottomRadius)
            program.setFloatUniform("edge",params.edgeWidthDp * density)
            program.setFloatUniform("amount",params.refractionStrength / 100f)
            program.setFloatUniform("concentration",params.edgeConcentration / 100f)
            program.setFloatUniform("maxWarp",40f * density)
            program.setFloatUniform("reach",params.touchRangeDp * density)
            program.setFloatUniform("pressAmount",params.touchStrength / 100f)
            program.setFloatUniform("touch",press.x,press.y,amp)
            if (lensDispersionEnabled(params.dispersionStrength,params.refractionStrength)) {
                if (mapping.viewport.isEmpty) return
                program.setFloatUniform("dispersionPx",lensDispersionPixels(params.dispersionStrength,density))
                program.setFloatUniform("dispersionViewport",mapping.viewport.left,mapping.viewport.top,
                    mapping.viewport.right,mapping.viewport.bottom)
            }
            paint.shader = program
            // Use OEM's exact path for group rows, including partially rounded sections.
            val save = canvas.save()
            try { if (canvas.clipRect(mapping.viewport)) canvas.drawPath(path, paint) }
            finally { canvas.restoreToCount(save) }
            recording.mark(mapping.geometry)
        } catch (_: RuntimeException) {
            // Unsupported drivers leave a truly transparent card, never a solid black fill.
            failed = true; releasePixels()
            if (eventSource) LiquidTouchObserver.release(v, this)
            eventSource = false; cancelTouch()
        }
    }
    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha.coerceIn(0,255)
        basePaint.alpha = (params.baseColorArgb ushr 24) * paint.alpha / 255
        if (params.highlightEnabled) highlightPaint.alpha = paint.alpha
        invalidateSelf()
    }
    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter; basePaint.colorFilter = filter
        if (params.highlightEnabled) highlightPaint.colorFilter = filter
        invalidateSelf()
    }
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
