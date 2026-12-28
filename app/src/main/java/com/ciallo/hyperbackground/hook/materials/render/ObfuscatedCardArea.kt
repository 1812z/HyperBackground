package com.ciallo.hyperbackground.hook.materials.render

import android.graphics.Path
import android.graphics.RectF
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import kotlin.math.abs

/** Shape recovery for the R8 variant of MIUIX CardItemDecoration. Never infer end flags from field order. */
internal class ObfuscatedCardArea private constructor(
    private val groups: Field, private val radii: Field, private val areaType: Class<*>,
    private val bounds: Field, private val first: Field, private val second: Field,
) {
    private val order = NativeCornerOrder()
    var radius = 0f; private set
    var flags = 0; private set

    fun read(owner: Any, rect: RectF, slot: Int, native: Path): Boolean {
        val list = groups.get(owner) as? List<*> ?: return false
        val r = radii.get(owner) as? FloatArray ?: return false
        if (r.size != 8 || r[0] <= 0f || !r[0].isFinite() || r.any { it != r[0] }) return false
        fun same(candidate: Any?) = candidate != null && candidate.javaClass === areaType && bounds.get(candidate) === rect
        val fast = list.getOrNull(slot)
        val group = if (same(fast)) fast else list.firstOrNull(::same)
        if (group == null) return false
        val a = first.getBoolean(group); val b = second.getBoolean(group)
        val bits = order.resolve(a, b) {
            // A genuine CardArea owns exactly this RectF. Validate which boolean actually
            // produced the native top/bottom outlines; JVM declaration order is not stable.
            if (rect.width() < 2f || rect.height() < 2f || native.isEmpty || !native.isConvex) -1
            else nativeCornerBits(rect.left, rect.top, rect.right, rect.bottom, native.approximate(0.2f))
        }
        if (bits < 0) return false
        radius = r[0]; flags = bits
        return true
    }

    companion object {
        private fun instanceFields(type: Class<*>) = type.declaredFields.filterNot {
            Modifier.isStatic(it.modifiers) || it.isSynthetic
        }
        fun resolve(type: Class<*>): ObfuscatedCardArea? = runCatching {
            val parent = type.superclass ?: return null
            val own = instanceFields(type)
            val base = instanceFields(parent)
            val groups = own.singleOrNull { List::class.java.isAssignableFrom(it.type) } ?: return null
            val radii = base.singleOrNull { it.type == FloatArray::class.java } ?: return null
            if (base.none { it.type == Path::class.java } || own.none {
                    android.graphics.drawable.Drawable::class.java.isAssignableFrom(it.type) }) return null
            val area = type.declaredClasses.singleOrNull { c ->
                val fields = instanceFields(c)
                Modifier.isStatic(c.modifiers) && fields.size == 3 && fields.count { it.type == RectF::class.java } == 1 &&
                    fields.count { it.type == Boolean::class.javaPrimitiveType } == 2
            } ?: return null
            val fields = instanceFields(area)
            val bounds = fields.single { it.type == RectF::class.java }
            val (a,b) = fields.filter { it.type == Boolean::class.javaPrimitiveType }
            listOf(groups, radii, bounds, a, b).forEach { it.isAccessible = true }
            ObfuscatedCardArea(groups, radii, area, bounds, a, b)
        }.getOrNull()
    }
}

/** 1=rounded top, 2=rounded bottom, -1=unknown. Sample once per ambiguous state, never once per frame. */
internal class NativeCornerOrder {
    private var map = 0
    private val cache = IntArray(4) { -2 }
    fun resolve(a: Boolean, b: Boolean, inspect: () -> Int): Int {
        val input = (if (a) 1 else 0) or (if (b) 2 else 0)
        if (cache[input] != -2) return cache[input]
        if (a != b && map != 0) return if (map == 1) input else input xor 3
        val bits = inspect()
        val match = if (a == b) bits == input else bits == 1 || bits == 2
        if (!match) { cache[input] = -1; return -1 }
        if (a != b) map = if (bits == input) 1 else 2
        cache[input] = bits
        return bits
    }
}

internal fun nativeCornerBits(l: Float, t: Float, r: Float, b: Float, samples: FloatArray): Int {
    if (samples.size < 12 || samples.size % 3 != 0) return -1
    var tl=false; var tr=false; var bl=false; var br=false
    var top=false; var bottom=false; var left=false; var right=false
    var i=1
    while (i < samples.size) {
        val x=samples[i]; val y=samples[i+1]; i+=3
        if (!x.isFinite() || !y.isFinite() || x < l-.05f || x > r+.05f || y < t-.05f || y > b+.05f) return -1
        val atL=abs(x-l)<.05f; val atR=abs(x-r)<.05f; val atT=abs(y-t)<.05f; val atB=abs(y-b)<.05f
        tl=tl||(atL&&atT); tr=tr||(atR&&atT); bl=bl||(atL&&atB); br=br||(atR&&atB)
        left=left||atL; right=right||atR; top=top||atT; bottom=bottom||atB
    }
    if (!(top && bottom && left && right) || tl!=tr || bl!=br) return -1
    return (if (tl) 0 else 1) or (if (bl) 0 else 2)
}
