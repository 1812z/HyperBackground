package com.ciallo.hyperbackground.hook.materials.liquid

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Only views constructed by our two wallpaper hosts may publish a source.
 * No screen capture, pixels of app content, or private View/RenderNode fields.
 */
internal object LiquidBackdrops {
    private val images = WeakHashMap<View, WeakReference<ImageView>>()
    private val lenses = WeakHashMap<LiquidCardDrawable, Unit>()
    // One observer per visible view tree, not one callback per card. Both collections
    // use weak identities and the listener never retains a root or an Activity.
    private val windows = WeakHashMap<ViewTreeObserver, SamplingWindow>()
    private val registrations = WeakHashMap<LiquidCardDrawable, WeakReference<ViewTreeObserver>>()

    private class SamplingWindow(observer: ViewTreeObserver) : ViewTreeObserver.OnPreDrawListener {
        private val tree = WeakReference(observer)
        val active = WeakHashMap<LiquidCardDrawable, Unit>()
        override fun onPreDraw(): Boolean {
            if (active.isEmpty()) {
                tree.get()?.let { windows.remove(it); if (it.isAlive) it.removeOnPreDrawListener(this) }
            } else {
                // No hierarchy discovery or frame scheduling. Check already recorded
                // liquid surfaces only during real passes that the host requested.
                for (lens in active.keys) lens.refreshSamplingPosition()
            }
            return true
        }
    }
    fun publish(layer: View, image: ImageView) {
        images[layer] = WeakReference(image)
        invalidateLayers()
    }
    fun remove(layer: View) { if (images.remove(layer) != null) invalidateLayers() }
    fun watch(lens: LiquidCardDrawable, host: View) {
        lenses[lens] = Unit
        if (!lens.params.needsBackdrop) return
        val observer = host.viewTreeObserver
        if (registrations[lens]?.get() === observer) return
        unregisterSampling(lens)
        val window = windows.getOrPut(observer) { SamplingWindow(observer).also(observer::addOnPreDrawListener) }
        window.active[lens] = Unit
        registrations[lens] = WeakReference(observer)
    }

    fun forget(lens: LiquidCardDrawable) {
        lenses.remove(lens)
        unregisterSampling(lens)
    }

    private fun unregisterSampling(lens: LiquidCardDrawable) {
        val observer = registrations.remove(lens)?.get() ?: return
        val window = windows[observer] ?: return
        window.active.remove(lens)
        if (window.active.isEmpty()) {
            windows.remove(observer)
            if (observer.isAlive) observer.removeOnPreDrawListener(window)
        }
    }
    private fun invalidateLayers() = lenses.keys.toList().forEach { it.backdropChanged() }

    /** Cached samples must still belong to a registered layer behind this view. */
    fun isSourceFor(host: View, image: ImageView, allowHostOverlay: Boolean = false): Boolean {
        if (allowHostOverlay) return overlaySource(host) === image
        val layer = image.parent as? View ?: return false
        if (images[layer]?.get() !== image || !layer.isShown || layer.alpha != 1f ||
            image.drawable !is BitmapDrawable || image.width <= 0 || !image.isShown) return false
        var branch = host
        while (true) {
            val group = branch.parent as? ViewGroup ?: return false
            if (layer.parent === group) {
                val index = group.indexOfChild(layer)
                return index >= 0 && index < group.indexOfChild(branch)
            }
            branch = group
        }
    }

    fun source(host: View, allowHostOverlay: Boolean = false): ImageView? {
        if (allowHostOverlay) return overlaySource(host)
        // Walk ancestors, nearest backdrop first. Require the media layer to paint behind
        // the current subtree; never borrow a previous Activity, sibling tab or popup.
        var branch = host
        while (true) {
            val group = branch.parent as? ViewGroup ?: return null
            var nearest = -1
            var candidate: ImageView? = null
            for ((layer, ref) in images) {
                if (layer.parent !== group || !layer.isShown || layer.alpha != 1f) continue
                val index = group.indexOfChild(layer)
                if (index <= nearest || index >= group.indexOfChild(branch)) continue
                val image = ref.get() ?: continue
                if (image.drawable !is BitmapDrawable || image.width <= 0 || !image.isShown) continue
                nearest = index
                candidate = image
            }
            if (candidate != null) return candidate
            branch = group
        }
    }

    /** A native SheetMaterialOwner can sit in a different subtree of its own Activity
     * DecorView. Only opt-in callers may look across those branches, and only at the
     * registered module image, never a window screenshot or another view's RenderNode.
     */
    private fun overlaySource(host: View): ImageView? {
        if (!host.isAttachedToWindow || !host.isShown ||
            host.rootView.javaClass.name != "com.android.internal.policy.DecorView") return null
        var candidate: ImageView? = null
        for ((layer, ref) in images) {
            val image = ref.get() ?: continue
            if (image.parent !== layer || !overlayEligible(host, image)) continue
            if (OverlayBackdropOrder.ambiguous(candidate, image)) return null
            candidate = image
        }
        return candidate
    }

    // All callers run on the host UI thread. Reuse temporary matrices/rectangles for the
    // handful of published wallpaper sources; no allocations or user-view-tree searches.
    private val sourceMatrix = FloatArray(9)
    private val sourceVisible = Rect()

    private fun overlayEligible(host: View, image: ImageView): Boolean {
        if (!image.isAttachedToWindow ||
            !OverlayBackdropOrder.sameWindow(host.rootView, image.rootView, host.windowToken, image.windowToken) ||
            !image.isShown || image.width <= 0 || image.height <= 0) return false
        val bitmap = image.drawable as? BitmapDrawable ?: return false
        if (bitmap.alpha != 255 || bitmap.bitmap.isRecycled || bitmap.bounds.isEmpty) return false
        if (!image.getLocalVisibleRect(sourceVisible) || sourceVisible.isEmpty) return false

        // A legacy View Animation or outline curve can draw pixels outside the public
        // property matrix / rectangular viewport. Reject those sources rather than guessing.
        // Follow only the two ancestor chains, not their descendant hierarchies.
        var sourceAncestor: View? = image
        var limit = 0
        while (sourceAncestor != null) {
            if (++limit > 48 || sourceAncestor.visibility != View.VISIBLE ||
                sourceAncestor.alpha != 1f || sourceAncestor.transitionAlpha != 1f ||
                // Decor clipping is also applied to the sheet in the same window.
                (sourceAncestor !== host.rootView && sourceAncestor.clipToOutline) ||
                sourceAncestor.animation?.hasEnded() == false ||
                !translationOnly(sourceAncestor)) return false
            sourceAncestor = sourceAncestor.parent as? View
        }
        var modalAncestor: View? = host
        limit = 0
        while (modalAncestor != null) {
            if (++limit > 48 || modalAncestor.visibility != View.VISIBLE || modalAncestor.alpha <= 0f ||
                modalAncestor.transitionAlpha <= 0f || modalAncestor.animation?.hasEnded() == false ||
                !modalAncestor.matrix.rectStaysRect()) return false
            modalAncestor = modalAncestor.parent as? View
        }

        // Walk from the modal outward to find the actual lowest common ancestor
        // and the two concrete direct child branches participating in its draw order.
        var modalBranch = host
        for (modalDepth in 0 until 48) {
            val common = modalBranch.parent as? ViewGroup ?: return false
            var sourceBranch: View = image
            for (sourceDepth in 0 until 48) {
                val parent = sourceBranch.parent as? ViewGroup ?: break
                if (parent === common) {
                    if (sourceBranch === modalBranch) return false
                    return drawOrderProven(common, sourceBranch, modalBranch)
                }
                sourceBranch = parent
            }
            modalBranch = common
        }
        return false
    }

    private fun translationOnly(view: View): Boolean {
        val matrix = view.matrix
        if (matrix.isIdentity) return true
        matrix.getValues(sourceMatrix)
        return sourceMatrix[Matrix.MSCALE_X] == 1f && sourceMatrix[Matrix.MSCALE_Y] == 1f &&
            sourceMatrix[Matrix.MSKEW_X] == 0f && sourceMatrix[Matrix.MSKEW_Y] == 0f &&
            sourceMatrix[Matrix.MPERSP_0] == 0f && sourceMatrix[Matrix.MPERSP_1] == 0f &&
            sourceMatrix[Matrix.MPERSP_2] == 1f
    }

    private fun drawOrderProven(common: ViewGroup, source: View, modal: View): Boolean {
        if (common.layoutTransition?.isRunning == true) return false
        val sourceIndex = common.indexOfChild(source)
        val modalIndex = common.indexOfChild(modal)
        val count = common.childCount
        // The verified sheet is a small overlay sibling. Reject huge/custom/invalid
        // orderings instead of scanning content or assuming insertion order is draw order.
        if (count !in 2..32 || sourceIndex < 0 || modalIndex <= sourceIndex) return false
        var sourceOrder = -1
        var modalOrder = -1
        var seen = 0L
        return runCatching {
            for (position in 0 until count) {
                val index = common.getChildDrawingOrder(position)
                if (index !in 0 until count) return false
                val bit = 1L shl index
                if ((seen and bit) != 0L) return false
                seen = seen or bit
                if (index == sourceIndex) sourceOrder = position
                if (index == modalIndex) modalOrder = position
            }
            OverlayBackdropOrder.behind(sourceIndex, modalIndex, sourceOrder, modalOrder, source.z, modal.z)
        }.getOrDefault(false)
    }
}

/** Matrices are reused across draws. Respect center-crop, density, zoom and ancestor scrolling. */
internal class BackdropMapping {
    private val world = Matrix()
    private val inverse = Matrix()
    private val scale = Matrix()
    private val imageToHost = Matrix()
    val local = Matrix()
    val viewport = RectF()
    private val visibleSource = Rect()
    // Four projected bitmap corners plus the current viewport, in host-local pixels.
    val geometry = FloatArray(12)

    fun update(image: ImageView, host: View, drawable: BitmapDrawable, clipSource: Boolean = false): Boolean {
        val b = drawable.bounds
        if (b.isEmpty || drawable.bitmap.isRecycled) return false
        world.reset()
        host.transformMatrixToGlobal(world)
        if (!world.invert(inverse)) return false
        world.reset()
        image.transformMatrixToGlobal(world)
        imageToHost.setConcat(inverse, world)
        if (clipSource) {
            // The actual visible viewport of the source's own image, not the modal's
            // backing texture or screenshot. Refuse skew/perspective clipping.
            if (!imageToHost.rectStaysRect() || !image.getLocalVisibleRect(visibleSource) ||
                !visibleSource.intersect(0, 0, image.width, image.height)) return false
            viewport.set(visibleSource)
        } else {
            viewport.set(0f, 0f, image.width.toFloat(), image.height.toFloat())
        }
        imageToHost.mapRect(viewport)
        imageToHost.preTranslate(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
        imageToHost.preConcat(image.imageMatrix)
        imageToHost.preTranslate(b.left.toFloat(), b.top.toFloat())
        scale.setScale(b.width().toFloat() / drawable.bitmap.width, b.height().toFloat() / drawable.bitmap.height)
        local.setConcat(imageToHost, scale)
        val w = drawable.bitmap.width.toFloat()
        val h = drawable.bitmap.height.toFloat()
        geometry[0] = 0f; geometry[1] = 0f
        geometry[2] = w; geometry[3] = 0f
        geometry[4] = w; geometry[5] = h
        geometry[6] = 0f; geometry[7] = h
        local.mapPoints(geometry, 0, geometry, 0, 4)
        geometry[8] = viewport.left; geometry[9] = viewport.top
        geometry[10] = viewport.right; geometry[11] = viewport.bottom
        return geometry.all { it.isFinite() }
    }
}
