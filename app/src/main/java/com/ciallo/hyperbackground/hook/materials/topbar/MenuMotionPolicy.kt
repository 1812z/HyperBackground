package com.ciallo.hyperbackground.hook.materials.topbar

import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object MenuMotionPolicy {
    // The method name may be obfuscated. Call only on a verified native menu role and
    // require a unique concrete instance setter; never hook an arbitrary platform View.
    fun floatingSetter(methods: List<Method>): Method? = methods.filter {
        !Modifier.isStatic(it.modifiers) && !Modifier.isAbstract(it.modifiers) &&
            !it.isSynthetic && it.returnType == Void.TYPE &&
            it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType))
    }.singleOrNull()

    /** Native Thin/Big MIUIX glass tokens have opacity 1 at rest; channel 18 fades it.
     * Do not substitute the full resting opacity on every native animator frame. */
    fun glassOpacity(resting: Float, native: Float): Float =
        resting * (native.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 1f)

    fun opacity(hasSurface: Boolean, floating: Boolean, progress: Float?): Float {
        if (!hasSurface) return 0f
        val p = progress?.takeIf(Float::isFinite)?.coerceIn(0f, 1f)
            ?: return if (floating) 1f else 0f
        return if (floating) p else 1f - p
    }
}
