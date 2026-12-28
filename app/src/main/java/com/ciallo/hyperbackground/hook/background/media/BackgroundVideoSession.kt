package com.ciallo.hyperbackground.hook.background.media

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.config.openFile
import java.io.IOException

/** Owns the TextureView, player and descriptor for one media host. */
internal class BackgroundVideoSession(
    private val host: FrameLayout,
    private val source: BackgroundContract.Source,
    private val hostResumed: () -> Boolean,
    private val isInactive: () -> Boolean,
    private val onFailure: () -> Unit,
    private val onFrame: () -> Unit,
    private val onReady: () -> Unit,
) : TextureView.SurfaceTextureListener {
    private val context get() = host.context
    private var textureView: TextureView? = null
    private var mediaPlayer: MediaPlayer? = null
    private var dataDescriptor: ParcelFileDescriptor? = null
    private var videoWidth = 0
    private var videoHeight = 0
    private var videoFrameAvailable = false
    private var videoBrightnessMask: View? = null

    fun resume() {
        mediaPlayer?.let { player ->
            try {
                player.start()
            } catch (_: IllegalStateException) {
                // The asynchronous prepare callback will start it later.
            }
        }
    }

    fun stop() {
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.pause()
            } catch (_: IllegalStateException) {
                // Already released or still preparing.
            }
        }
    }

    fun create() {
        val view = TextureView(context)
        textureView = view
        view.isOpaque = false
        view.surfaceTextureListener = this
        host.addView(
            view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        )
        applyVideoBrightness()
    }

    // 视频亮度：TextureView 无法用 colorFilter，故用叠加半透明遮罩近似——变暗叠黑、提亮叠白（封顶
    // 0.5 防过曝）。遮罩仅创建时加一次，随内容通道透明度自然生效。
    private fun applyVideoBrightness() {
        val b = source.brightness
        if (b == BackgroundContract.BRIGHTNESS_DEFAULT) return
        val overlayColor: Int
        val overlayAlpha: Float
        if (b < BackgroundContract.BRIGHTNESS_DEFAULT) {
            overlayColor = 0xFF000000.toInt()
            overlayAlpha = 1f - b / 100f // 0..1（越暗越黑）
        } else {
            overlayColor = 0xFFFFFFFF.toInt()
            overlayAlpha = minOf(0.5f, b / 100f - 1f) // 0..0.5（越亮越白，封顶）
        }
        val mask = View(context)
        videoBrightnessMask = mask
        // An empty TextureView must not darken the system background while video is preparing.
        mask.visibility = View.INVISIBLE
        mask.setBackgroundColor(overlayColor)
        mask.alpha = overlayAlpha
        mask.isClickable = false
        mask.isFocusable = false
        host.addView(
            mask, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        )
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        startPlayer(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        updateVideoTransform()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        releasePlayer()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (isInactive()) return
        onFrame()
        if (videoFrameAvailable) return
        videoFrameAvailable = true
        videoBrightnessMask?.visibility = View.VISIBLE
        host.post { onReady() }
    }

    private fun startPlayer(surfaceTexture: SurfaceTexture) {
        releasePlayer()
        try {
            val descriptor = source.openFile()
            dataDescriptor = descriptor

            val player = MediaPlayer()
            mediaPlayer = player
            player.setDataSource(descriptor.fileDescriptor)
            val surface = Surface(surfaceTexture)
            player.setSurface(surface)
            surface.release()
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.setOnVideoSizeChangedListener { _, width, height ->
                videoWidth = width
                videoHeight = height
                updateVideoTransform()
            }
            player.setOnPreparedListener { mp ->
                closeDescriptor()
                videoWidth = mp.videoWidth
                videoHeight = mp.videoHeight
                updateVideoTransform()
                if (hostResumed()) mp.start()
            }
            player.setOnErrorListener { _, what, extra ->
                onFailure()
                Log.e(TAG, "Video background failed: $what/$extra")
                closeDescriptor()
                true
            }
            player.prepareAsync()
        } catch (error: Throwable) {
            onFailure()
            Log.e(TAG, "Cannot start video background", error)
            releasePlayer()
        }
    }

    private fun updateVideoTransform() {
        val view = textureView ?: return
        if (videoWidth <= 0 || videoHeight <= 0) return
        val viewWidth = view.width
        val viewHeight = view.height
        if (viewWidth <= 0 || viewHeight <= 0) return

        // 单一缩放模式（与图片一致）：TextureView 默认 FIT_XY 铺满，先以贴满基准(cover)×zoom 得到目标尺寸，
        // 再用矩阵把默认铺满还原成该尺寸，最后按横纵向焦点定位。
        // 缩放大小 1-200 → 倍数 0.01-2.0（100=贴满基准，>100 放大溢出、<100 缩小留边）。
        val zoom = source.zoom / 100f
        val baseScale = maxOf(
            viewWidth.toFloat() / videoWidth,
            viewHeight.toFloat() / videoHeight,
        ) // cover 基准
        val scaledWidth = videoWidth * baseScale * zoom
        val scaledHeight = videoHeight * baseScale * zoom
        // 相对「默认铺满」的缩放系数（默认铺满 = viewW×viewH）。
        val scaleX = scaledWidth / viewWidth
        val scaleY = scaledHeight / viewHeight
        val fx = source.focusX.coerceIn(0, 100) / 100f
        val fy = source.focusY.coerceIn(0, 100) / 100f

        val matrix = Matrix()
        // 绕左上角缩放，再按焦点平移定位：(view - scaled) * focus，放大/缩小都成立，默认 0.5 居中。
        matrix.setScale(scaleX, scaleY, 0f, 0f)
        matrix.postTranslate((viewWidth - scaledWidth) * fx, (viewHeight - scaledHeight) * fy)
        view.setTransform(matrix)
    }

    private fun releasePlayer() {
        closeDescriptor()
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            try {
                player.setSurface(null)
                player.reset()
            } catch (_: Throwable) {
                // Ignore stale player state.
            }
            try {
                player.release()
            } catch (_: Throwable) {
                // Ignore stale player state.
            }
        }
    }

    private fun closeDescriptor() {
        val descriptor = dataDescriptor
        dataDescriptor = null
        if (descriptor != null) {
            try {
                descriptor.close()
            } catch (_: IOException) {
                // Nothing else to do.
            }
        }
    }

    fun dispose() {
        releasePlayer()
        textureView?.setSurfaceTextureListener(null)
    }

    companion object {
        private const val TAG = "HyperBackground"
    }
}
