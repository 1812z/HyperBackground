package com.ciallo.hyperbackground.hook.materials.bar

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import kotlin.math.min

// All MIUI blur setters target this disposable zero-measured view, never the host navigation bar.
// Keeping only a weak reference avoids the value->child->parent cycle in the weak host map.
internal class BottomGradientLayer(val navigator: Boolean) {
    private var child = WeakReference<View>(null)
    private var height = -1
    private var radius = -1f
    private var failed = false

    fun update(host: ViewGroup, api: BottomBlurApi?, enabled: Boolean, strength: Int, opacity: Int): Boolean {
        val effectiveRadius = min(strength.coerceIn(0, 100) * host.resources.displayMetrics.density, 400f)
        if (!enabled || failed || api == null || host.width <= 0 || host.height <= 0 ||
            effectiveRadius <= 0f || opacity <= 0
        ) {
            remove(host)
            return false
        }
        try {
            val view = child.get()?.takeIf { it.parent === host } ?: View(host.context).also {
                it.isClickable = false
                it.isFocusable = false
                it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                // Append (do not shift MIUIX child indices); render below the navigation items.
                it.translationZ = -host.resources.displayMetrics.density
                it.visibility = View.INVISIBLE
                host.addView(it, 0, 0) // generate the host's own LayoutParams, measured size 0×0
                child = WeakReference(it)
            }
            if (view.width != host.width || view.height != host.height)
                view.layout(0, 0, host.width, host.height)
            if (height != host.height || radius != effectiveRadius) {
                api.apply(view, host.height, effectiveRadius)
                height = host.height
                radius = effectiveRadius
            }
            view.alpha = opacity.coerceIn(0, 100) / 100f
            view.visibility = View.VISIBLE
            return true
        } catch (failure: Exception) {
            failed = true
            remove(host)
            throw failure
        }
    }

    fun showing(): Boolean = child.get()?.visibility == View.VISIBLE

    fun remove(host: ViewGroup) {
        val view = child.get()
        child.clear()
        height = -1
        radius = -1f
        if (view?.parent === host) host.removeView(view)
    }

    companion object {
        private class MutedBackground(original: Drawable) : DrawableWrapper(original) {
            override fun draw(canvas: Canvas) = Unit
        }

        // Keep the latest host drawable including its original padding/state, not a guessed
        // setGradientBackground(true). New OEM writes always take precedence over an old snapshot.
        fun mask(view: View, suppress: Boolean) {
            val current = view.background ?: return
            if (suppress && current !is MutedBackground) view.background = MutedBackground(current)
            if (!suppress && current is MutedBackground) view.background = current.drawable
        }
    }
}

internal class BottomBlurApi private constructor(
    private val mode: java.lang.reflect.Method,
    private val viewMode: java.lang.reflect.Method,
    private val type: java.lang.reflect.Method?,
    private val gradient: java.lang.reflect.Method?,
    private val radius: java.lang.reflect.Method?,
) {
    fun apply(view: View, height: Int, value: Float) {
        mode.invoke(view, 1)
        viewMode.invoke(view, 1)
        type?.invoke(view, 2)
        if (gradient != null) {
            gradient.invoke(view, floatArrayOf(0f, 0f, 0f, 0f, height.toFloat(), value), 1)
        } else {
            radius?.invoke(view, value.toInt())
        }
    }

    companion object {
        fun resolve(): BottomBlurApi? {
            val api = View::class.java
            fun intMethod(name: String) = runCatching { api.getMethod(name, Int::class.javaPrimitiveType) }.getOrNull()
            val gradient = runCatching {
                api.getMethod("setBackgroundGradientBlurParams", FloatArray::class.java, Int::class.javaPrimitiveType)
            }.getOrNull()
            val radius = intMethod("setMiBackgroundBlurRadius")
            if (gradient == null && radius == null) return null
            return BottomBlurApi(
                intMethod("setMiBackgroundBlurMode") ?: return null,
                intMethod("setMiViewBlurMode") ?: return null,
                intMethod("setMiBackgroundBlurType"), gradient, radius,
            )
        }
    }
}
