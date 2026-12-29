package com.ciallo.hyperbackground.hook.materials.compose

/** Coordinates can detach between their attached getter and reflection call.
 * Neither checked InvocationTargetException nor the wrapped host exception may
 * escape the draw/preDraw observer. */
internal object PagePlacementGuard {
    fun <T> read(attached: () -> Boolean, value: () -> T?): T? =
        runCatching { if (attached()) value() else null }.getOrNull()
}
