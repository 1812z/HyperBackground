package com.ciallo.hyperbackground.hook.targets.calendar

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** The decorated face is a child of a non-interactive backing; no native control is moved. */
internal class CalendarMonthPlate(context: Context) : FrameLayout(context) {
    val face = View(context)
    private var bounds = CalendarBounds(0, 0, 0, 0)
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
        face.isClickable = false
        addView(face, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    fun resize(bottom: Int, top: Int, side: Int) =
        resize(CalendarBounds(side, top, width - side, bottom))
    fun resize(rect: CalendarBounds) {
        bounds = rect
        placeFace(width, height)
    }
    private fun placeFace(w: Int, h: Int) {
        val l = bounds.left.coerceIn(0, w.coerceAtLeast(0))
        val r = bounds.right.coerceIn(l, w.coerceAtLeast(l))
        val t = bounds.top.coerceIn(0, h.coerceAtLeast(0))
        val b = bounds.bottom.coerceIn(t, h.coerceAtLeast(t))
        if (face.left != l || face.top != t || face.right != r || face.bottom != b) face.layout(l, t, r, b)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = placeFace(r - l, b - t)
}