package com.ciallo.hyperbackground.hook.materials.dialog

/** Child fill is purely compositional: keep its chosen RGB and a restrained fraction
 * of its alpha over the already materialized sheet. Never apply that shader twice. */
internal object SheetTintPolicy {
    /** Preserve native RGB and don't make an already translucent host color more opaque. */
    fun nativeAlpha(native:Int,target:Int):Int =
        (native and 0xffffff) or (minOf(native ushr 24,target ushr 24) shl 24)

    fun innerTint(materialTint: Int): Int =
        (materialTint and 0xffffff) or (((materialTint ushr 24)+1)/3 shl 24)
}
