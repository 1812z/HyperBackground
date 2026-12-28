package com.ciallo.hyperbackground.hook.materials.topbar

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import java.lang.ref.WeakReference
import java.lang.reflect.Method

internal class TopBarScroll : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private var barRef: WeakReference<View>? = null
    private var observer: ViewTreeObserver? = null
    private var previous: Float? = null

    fun observe(bar: View) {
        if (barRef?.get() === bar) return
        barRef = WeakReference(bar)
        bar.addOnAttachStateChangeListener(this)
        if (bar.isAttachedToWindow) onViewAttachedToWindow(bar)
    }

    override fun onViewAttachedToWindow(v: View) {
        observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
    }

    override fun onViewDetachedFromWindow(v: View) {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
        previous = null
    }

    fun dispose(bar: View) {
        onViewDetachedFromWindow(bar)
        bar.removeOnAttachStateChangeListener(this)
        barRef = null
    }

    // MIUIX can settle a header without dispatching nested scroll callbacks.
    // Observe frames already scheduled by the window, never start a polling loop.
    override fun onPreDraw(): Boolean {
        val bar = barRef?.get() ?: return true
        if (!bar.isShown) return true
        val current = runCatching { fraction(bar) }.getOrNull()
        if (current != previous) {
            previous = current
            bar.invalidate()
        }
        return true
    }

    private var target: WeakReference<View>? = null
    private var child: WeakReference<View>? = null
    private val location = IntArray(2)
    private var resolved = false
    private var offset: Method? = null

    fun bind(view: View) {
        if (target?.get() === view && child?.get()?.isAttachedToWindow == true) return
        target = WeakReference(view)
        val content = if (view.javaClass.name == "miuix.nestedheader.widget.NestedHeaderLayout")
            runCatching { view.javaClass.getMethod("getScrollableView").invoke(view) as? View }.getOrNull() ?: view
        else view
        val found = scrollChild(content, 0)
        resolved = found != null
        val list = found ?: content
        child = WeakReference(list)
        // RecyclerView publishes its offset. ScrollView moves its own viewport.
        offset = runCatching { list.javaClass.getMethod("computeVerticalScrollOffset") }.getOrNull()
    }

    private fun scrollChild(view: View, depth: Int): View? {
        if (view is android.widget.ScrollView || view.javaClass.name.endsWith("RecyclerView") ||
            view.javaClass.name.endsWith("NestedScrollView")) return view
        if (depth >= 4 || view !is ViewGroup) return null
        for (index in 0 until minOf(view.childCount, 8)) {
            val child = view.getChildAt(index)
            if (child.isShown) scrollChild(child, depth + 1)?.let { return it }
        }
        return null
    }

    fun fraction(bar: View): Float? {
        val view = child?.get() ?: return null
        if (!view.isShown || view.rootView !== bar.rootView) return null
        // Only a verified scrolling child can report a reliable zero at the top.
        val pixels = runCatching { offset?.invoke(view) as? Int }.getOrNull()
        val density = bar.resources.displayMetrics.density
        val listProgress = measuredTopBlur(pixels, view.scrollY, density, resolved && !view.canScrollVertically(-1))
        // MIUIX moves the entire scrolling viewport under the header before the
        // first row scrolls. Use window coordinates so parent translations count.
        if (!resolved || target?.get()?.javaClass?.name != "miuix.nestedheader.widget.NestedHeaderLayout")
            return listProgress
        bar.getLocationInWindow(location)
        val bottom = location[1] + bar.height
        view.getLocationInWindow(location)
        val overlap = bottom - location[1] - view.paddingTop
        return headerBlurProgress(overlap, listProgress, density)
    }
}

internal fun measuredTopBlur(offset: Int?, scrollY: Int, density: Float, atTop: Boolean = false): Float? {
    if (atTop) return 0f
    val distance = offset?.takeIf { it > 0 } ?: scrollY.takeIf { it > 0 } ?: return null
    return topBlurFraction(distance, density)
}

internal fun topBlurFraction(offsetPx: Int, density: Float): Float =
    (offsetPx / (48f * density).coerceAtLeast(1f)).coerceIn(0f, 1f)

internal fun headerBlurProgress(overlap: Int, list: Float?, density: Float): Float? =
    (overlap + 4f * density).let { distance ->
        if (distance <= 0f) list else maxOf((distance / (48f * density).coerceAtLeast(1f)).coerceAtMost(1f), list ?: 0f)
    }
