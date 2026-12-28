package com.ciallo.hyperbackground.hook.materials.render

import android.graphics.Path
import android.graphics.RectF
import com.ciallo.hyperbackground.appearance.CardCornerSettings
import java.lang.ref.WeakReference
import java.lang.reflect.Field

/**
 * MIUIX has two decoration families. CardItemDecoration submits its CardArea.rect
 * itself; PreferenceFragment.FrameDecoration constructs a new rect from the
 * group's vertical bounds. Never confuse the two or infer the group from draw order.
 */
internal class NativeCardShape {
    private var owner: WeakReference<Any>? = null
    private var ownerType: Class<*>? = null
    private var areasField: Field? = null
    private var radiusField: Field? = null
    private var obfuscated: ObfuscatedCardArea? = null
    private var frameGroups = false
    private var areaType: Class<*>? = null
    private var rectField: Field? = null
    private var topField: Field? = null
    private var bottomField: Field? = null
    private var typeField: Field? = null
    private val customPath = Path()
    private val customRadii = FloatArray(8)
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
            ?.takeIf { List::class.java.isAssignableFrom(it.type) }
        frameGroups = areasField == null
        if (frameGroups) {
            areasField = field(value.javaClass, "mCardGroups")
                ?.takeIf { List::class.java.isAssignableFrom(it.type) }
        }
        radiusField = field(value.javaClass, "mCardRadius")
            ?.takeIf { it.type == Int::class.javaPrimitiveType }
        obfuscated = if (areasField == null) ObfuscatedCardArea.resolve(value.javaClass) else null
        areaType = null
    }

    fun unbind() { owner = null }

    private fun resolveArea(area: Any): Boolean {
        if (areaType !== area.javaClass) {
            areaType = area.javaClass
            rectField = field(area.javaClass, if (frameGroups) "rectF" else "rect")
                ?.takeIf { it.type == RectF::class.java }
            topField = if (frameGroups) null else field(area.javaClass, "drawTopRoundCorner")
                ?.takeIf { it.type == Boolean::class.javaPrimitiveType }
            bottomField = if (frameGroups) null else field(area.javaClass, "drawBottomRoundCorner")
                ?.takeIf { it.type == Boolean::class.javaPrimitiveType }
            typeField = if (!frameGroups) null else field(area.javaClass, "type")
                ?.takeIf { it.type == Int::class.javaPrimitiveType }
        }
        return rectField != null && if (frameGroups) typeField != null else topField != null && bottomField != null
    }

    private fun matches(area: Any, rect: RectF): Boolean {
        if (!resolveArea(area)) return false
        val source = rectField?.get(area) as? RectF ?: return false
        return if (frameGroups) sameGroupVerticalBounds(source.top, source.bottom, rect.top, rect.bottom)
        else source === rect
    }

    fun read(rect: RectF, index: Int, nativePath: Path): Boolean {
        val value = owner?.get() ?: return false
        obfuscated?.let { area ->
            if (!runCatching { area.read(value, rect, index, nativePath) }.getOrDefault(false)) return false
            radius = area.radius
            topRounded = area.flags and 1 != 0
            bottomRounded = area.flags and 2 != 0
            return true
        }
        val areasAccess = areasField ?: return false
        val radiusAccess = radiusField ?: return false
        return try {
            val areas = areasAccess.get(value) as? List<*> ?: return false
            // CardItemDecoration supplies the object identity; optimize the common index.
            // FrameDecoration can skip radio/empty groups, so its draw index is NOT reliable.
            var match: Any? = if (!frameGroups) areas.getOrNull(index)?.takeIf { matches(it, rect) } else null
            if (match == null) {
                for (candidate in areas) {
                    if (candidate == null || !matches(candidate, rect)) continue
                    // Identical animated frame bounds may briefly belong to two groups.
                    // Do not select an arbitrary one or round the wrong end.
                    if (match != null) return false
                    match = candidate
                }
            }
            val area = match ?: return false
            if (!resolveArea(area)) return false
            radius = radiusAccess.getInt(value).toFloat().coerceAtLeast(0f)
            if (frameGroups) {
                val type = typeField?.getInt(area) ?: return false
                if (!validPreferenceGroupFlags(type)) return false
                topRounded = preferenceGroupTop(type)
                bottomRounded = preferenceGroupBottom(type)
            } else {
                topRounded = topField?.getBoolean(area) ?: return false
                bottomRounded = bottomField?.getBoolean(area) ?: return false
            }
            true
        } catch (_: ReflectiveOperationException) {
            areasField = null
            false
        } catch (_: IllegalArgumentException) {
            areasField = null
            false
        }
    }

    fun applyCustomPath(rect: RectF, nativePath: Path, settings: CardCornerSettings, density: Float): Path {
        val custom = settings.resolvePx(density, rect.width(), rect.height(), true, topRounded, bottomRounded)
        if (custom < 0f) return nativePath
        radius = custom
        for (i in 0..7) customRadii[i] = if (if (i < 4) topRounded else bottomRounded) custom else 0f
        customPath.rewind()
        customPath.addRoundRect(rect, customRadii, Path.Direction.CW)
        return customPath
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