package com.ciallo.hyperbackground.hook.targets.calendar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import java.util.WeakHashMap

/** Identify OEM flat backing fills only on previously validated calendar containers.
 * LayerDrawable/GradientDrawable/selector are used for white card fills on HyperOS 4. */
internal class CalendarNativeFill {
    private val cache = WeakHashMap<Drawable.ConstantState, Boolean>()

    fun opaqueNeutral(view: View, drawable: Drawable): Boolean {
        if (drawable is ColorDrawable) return accepts(drawable.color)
        // Do not mutate or draw the live stateful background; sample a detached clone once.
        val state = drawable.constantState ?: return false
        cache[state]?.let { return it }
        val result = runCatching {
            val copy = state.newDrawable(view.resources).mutate()
            copy.bounds = android.graphics.Rect(0, 0, 32, 32)
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            try {
                copy.draw(Canvas(bitmap))
                val center = bitmap.getPixel(16, 16)
                accepts(center) && listOf(8 to 8, 24 to 8, 8 to 24, 24 to 24).all { (x, y) ->
                    val color = bitmap.getPixel(x, y)
                    accepts(color) && kotlin.math.abs(Color.red(center) - Color.red(color)) <= 9
                }
            } finally { bitmap.recycle() }
        }.getOrDefault(false)
        cache[state] = result
        return result
    }

    private fun accepts(color: Int): Boolean =
        CalendarViewport.isOpaqueNeutral(Color.alpha(color), Color.red(color), Color.green(color), Color.blue(color))
}
