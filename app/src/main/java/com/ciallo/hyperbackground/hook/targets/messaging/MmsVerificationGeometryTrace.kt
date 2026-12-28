package com.ciallo.hyperbackground.hook.targets.messaging

import android.graphics.Rect
import android.util.Log
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.hook.runtime.HookRuntime

/** Bounded V32 geometry diagnostics: positions/sizes only. Do not inspect any model,
 * adapter data, text, accessibility labels, identity or screenshot. */
internal object MmsVerificationGeometryTrace {
    private var remaining = 4
    private val seenRoutes = HashSet<String>()
    private val roles = listOf("msg_info_layout","message_body_list","bubble")
    fun record(row: View, route: String, plate: Rect? = null, clip: Rect? = null) {
        if (remaining == 0 || row.width <= 0 || row.height <= 0 || !row.isAttachedToWindow) return
        remaining--
        seenRoutes.add(route)
        val position = IntArray(2)
        row.getLocationOnScreen(position)
        val lp = row.layoutParams as? ViewGroup.MarginLayoutParams
        val regions = roles.joinToString(";") { role ->
            val id = row.resources.getIdentifier(role,"id",MmsVerificationCards.PACKAGE)
            val child = if(id==0) null else row.findViewById<View>(id)
            if (child == null || child.parent !== row || child.visibility != View.VISIBLE)
                "$role=hidden"
            else "$role=y${child.y.toInt()},h${child.height}"
        }
        HookRuntime.module().log(Log.DEBUG,"HyperBackgroundCards",
            "OTP geometry V32 route=$route row=${position[0]},${position[1]},${row.width}x${row.height}" +
                " scrollY=${row.scrollY} translationY=${row.translationY} padding=${row.paddingTop}/${row.paddingBottom}" +
                " margins=${lp?.topMargin}/${lp?.bottomMargin} plate=$plate canvasClip=$clip regions=$regions")
    }
    fun routeSeen(route: String) = route in seenRoutes
}
