package com.ciallo.hyperbackground.hook.targets.calendar

import android.view.MotionEvent
import android.view.View
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.runtime.HookRuntime

/** The month face is deliberately behind the real controls. Observe only Xiaomi's already
 * overridden home dispatcher; never forward a synthetic click or replace gesture handling. */
internal class CalendarTouchBridge {
    private val domain = MaterialHookDomain()
    private var owner: View? = null
    private var face: View? = null
    private var following = false
    private val a = IntArray(2)
    private val b = IntArray(2)

    fun update(home: View, plate: View, allowInherited: Boolean = false) {
        val lens = plate.background as? LiquidCardDrawable
        if (lens?.params?.touchWave != true) { clear(); return }
        if (domain.isActive && owner === home && face === plate) return
        clear()
        val dispatch = runCatching {
            if (allowInherited) home.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
            else home.javaClass.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
        }.getOrNull() ?: return
        owner = home
        face = plate
        runCatching {
            domain.enable {
                domain.hook(HookRuntime.module(), dispatch).intercept { chain ->
                    if (chain.thisObject === owner) {
                        (chain.getArg(0) as? MotionEvent)?.let { observe(home, plate, it) }
                    }
                    chain.proceed()
                }
            }
        }.onFailure { clear() }
    }

    private fun observe(home: View, plate: View, event: MotionEvent) {
        val lens = plate.background as? LiquidCardDrawable ?: return
        if (!following && event.actionMasked != MotionEvent.ACTION_DOWN) return
        home.getLocationInWindow(a)
        plate.getLocationInWindow(b)
        val dx = (a[0] - b[0]).toFloat()
        val dy = (a[1] - b[1]).toFloat()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            following = event.x + dx >= 0 && event.x + dx < plate.width &&
                event.y + dy >= 0 && event.y + dy < plate.height
            if (!following) return
        }
        val local = MotionEvent.obtain(event)
        try { local.offsetLocation(dx, dy); lens.touch(local) } finally { local.recycle() }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) following = false
    }

    fun clear() {
        if (following) (face?.background as? LiquidCardDrawable)?.cancelTouch()
        following = false; face = null; owner = null
        if (domain.isActive) domain.disable {}
    }
}
