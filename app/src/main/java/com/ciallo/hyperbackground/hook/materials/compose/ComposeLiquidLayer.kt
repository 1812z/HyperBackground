package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import android.graphics.RenderNode
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.hook.materials.liquid.BackdropMapping
import com.ciallo.hyperbackground.hook.materials.liquid.BackdropRecording
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Compose can replay a cached parent display list without entering drawBehind again.
 * Record only our card's material into a child RenderNode, never the host's contents.
 * Geometry changes can now replace that recording independently of parent recomposition. */
internal class ComposeLiquidLayer(
    private val host: View,
    private val wallpaper: Bitmap?,
    private val enabled: () -> Boolean,
    private val paint: (Canvas, Int, Int, Int, Int) -> Unit,
    private val originalColor: Int,
    private val sourceReplaced: () -> Unit,
    private val requiresSource: Boolean = false,
    private val appearance: () -> Any? = { null },
    private val externalAppearance: () -> Any? = { null },
    private val followsHyperLight: () -> Boolean = { false },
    private val invalidatePendingNode: ((Any) -> Boolean?)? = null,
) {
    private val layer = RenderNode("HyperBackground/ComposeLiquid")
    private val stamp = ComposeLiquidStamp()
    private var coordinates: WeakReference<Any>? = null
    private var windowOffset: ((Any) -> Long)? = null
    private var width = 0
    private var height = 0
    private var owner: ComposeLiquidWindow? = null
    private var sourceIdentity = -1L
    private var awaitingSource = false
    private var lastAppearance: Any? = null
    private var lastExternalAppearance: Any? = null
    fun requestsHyperLight() = enabled() && followsHyperLight()
    val usesRegisteredSource get() = wallpaper == null || wallpaper.isRecycled

    fun placed(value: Any, reader: (Any) -> Long) {
        coordinates = WeakReference(value)
        windowOffset = reader
    }

    fun draw(canvas: Canvas, w: Int, h: Int): Boolean {
        width = w
        height = h
        if (w <= 0 || h <= 0) return false
        val window = owner ?: ComposeLiquidWindow.observe(host, this).also { owner = it }
        // Includes the inline draw before the next window traversal starts.
        window.prime(usesRegisteredSource)
        refresh(window)
        if (requiresSource && usesRegisteredSource && window.frame == null) {
            // The host will record its original card fill, without referencing our
            // child RenderNode. Source-ready must invalidate that exact Compose node.
            awaitingSource = invalidatePendingNode != null
            return false
        }
        if (!layer.hasDisplayList()) return false
        canvas.drawRenderNode(layer)
        awaitingSource = false
        return true
    }

    fun refresh(window: ComposeLiquidWindow): Boolean {
        if (width <= 0 || height <= 0) return false
        val coords = coordinates?.get()
        val offset = coords?.let { c -> runCatching { windowOffset?.invoke(c) }.getOrNull() }
        // A recycled Lazy item may still have a cached display list: do not sample for
        // detached/unknown coordinates and do not turn a bogus offset into a real origin.
        val px = offset?.let { Float.fromBits((it ushr 32).toInt()) }
        val py = offset?.let { Float.fromBits(it.toInt()) }
        val valid = px != null && px.isFinite() && py != null && py.isFinite()
        val active = valid && enabled() &&
            (!requiresSource || !usesRegisteredSource || window.frame != null)
        val material = appearance()
        val external = externalAppearance()
        val x = if (valid) (px - window.origin[0]).roundToInt() else 0
        val y = if (valid) (py - window.origin[1]).roundToInt() else 0
        val direct = wallpaper?.takeUnless { it.isRecycled }
        val sourceGeneration = direct?.generationId?.toLong() ?: window.revision
        fun invalidateWhenReady(): Boolean {
            if (!awaitingSource || !active || coords == null) return false
            // null means resolver still pending. Success or failure ends this
            // attempt; a recycled node must never be retried on every frame.
            val result = invalidatePendingNode?.invoke(coords)
            if (result != null) awaitingSource = false
            return result == true
        }
        if (layer.hasDisplayList() && !stamp.changed(x, y, width, height, host.width, host.height,
                sourceGeneration, active) && lastAppearance === material && lastExternalAppearance === external)
            return invalidateWhenReady()
        if (direct == null && sourceIdentity != window.sourceIdentity) {
            sourceReplaced()
            sourceIdentity = window.sourceIdentity
        }
        layer.setPosition(0, 0, width, height)
        val recording = layer.beginRecording(width, height)
        try {
            if (active) paint(recording, x, y, width, height)
            else recording.drawColor(originalColor)
        } finally {
            layer.endRecording()
        }
        stamp.mark(x, y, width, height, host.width, host.height, sourceGeneration, active)
        lastAppearance = material
        lastExternalAppearance = external
        invalidateWhenReady()
        return true
    }

    fun abandon() {
        awaitingSource = false
        owner?.forget(this)
        owner = null
        runCatching { layer.discardDisplayList() }
    }

    fun release(window: ComposeLiquidWindow) {
        awaitingSource = false
        owner = null
        // A cached Compose draw list can still reference this node after unhook.
        // Explicitly restore its original fill instead of leaving a frozen sample.
        if (width > 0 && height > 0) {
            val recording = layer.beginRecording(width,height)
            try { recording.drawColor(originalColor) } finally { layer.endRecording() }
        }
    }
}

/** One listener per Compose host, invoked only on actual view-tree traversals. No
 * frame timer, screen capture, per-card Android listeners, or polling while idle. */
internal data class RegisteredComposeWallpaper(val bitmap: Bitmap,val matrix: Matrix,val viewport: RectF) {
    val soft = SoftWallpaperFrames()
}

internal class ComposeLiquidWindow private constructor(host: View) :
    ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private val view = WeakReference(host)
    private var tree: ViewTreeObserver? = null
    private val cards = WeakHashMap<ComposeLiquidLayer, Unit>()
    private val mapping = BackdropMapping()
    private val recorded = BackdropRecording()
    private var source: WeakReference<View>? = null
    private var pixels: WeakReference<Bitmap>? = null
    private var pixelGeneration = 0
    var frame: RegisteredComposeWallpaper? = null
        private set
    private var following = false
    fun forget(card: ComposeLiquidLayer) { cards.remove(card) }
    private fun syncFollowing(host: View) {
        val wanted = cards.keys.any { it.requestsHyperLight() }
        if (following == wanted) return
        following = wanted
        HyperLightSource.watch(host,wanted) { it.invalidate() }
    }
    var sourceIdentity = 0L
        private set
    var revision = 0L
        private set

    val origin = IntArray(2)
    private var originReady = false
    private var sourceReady = false

    // A large list can record many cards in a single Compose draw. Read the host
    // origin and registered wallpaper once, not once per row.
    fun prime(needsSource: Boolean) {
        val host = view.get() ?: return
        if (!originReady) { host.getLocationInWindow(origin); originReady = true }
        if (needsSource && !sourceReady) { syncSource(); sourceReady = true }
    }

    private fun syncSource() {
        val host = view.get() ?: return
        val image = LiquidBackdrops.source(host)
        val drawable = image?.drawable as? BitmapDrawable
        val valid = image != null && drawable != null && mapping.update(image, host, drawable)
        val bitmap = if (valid) drawable.bitmap else null
        if (bitmap == null && !recorded.hasRecording) return
        if (bitmap != null && image === source?.get() && bitmap === pixels?.get() &&
            bitmap.generationId == pixelGeneration && !recorded.changed(mapping.geometry)) return
        if (image !== source?.get() || bitmap !== pixels?.get() || bitmap == null) sourceIdentity++
        revision++
        source = image?.let(::WeakReference)
        pixels = bitmap?.let(::WeakReference)
        pixelGeneration = bitmap?.generationId ?: 0
        if (valid && bitmap != null) {
            frame = RegisteredComposeWallpaper(bitmap,Matrix(mapping.local),RectF(mapping.viewport))
            recorded.mark(mapping.geometry)
        } else {
            frame = null
            recorded.clear()
        }
    }

    override fun onPreDraw(): Boolean {
        val host = view.get() ?: return true
        if (cards.isEmpty()) { stop(host); return true }
        if (!host.isShown) return true
        originReady = false; sourceReady = false
        prime(cards.keys.any { it.usesRegisteredSource })
        syncFollowing(host)
        var changed = false
        val iterator = cards.keys.iterator()
        while (iterator.hasNext()) {
            val card = iterator.next()
            try {
                if (card.refresh(this)) changed = true
            } catch (_: RuntimeException) {
                // A destroyed hardware renderer must not take the host's traversal down.
                iterator.remove()
                runCatching { card.release(this) }.onFailure { card.abandon() }
                changed = true
            }
        }
        if (changed) host.invalidate()
        return true
    }
    override fun onViewAttachedToWindow(v: View) {
        if (tree === v.viewTreeObserver && tree?.isAlive == true) return
        tree = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
    }
    override fun onViewDetachedFromWindow(v: View) {
        tree?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        tree = null
        frame = null
        recorded.clear()
        sourceReady = false
        originReady = false
        revision++
        sourceIdentity++
        if (following) {
            following = false
            HyperLightSource.watch(v,false)
        }
    }
    private fun stop(host: View) {
        onViewDetachedFromWindow(host)
        host.removeOnAttachStateChangeListener(this)
        cards.keys.forEach { runCatching { it.release(this) }.onFailure { _ -> it.abandon() } }
        cards.clear()
        windows.remove(host)
        host.invalidate()
    }
    companion object {
        private val windows = WeakHashMap<View, ComposeLiquidWindow>()
        fun observe(host: View, layer: ComposeLiquidLayer): ComposeLiquidWindow {
            val window = windows.getOrPut(host) { ComposeLiquidWindow(host).also {
                host.addOnAttachStateChangeListener(it)
                if (host.isAttachedToWindow) it.onViewAttachedToWindow(host)
            } }
            window.cards[layer] = Unit
            return window
        }
        fun registeredFrame(host: View): RegisteredComposeWallpaper? = windows[host]?.frame
        fun invalidateAppearance() { windows.keys.toList().forEach { it.invalidate() } }
        fun release() { windows.keys.toList().forEach { host -> windows[host]?.stop(host) } }
    }
}
