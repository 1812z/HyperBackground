package com.ciallo.hyperbackground.hook.materials.render

import android.graphics.RectF
import java.lang.ref.WeakReference
import java.lang.reflect.Field

/**
 * CardItemDecoration passes CardArea.rect directly to the clip hook. Read the flags used
 * to build that exact path, with cached fields and O(1) access in normal draw order.
 * No RecyclerView traversal, adapter calls, stable-id lookup or per-frame item allocation.
 * Unknown/obfuscated decorations keep their exact supplied path instead.
 */
internal class NativeCardShape {
    private var owner: WeakReference<Any>? = null
    private var ownerType: Class<*>? = null
    private var areasField: Field? = null
    private var radiusField: Field? = null
    private var areaType: Class<*>? = null
    private var rectField: Field? = null
    private var topField: Field? = null
    private var bottomField: Field? = null
    var radius = 0f
        private set
    var topRounded = true
        private set
    var bottomRounded = true
        private set

    fun bind(value: Any) {
        if (owner?.get() !== value) owner = WeakReference(value)
        if (ownerType === value.javaClass) return
        ownerType = value.javaClass
        areasField = field(value.javaClass, "mCardAreas")
        radiusField = field(value.javaClass, "mCardRadius")
        areaType = null
    }

    fun unbind() { owner = null }

    fun read(rect: RectF, index: Int): Boolean {
        val value = owner?.get() ?: return false
        val areasAccess = areasField ?: return false
        val radiusAccess = radiusField ?: return false
        return try {
            val areas = areasAccess.get(value) as? List<*> ?: return false
            val area = areas.getOrNull(index) ?: return false
            if (areaType !== area.javaClass) {
                areaType = area.javaClass
                rectField = field(area.javaClass, "rect")
                topField = field(area.javaClass, "drawTopRoundCorner")
                bottomField = field(area.javaClass, "drawBottomRoundCorner")
            }
            // Identity check avoids ever applying another group's corner flags.
            if (rectField?.get(area) !== rect) return false
            val top = topField ?: return false
            val bottom = bottomField ?: return false
            radius = radiusAccess.getInt(value).toFloat().coerceAtLeast(0f)
            topRounded = top.getBoolean(area)
            bottomRounded = bottom.getBoolean(area)
            true
        } catch (_: ReflectiveOperationException) {
            areasField = null
            false
        } catch (_: IllegalArgumentException) {
            areasField = null
            false
        }
    }

    private fun field(type: Class<*>, name: String): Field? {
        var current: Class<*>? = type
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            } catch (_: SecurityException) {
                return null
            }
        }
        return null
    }
}
