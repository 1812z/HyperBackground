package com.ciallo.hyperbackground.hook.background.media

import com.ciallo.hyperbackground.hook.background.config.openFile

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.media.BackgroundImageLoader

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import com.ciallo.hyperbackground.util.FirstFrameCallback
import java.util.concurrent.Callable
import java.util.concurrent.Future

internal class BackgroundMediaView(
    context: Context,
    private val source: BackgroundContract.Source,
) : FrameLayout(context) {

    private var imageView: ImageView? = null
    private val initialLoad = com.ciallo.hyperbackground.hook.runtime.StartupTiming.start()
    private var cacheHit = false
    private var imageDrawable: Drawable? = null
    private var imageLayoutListener: View.OnLayoutChangeListener? = null
    private var lastImageDisplayBounds: RectF? = null
    private var lastImageDisplayScale = 1f
    private var hostResumed = true
    private var disposed = false
    val isDisposed: Boolean get() = disposed
    private var imageTask: Future<*>? = null
    private var videoSession: BackgroundVideoSession? = null
    private val firstFrame = FirstFrameCallback(this)
    val hasRenderedFrame: Boolean get() = firstFrame.isReady
    var onFirstFrame: (() -> Unit)?
        get() = firstFrame.onReady
        set(value) { firstFrame.onReady = value }
    var isReady = false
        private set
    var loadFailed = false
        private set
    var onImageDisplayBoundsChanged: ((RectF, Float) -> Unit)? = null
        set(value) {
            field = value
            val bounds = lastImageDisplayBounds
            if (value != null && bounds != null && !disposed) {
                value(RectF(bounds), lastImageDisplayScale)
            }
        }
    var onReady: (() -> Unit)? = null
        set(value) {
            field = value
            if (isReady && !disposed) value?.invoke()
        }

    init {
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO)
        isClickable = false
        isFocusable = false
        alpha = source.opacity / 100f
        if (Build.VERSION.SDK_INT >= 31 && source.blurEnabled && source.blurRadius > 0) {
            val radius = source.blurRadius.toFloat()
            setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        } else if (Build.VERSION.SDK_INT >= 31) {
            setRenderEffect(null)
        }
        if (source.isVideo()) {
            videoSession = BackgroundVideoSession(
                host = this,
                source = source,
                hostResumed = { hostResumed },
                isInactive = { disposed || loadFailed },
                onFailure = { loadFailed = true },
                onFrame = { firstFrame.afterDraw() },
                onReady = ::markReady,
            ).also { it.create() }
        } else {
            createImageView()
        }
    }

    fun sourceKey(): String = source.cacheKey()

    fun onHostResume() {
        hostResumed = true
        (imageDrawable as? AnimatedImageDrawable)?.start()
        videoSession?.resume()
    }

    fun onHostStop() {
        hostResumed = false
        (imageDrawable as? AnimatedImageDrawable)?.stop()
        videoSession?.stop()
    }

    fun dispose() {
        com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops.remove(this)
        com.ciallo.hyperbackground.hook.materials.compose.PageWallpaperSources.remove(this)
        disposed = true
        onReady = null
        onImageDisplayBoundsChanged = null
        lastImageDisplayBounds = null
        firstFrame.dispose()
        imageTask?.cancel(true)
        imageTask = null
        (imageDrawable as? AnimatedImageDrawable)?.stop()
        videoSession?.dispose()
        videoSession = null
        imageLayoutListener?.let { listener ->
            imageView?.removeOnLayoutChangeListener(listener)
        }
        imageLayoutListener = null
        removeAllViews()
    }

    private fun createImageView() {
        val view = object : ImageView(context) {
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                if (drawable != null && !loadFailed) firstFrame.afterDraw()
            }
        }
        imageView = view
        view.adjustViewBounds = false
        addView(
            view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        )
        val mediaKey = source.imageCacheKey()
        val cached = BackgroundImageLoader.cached(resources, mediaKey, source.zoom)
        if (cached != null) {
            cacheHit = true
            bindImage(cached)
            return
        }
        imageTask = BackgroundImageLoader.load(resources, mediaKey, source.zoom, source = {
            ImageDecoder.createSource(Callable {
                AssetFileDescriptor(source.openFile(), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
            })
        }) { result ->
            post {
                if (!disposed) result.fold(::bindImage) {
                    loadFailed = true
                    Log.e(TAG, "Cannot decode background", it)
                }
            }
        }
    }

    private fun bindImage(drawable: Drawable) {
        imageDrawable = drawable
        imageView?.setImageDrawable(drawable)
        // Sampling is opt-in for an unfiltered static image. Do not replace native blur,
        // opacity, video or animated content with a stale/raw wallpaper frame.
        if (drawable is android.graphics.drawable.BitmapDrawable && source.opacity == 100 && (!source.blurEnabled || source.blurRadius == 0) && source.brightness == 100) {
            imageView?.let { com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops.publish(this, it) }
        }
        applyImageBrightness()
        applyImageScale()
        if (drawable is android.graphics.drawable.BitmapDrawable) {
            imageView?.let { com.ciallo.hyperbackground.hook.materials.compose.PageWallpaperSources.publish(this,it,if (source.blurEnabled) source.blurRadius.toFloat() else 0f) }
        } else com.ciallo.hyperbackground.hook.materials.compose.PageWallpaperSources.remove(this)
        (drawable as? AnimatedImageDrawable)?.let {
            it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            if (hostResumed) it.start()
        }
        markReady()
    }

    private fun markReady() {
        if (disposed || isReady || loadFailed) return
        isReady = true
        com.ciallo.hyperbackground.hook.runtime.StartupTiming.mediaReady(initialLoad, cacheHit)
        onReady?.invoke()
    }

    // 背景亮度：对图片用 ColorMatrix 缩放 RGB 通道实现（100=原图，<100 变暗，>100 提亮），
    // 不改动原始 Drawable，GPU 处理、仅创建时设一次，无逐帧开销。
    private fun applyImageBrightness() {
        val view = imageView ?: return
        val b = source.brightness
        if (b == BackgroundContract.BRIGHTNESS_DEFAULT) {
            view.colorFilter = null
            return
        }
        val s = b / 100f
        val cm = ColorMatrix()
        cm.setScale(s, s, s, 1f)
        view.colorFilter = ColorMatrixColorFilter(cm)
    }

    // 仅首页（HOME）与拨号盘（CONTACTS_DIALPAD）提供缩放/定位滑块，用 MATRIX 微调；
    // 其它通道（全局二级页 GLOBAL、通讯录整页 CONTACTS 等）无缩放参数（zoom 恒 100、
    // focus 恒 50），直接用系统 CENTER_CROP 等比铺满并居中，既不出现矩阵错位，也不挂
    // layout 监听，省去逐帧布局回调开销。
    private fun applyImageScale() {
        val view = imageView ?: return
        imageLayoutListener?.let { view.removeOnLayoutChangeListener(it) }
        imageLayoutListener = null
        val matrixScaled = BackgroundContract.HOME == source.slot ||
            BackgroundContract.CONTACTS_DIALPAD == source.slot
        if (!matrixScaled) {
            view.scaleType = ImageView.ScaleType.CENTER_CROP
            view.imageMatrix = null
            return
        }
        // MATRIX 定位依赖 media 的屏幕坐标（getLocationOnScreen），需在布局后（进入视图树、位置确定）计算，
        // 故注册 layout 监听并兜底 post 到下一帧，确保定位一定落地。
        view.scaleType = ImageView.ScaleType.MATRIX
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateImageCropMatrix()
        }
        imageLayoutListener = listener
        view.addOnLayoutChangeListener(listener)
        updateImageCropMatrix()
        view.post { updateImageCropMatrix() }
    }

    // HOME：以自身视口为参照，scale=max(vw/dw,vh/dh)*zoom；100/50/50 与系统
    // CENTER_CROP 一致。拨号盘（CONTACTS_DIALPAD）沿用整屏宽度基准做纵向定位。
    private fun updateImageCropMatrix() {
        val view = imageView ?: return
        val drawable = imageDrawable ?: return
        if (view.scaleType != ImageView.ScaleType.MATRIX) return
        val dw = drawable.intrinsicWidth
        val dh = drawable.intrinsicHeight
        if (dw <= 0 || dh <= 0) return
        val vh = view.height
        if (vh <= 0) return // 视口高度未就绪，等布局监听 / post 回调再算
        val zoom = source.zoom.coerceIn(1, 200) / 100f

        if (BackgroundContract.HOME == source.slot) {
            val vw = view.width
            if (vw <= 0) return
            val baseScale = maxOf(vw.toFloat() / dw, vh.toFloat() / dh)
            val scale = baseScale * zoom
            val scaledW = dw * scale
            val scaledH = dh * scale
            val fx = source.focusX.coerceIn(0, 100) / 100f
            val fy = source.focusY.coerceIn(0, 100) / 100f
            val dx = (vw - scaledW) * fx
            val dy = (vh - scaledH) * fy
            val matrix = Matrix()
            matrix.setScale(scale, scale)
            matrix.postTranslate(Math.round(dx).toFloat(), Math.round(dy).toFloat())
            view.imageMatrix = matrix
            publishImageDisplayBounds(matrix, dw, dh, zoom)
            return
        }

        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        if (screenW <= 0) return
        val scale = screenW.toFloat() / dw * zoom
        val scaledW = dw * scale
        val scaledH = dh * scale
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val dx = (screenW - scaledW) / 2f - loc[0]
        val fy = source.focusY.coerceIn(0, 100) / 100f
        val dy = (vh - scaledH) * fy
        val matrix = Matrix()
        matrix.setScale(scale, scale)
        matrix.postTranslate(Math.round(dx).toFloat(), Math.round(dy).toFloat())
        view.imageMatrix = matrix
        publishImageDisplayBounds(matrix, dw, dh, zoom)
    }

    private fun publishImageDisplayBounds(matrix: Matrix, width: Int, height: Int, zoom: Float) {
        if (BackgroundContract.CONTACTS_DIALPAD != source.slot) return
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        matrix.mapRect(bounds)
        lastImageDisplayBounds = RectF(bounds)
        lastImageDisplayScale = zoom
        onImageDisplayBoundsChanged?.invoke(RectF(bounds), zoom)
    }

    override fun onDetachedFromWindow() {
        dispose()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "HyperBackground"
    }
}
